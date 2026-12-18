package com.rtp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public final class RtpPlugin extends JavaPlugin implements Listener, TabExecutor {

    // Coordenadas de -10000 a 10000 (blocos)
    private static final int MIN_COORD = -10_000;
    private static final int MAX_COORD = 10_000;

    private static final int SLOT_OVERWORLD = 11;
    private static final int SLOT_NETHER = 13;
    private static final int SLOT_END = 15;

    private static final int COUNTDOWN_SECONDS = 5;
    private static final int MAX_ATTEMPTS_DEFAULT = 25;
    private static final int MAX_ATTEMPTS_END = 80; // o End tem muito vazio fora das ilhas

    private static final Set<Material> DANGEROUS = Set.of(
            Material.LAVA, Material.WATER, Material.MAGMA_BLOCK, Material.CACTUS,
            Material.FIRE, Material.SOUL_FIRE, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
            Material.SWEET_BERRY_BUSH, Material.POWDER_SNOW, Material.COBWEB,
            Material.WITHER_ROSE, Material.BEDROCK, Material.POINTED_DRIPSTONE
    );

    private final Set<UUID> busy = ConcurrentHashMap.newKeySet();
    private boolean netherOpen;
    private boolean endOpen;

    /** Holder usado para identificar o nosso menu. */
    private static final class RtpMenu implements InventoryHolder {
        private Inventory inventory;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        netherOpen = getConfig().getBoolean("nether-open", false);
        endOpen = getConfig().getBoolean("end-open", false);

        for (String name : List.of("rtp", "abrir", "fechar")) {
            var cmd = getCommand(name);
            if (cmd != null) {
                cmd.setExecutor(this);
                cmd.setTabCompleter(this);
            }
        }
        getServer().getPluginManager().registerEvents(this, this);
    }

    // ------------------------------------------------------------------ comandos

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "rtp" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("Apenas jogadores podem usar este comando.", NamedTextColor.RED));
                    return true;
                }
                openMenu(player);
            }
            case "abrir" -> handleToggle(sender, args, true);
            case "fechar" -> handleToggle(sender, args, false);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void handleToggle(CommandSender sender, String[] args, boolean open) {
        if (!sender.hasPermission("rtp.admin")) {
            sender.sendMessage(Component.text("Você não tem permissão para isso.", NamedTextColor.RED));
            return;
        }
        String usage = open ? "/abrir <nether|end>" : "/fechar <nether|end>";
        if (args.length != 1) {
            sender.sendMessage(Component.text("Uso: " + usage, NamedTextColor.RED));
            return;
        }
        String arg = args[0].toLowerCase(Locale.ROOT);
        String state = open ? "aberto" : "fechado";
        switch (arg) {
            case "nether" -> {
                netherOpen = open;
                getConfig().set("nether-open", open);
                saveConfig();
                sender.sendMessage(Component.text("O Nether agora está " + state + ".",
                        open ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            }
            case "end", "the_end", "theend" -> {
                endOpen = open;
                getConfig().set("end-open", open);
                saveConfig();
                sender.sendMessage(Component.text("O End agora está " + state + ".",
                        open ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            }
            default -> sender.sendMessage(Component.text("Uso: " + usage, NamedTextColor.RED));
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if ((name.equals("abrir") || name.equals("fechar")) && args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return List.of("nether", "end").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        return List.of();
    }

    // ------------------------------------------------------------------ menu

    private void openMenu(Player player) {
        RtpMenu holder = new RtpMenu();
        Inventory inv = Bukkit.createInventory(holder, 27, Component.text("RTP - Escolha a dimensão"));
        holder.inventory = inv;

        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta fm = filler.getItemMeta();
        fm.displayName(Component.text(" "));
        filler.setItemMeta(fm);
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler);

        inv.setItem(SLOT_OVERWORLD, menuItem(Material.GRASS_BLOCK, "Overworld", NamedTextColor.GREEN, true));
        inv.setItem(SLOT_NETHER, menuItem(Material.NETHERRACK, "Nether", NamedTextColor.RED, netherOpen));
        inv.setItem(SLOT_END, menuItem(Material.END_STONE, "The End", NamedTextColor.LIGHT_PURPLE, endOpen));

        player.openInventory(inv);
    }

    private ItemStack menuItem(Material material, String name, NamedTextColor color, boolean open) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text(open ? "Aberto" : "Fechado", open ? NamedTextColor.GREEN : NamedTextColor.RED)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("Clique para teleportar", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)
        ));
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof RtpMenu)) return;
        event.setCancelled(true);

        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;

        switch (event.getSlot()) {
            case SLOT_OVERWORLD -> startRtp(player, World.Environment.NORMAL);
            case SLOT_NETHER -> startRtp(player, World.Environment.NETHER);
            case SLOT_END -> startRtp(player, World.Environment.THE_END);
            default -> { }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof RtpMenu) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ RTP

    private boolean isOpen(World.Environment env) {
        return switch (env) {
            case NETHER -> netherOpen;
            case THE_END -> endOpen;
            default -> true;
        };
    }

    private void sendClosed(Player player) {
        player.sendMessage(Component.text("Esta dimensão está fechada por enquanto", NamedTextColor.RED));
    }

    private void startRtp(Player player, World.Environment env) {
        player.closeInventory();

        if (!isOpen(env)) {
            sendClosed(player);
            return;
        }
        if (!busy.add(player.getUniqueId())) {
            player.sendMessage(Component.text("Você já está sendo teleportado.", NamedTextColor.RED));
            return;
        }

        new BukkitRunnable() {
            int seconds = COUNTDOWN_SECONDS;

            @Override
            public void run() {
                if (!player.isOnline()) {
                    busy.remove(player.getUniqueId());
                    cancel();
                    return;
                }
                if (seconds > 0) {
                    player.showTitle(Title.title(
                            Component.text("Teleportando em " + seconds + "...", NamedTextColor.GOLD),
                            Component.empty(),
                            Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ZERO)));
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
                    seconds--;
                } else {
                    cancel();
                    teleport(player, env);
                }
            }
        }.runTaskTimer(this, 0L, 20L);
    }

    private void teleport(Player player, World.Environment env) {
        // A dimensão pode ter sido fechada durante a contagem
        if (!isOpen(env)) {
            busy.remove(player.getUniqueId());
            sendClosed(player);
            return;
        }
        World world = Bukkit.getWorlds().stream()
                .filter(w -> w.getEnvironment() == env)
                .findFirst().orElse(null);
        if (world == null) {
            busy.remove(player.getUniqueId());
            player.sendMessage(Component.text("Esta dimensão não existe neste servidor.", NamedTextColor.RED));
            return;
        }
        int attempts = env == World.Environment.THE_END ? MAX_ATTEMPTS_END : MAX_ATTEMPTS_DEFAULT;
        search(player, world, env, attempts);
    }

    /** Sorteia coordenadas, carrega o chunk (gerando se preciso) e tenta achar um ponto seguro. */
    private void search(Player player, World world, World.Environment env, int attemptsLeft) {
        if (!player.isOnline()) {
            busy.remove(player.getUniqueId());
            return;
        }
        if (attemptsLeft <= 0) {
            busy.remove(player.getUniqueId());
            player.sendMessage(Component.text("Não foi possível encontrar um local seguro. Tente novamente.",
                    NamedTextColor.RED));
            return;
        }

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        int x = rnd.nextInt(MIN_COORD, MAX_COORD + 1);
        int z = rnd.nextInt(MIN_COORD, MAX_COORD + 1);

        world.getChunkAtAsync(x >> 4, z >> 4, true).whenComplete((chunk, error) ->
                Bukkit.getScheduler().runTask(this, () -> {
                    if (error != null || !player.isOnline()) {
                        if (!player.isOnline()) {
                            busy.remove(player.getUniqueId());
                        } else {
                            search(player, world, env, attemptsLeft - 1);
                        }
                        return;
                    }
                    Location loc = findSafe(world, env, x, z);
                    if (loc == null) {
                        search(player, world, env, attemptsLeft - 1);
                        return;
                    }
                    player.teleportAsync(loc).thenAccept(ok -> {
                        busy.remove(player.getUniqueId());
                        if (ok) {
                            player.sendMessage(Component.text("Teleportado para X: " + loc.getBlockX()
                                    + " Y: " + loc.getBlockY() + " Z: " + loc.getBlockZ(), NamedTextColor.GREEN));
                        } else {
                            player.sendMessage(Component.text("O teleporte falhou. Tente novamente.",
                                    NamedTextColor.RED));
                        }
                    });
                }));
    }

    private Location findSafe(World world, World.Environment env, int x, int z) {
        int feetY;
        if (env == World.Environment.NETHER) {
            feetY = -1;
            // Do teto para baixo (evita o teto de bedrock em y=127)
            for (int y = 120; y >= 33; y--) {
                if (isStandable(world.getBlockAt(x, y - 1, z))
                        && isFree(world.getBlockAt(x, y, z))
                        && isFree(world.getBlockAt(x, y + 1, z))) {
                    feetY = y;
                    break;
                }
            }
            if (feetY == -1) return null;
        } else {
            int top = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (top <= world.getMinHeight()) return null; // vazio
            if (!isStandable(world.getBlockAt(x, top, z))) return null;
            feetY = top + 1;
            if (!isFree(world.getBlockAt(x, feetY, z)) || !isFree(world.getBlockAt(x, feetY + 1, z))) return null;
        }

        Location loc = new Location(world, x + 0.5, feetY, z + 0.5);
        return world.getWorldBorder().isInside(loc) ? loc : null;
    }

    private boolean isStandable(Block block) {
        Material type = block.getType();
        return type.isSolid() && !DANGEROUS.contains(type) && !block.isLiquid();
    }

    private boolean isFree(Block block) {
        Material type = block.getType();
        if (type.isAir()) return true;
        return block.isPassable() && !block.isLiquid() && !DANGEROUS.contains(type);
    }
}
