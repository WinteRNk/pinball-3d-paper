package dev.pinball;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class PinballPlugin extends JavaPlugin implements Listener {
    private final Map<Integer, PinballTable> tables = new LinkedHashMap<>();
    private final Map<UUID, PinballTable> sessions = new LinkedHashMap<>();
    private PinballGame.Settings settings;
    private BukkitTask ticker;
    private File saveFile;
    private int nextId = 1;
    private int renderInterval;
    private long tick;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        renderInterval = integer("display.update-interval", 1, 1, 3);
        settings = new PinballGame.Settings(
                decimal("physics.max-speed", 19, 12, 28),
                decimal("physics.gravity", 2.8, 0.5, 7.0),
                decimal("physics.friction", 0.24, 0.0, 0.8),
                decimal("physics.bumper-force", 3.0, 0, 10),
                decimal("physics.flipper-force", 0.50, 0, 2),
                decimal("physics.launch-speed", 15, 12, 28),
                integer("game.balls", 5, 1, 10),
                new int[] {integer("score.left", 100, 0, 1000000),
                           integer("score.right", 100, 0, 1000000),
                           integer("score.top", 100, 0, 1000000)});
        saveFile = new File(getDataFolder(), "tables.yml");
        try {
            loadTables();
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException exception) {
            getLogger().log(Level.SEVERE, "No se pudo cargar tables.yml. Se desactiva Pinball3D.", exception);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        var command = Objects.requireNonNull(getCommand("pinball"));
        command.setExecutor((sender, _, _, args) -> execute(sender, args));
        command.setTabCompleter((sender, _, _, args) -> suggest(sender, args));
        getServer().getPluginManager().registerEvents(this, this);
        ticker = Bukkit.getScheduler().runTaskTimer(this, this::update, 1L, 1L);
    }

    @Override
    public void onDisable() {
        if (ticker != null) ticker.cancel();
        for (PinballTable table : tables.values()) {
            stop(table, null);
            table.despawn();
        }
    }

    private double decimal(String path, double fallback, double min, double max) {
        double value = getConfig().getDouble(path, fallback);
        if (Double.isFinite(value) && value >= min && value <= max) return value;
        getLogger().warning(path + " fuera de rango. Se usa " + fallback);
        return fallback;
    }

    private int integer(String path, int fallback, int min, int max) {
        int value = getConfig().getInt(path, fallback);
        if (value >= min && value <= max) return value;
        getLogger().warning(path + " fuera de rango. Se usa " + fallback);
        return fallback;
    }

    private void loadTables() throws IOException, InvalidConfigurationException {
        if (!saveFile.isFile()) return;
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(saveFile);
        ConfigurationSection section = yaml.getConfigurationSection("tables");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            int id = Integer.parseInt(key);
            ConfigurationSection node = section.getConfigurationSection(key);
            if (node == null || id <= 0 || id == Integer.MAX_VALUE) {
                throw new IllegalArgumentException("ID de mesa inválido: " + key);
            }
            int fx = node.getInt("fx");
            int fz = node.getInt("fz");
            if (Math.abs(fx) + Math.abs(fz) != 1) throw new IllegalArgumentException("Orientación inválida: " + id);
            var table = new PinballTable(id, UUID.fromString(node.getString("world", "")),
                    node.getDouble("x"), node.getDouble("y"), node.getDouble("z"), fx, fz);
            if (tables.values().stream().anyMatch(table::overlaps)) {
                throw new IllegalArgumentException("Mesas superpuestas: " + id);
            }
            tables.put(id, table);
            nextId = Math.max(nextId, id + 1);
        }
    }

    private void saveTables() throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        for (PinballTable table : tables.values()) {
            ConfigurationSection node = yaml.createSection("tables." + table.id);
            node.set("world", table.worldId.toString());
            node.set("x", table.x);
            node.set("y", table.y);
            node.set("z", table.z);
            node.set("fx", table.fx);
            node.set("fz", table.fz);
        }
        File pending = new File(getDataFolder(), "tables.yml.tmp");
        yaml.save(pending);
        Files.move(pending.toPath(), saveFile.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
    }

    private boolean execute(CommandSender sender, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage("Pinball3D • /pinball play • /pinball stop");
            sender.sendMessage("Clics izquierdo/derecho: palancas • Intercambiar manos: derecha • Agacharse: lanzar");
            if (sender.hasPermission("pinball.admin")) {
                sender.sendMessage("/pinball create • /pinball remove [id]");
            }
            return true;
        }
        if (!List.of("create", "remove", "play", "stop").contains(args[0].toLowerCase(java.util.Locale.ROOT))) {
            sender.sendMessage("Usa /pinball help.");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Este comando se usa dentro del juego.");
            return true;
        }
        switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "create" -> {
                if (admin(player)) create(player);
            }
            case "remove" -> {
                if (admin(player)) remove(player, args);
            }
            case "play" -> {
                PinballTable table = nearest(player, true);
                if (table == null) player.sendMessage("Ponte frente a una máquina.");
                else start(player, table);
            }
            case "stop" -> {
                PinballTable table = active(player);
                if (table != null) stop(table, "Partida cancelada");
                else player.sendMessage("No estás jugando.");
            }
            default -> throw new IllegalStateException("Comando inesperado");
        }
        return true;
    }

    private List<String> suggest(CommandSender sender, String[] args) {
        if (args.length != 1) return List.of();
        List<String> commands = new ArrayList<>(List.of("play", "stop", "help"));
        if (sender.hasPermission("pinball.admin")) commands.addAll(List.of("create", "remove"));
        String prefix = args[0].toLowerCase(java.util.Locale.ROOT);
        return commands.stream().filter(option -> option.startsWith(prefix)).toList();
    }

    private boolean admin(Player player) {
        if (player.hasPermission("pinball.admin")) return true;
        player.sendMessage("Necesitas el permiso pinball.admin.");
        return false;
    }

    private void create(Player player) {
        Location loc = player.getLocation();
        int heading = Math.floorMod(Math.round(loc.getYaw() / 90f), 4);
        int fx = new int[] {0, -1, 0, 1}[heading];
        int fz = new int[] {1, 0, -1, 0}[heading];
        double x = loc.getBlockX() + 0.5 + 1.5 * fz + 1.65 * fx;
        double z = loc.getBlockZ() + 0.5 - 1.5 * fx + 1.65 * fz;
        World world = player.getWorld();
        PinballTable table = new PinballTable(nextId, world.getUID(), x, loc.getY() + 0.72, z, fx, fz);
        if (tables.values().stream().anyMatch(table::overlaps)) {
            player.sendMessage("Hay otra máquina en ese espacio.");
            return;
        }
        if (!table.loaded(world) || !hasSpace(world, table)) {
            player.sendMessage("Deja libre el espacio frente a ti. La máquina ocupa unos 4 × 6 bloques.");
            return;
        }
        tables.put(table.id, table);
        try {
            table.spawn(world, renderInterval);
            saveTables();
            nextId++;
            player.sendMessage("Máquina #" + table.id + " creada.");
        } catch (IOException | RuntimeException exception) {
            table.despawn();
            tables.remove(table.id);
            getLogger().log(Level.SEVERE, "No se pudo crear la máquina " + table.id, exception);
            player.sendMessage("No se pudo crear la máquina. Revisa la consola.");
        }
    }

    private boolean hasSpace(World world, PinballTable table) {
        int bottom = (int) Math.floor(table.y - 0.72 + 1e-7);
        int top = (int) Math.floor(table.y + 1.9);
        if (bottom < world.getMinHeight() || top >= world.getMaxHeight()) return false;
        for (int x = table.minX; x <= table.maxX; x++) {
            for (int z = table.minZ; z <= table.maxZ; z++) {
                for (int y = bottom; y <= top; y++) {
                    if (!world.getBlockAt(x, y, z).isEmpty()
                            || !world.getWorldBorder().isInside(new Location(world, x + 0.5, y, z + 0.5))) return false;
                }
            }
        }
        return true;
    }

    private void remove(Player player, String[] args) {
        PinballTable table;
        if (args.length == 1) table = nearest(player, false);
        else {
            try {
                table = tables.get(Integer.parseInt(args[1]));
            } catch (NumberFormatException exception) {
                player.sendMessage("Usa /pinball remove [id numérico].");
                return;
            }
        }
        if (table == null) {
            player.sendMessage("No se encontró esa máquina.");
            return;
        }
        tables.remove(table.id);
        try {
            saveTables();
        } catch (IOException exception) {
            tables.put(table.id, table);
            getLogger().log(Level.SEVERE, "No se pudo guardar la eliminación", exception);
            player.sendMessage("No se pudo guardar la eliminación. La máquina sigue activa.");
            return;
        }
        stop(table, "Máquina retirada");
        table.despawn();
        player.sendMessage("Máquina #" + table.id + " retirada.");
    }

    private PinballTable nearest(Player player, boolean frontOnly) {
        Location location = player.getLocation();
        PinballTable nearest = null;
        double distance = 36;
        for (PinballTable table : tables.values()) {
            if (!table.worldId.equals(player.getWorld().getUID())) continue;
            if (frontOnly && (!table.visible() || !table.inFront(player))) continue;
            double candidate = table.distanceSquared(location);
            if (candidate < distance) {
                distance = candidate;
                nearest = table;
            }
        }
        return nearest;
    }

    private PinballTable active(Player player) {
        return sessions.get(player.getUniqueId());
    }

    private void start(Player player, PinballTable table) {
        if (!player.hasPermission("pinball.play")) {
            player.sendMessage("Necesitas el permiso pinball.play.");
            return;
        }
        if (!table.visible() || !table.inFront(player) || player.isDead()) return;
        if (player.getGameMode() == GameMode.SPECTATOR) {
            player.sendMessage("Cambia a un modo de juego interactivo para jugar.");
            return;
        }
        if (active(player) != null || table.player != null) {
            player.sendActionBar(Component.text("Ya hay una partida en curso."));
            return;
        }
        player.clearActiveItem();
        table.player = player;
        table.game = new PinballGame(settings);
        table.idleTicks = 0;
        table.lastLeft = Long.MIN_VALUE;
        table.lastRight = tick;
        sessions.put(player.getUniqueId(), table);
        scoreboard(table);
        player.sendMessage("Apunta a la mesa. Clics: palancas • F: derecha • Agáchate: lanzar • /pinball stop: salir");
    }

    private void stop(PinballTable table, String reason) {
        Player player = table.player;
        if (player == null) return;
        if (reason != null && player.isOnline()) {
            player.sendMessage(reason + " • Puntos: " + table.game.score);
            player.sendActionBar(Component.empty());
        }
        table.game = null;
        table.player = null;
        sessions.remove(player.getUniqueId());
        table.resetVisuals();
        table.show(PinballTable.IDLE_SIGN);
    }

    private void scoreboard(PinballTable table) {
        PinballGame game = table.game;
        String score = "Puntos " + game.score + "  •  Bola " + game.ball + "/" + game.totalBalls() + "  •  Luces " + Integer.bitCount(game.targetMask) + "/3";
        table.show(Component.text(score));
        String hint = game.phase == PinballGame.Phase.READY ? "  •  Agáchate para lanzar" : "";
        table.player.sendActionBar(Component.text(score + hint));
    }

    private void update() {
        tick++;
        for (PinballTable table : tables.values()) {
            if (!table.visible()) {
                if (table.game != null) suspend(table);
                if (tick >= table.retrySpawnAt && tick % 10 == table.id % 10) restore(table);
            }
            if (table.game == null) continue;
            if (!table.player.isOnline() || !table.inFront(table.player)
                    || table.player.getGameMode() == GameMode.SPECTATOR) {
                stop(table, "Saliste de la zona de juego");
                continue;
            }
            World world = table.player.getWorld();
            PinballGame game = table.game;
            PinballGame.Phase before = game.phase;
            int hits = game.bumperHits;
            int targets = game.targetHits;
            int banks = game.completedBanks;
            int extras = game.extraBalls;
            int ball = game.ball;
            game.tick();
            if (game.phase == PinballGame.Phase.FINISHED) {
                stop(table, "Fin de la partida");
                continue;
            }
            if (game.completedBanks != banks) {
                table.player.sendMessage("¡JACKPOT! +1000" + (game.extraBalls > extras ? " • Bola extra" : ""));
                world.playSound(table.position(world, 1.5, 2.5, 0.16), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
            } else if (game.targetHits != targets) {
                world.playSound(table.position(world, game.x, game.y, 0.05), Sound.BLOCK_NOTE_BLOCK_PLING, 0.65f, 1.8f);
            }
            if (before != game.phase || hits != game.bumperHits || game.targetHits != targets || tick % 35 == 0) {
                scoreboard(table);
            }
            if (hits != game.bumperHits) {
                for (int index = 0; index < game.hitsThisTick.length; index++) {
                    double[] center = PinballGame.BUMPERS[index];
                    for (int hit = 0; hit < game.hitsThisTick[index]; hit++) {
                        world.playSound(table.position(world, center[0], center[1], 0.16),
                                Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.3f + 0.15f * index);
                    }
                }
            }
            if (ball != game.ball) {
                world.playSound(table.position(world, 1.5, 0, 0), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.65f);
            }
            if (game.phase != PinballGame.Phase.READY || before != game.phase) table.idleTicks = 0;
            else if (++table.idleTicks >= 900) {
                stop(table, "Partida cerrada por inactividad");
                continue;
            }
            if (tick % renderInterval == 0 || before != game.phase) table.render();
        }
    }

    private void restore(PinballTable table) {
        World world = Bukkit.getWorld(table.worldId);
        if (world == null || !table.loaded(world)) return;
        table.despawn();
        try {
            table.spawn(world, renderInterval);
        } catch (RuntimeException exception) {
            table.retrySpawnAt = tick + 200;
            getLogger().log(Level.WARNING, "No se pudo mostrar la máquina " + table.id, exception);
        }
    }

    private void flip(PinballTable table, int side) {
        if (side == 0) {
            if (table.lastLeft == tick) return;
            table.lastLeft = tick;
        } else {
            if (table.lastRight == tick) return;
            table.lastRight = tick;
        }
        table.game.flip(side);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        PinballTable table = active(event.getPlayer());
        if (table == null) return;
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.OFF_HAND) return;
        Action action = event.getAction();
        if (action == Action.LEFT_CLICK_BLOCK
                || (action == Action.LEFT_CLICK_AIR && table.lastRight != tick)) flip(table, 0);
        if (action == Action.RIGHT_CLICK_BLOCK || action == Action.RIGHT_CLICK_AIR) flip(table, 1);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntityInteract(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        PinballTable table = active(player);
        if (table != null) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) flip(table, 1);
            return;
        }
        if (!(event.getRightClicked() instanceof org.bukkit.entity.Interaction)) return;
        for (PinballTable target : tables.values()) {
            if (!target.owns(event.getRightClicked())) continue;
            boolean allowed = !event.isCancelled();
            event.setCancelled(true);
            if (allowed && event.getHand() == EquipmentSlot.HAND) start(player, target);
            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwing(PlayerAnimationEvent event) {
        PinballTable table = active(event.getPlayer());
        if (table != null && event.getAnimationType() == PlayerAnimationType.ARM_SWING
                && table.lastRight != tick) flip(table, 0);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        PinballTable table = active(event.getPlayer());
        if (table != null) {
            event.setCancelled(true);
            flip(table, 0);
        } else if (isControl(event.getAttacked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (isControl(event.getEntity())) event.setCancelled(true);
    }

    private boolean isControl(Entity entity) {
        return entity instanceof org.bukkit.entity.Interaction
                && tables.values().stream().anyMatch(table -> table.owns(entity));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSneak(PlayerToggleSneakEvent event) {
        PinballTable table = active(event.getPlayer());
        if (table != null && event.isSneaking() && !event.isCancelled() && table.game.launch()) {
            scoreboard(table);
            event.getPlayer().playSound(event.getPlayer().getLocation(), Sound.BLOCK_PISTON_EXTEND, 0.65f, 1.4f);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamageBlock(BlockDamageEvent event) {
        if (active(event.getPlayer()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(BlockBreakEvent event) {
        if (active(event.getPlayer()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlace(BlockPlaceEvent event) {
        if (active(event.getPlayer()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (active(event.getPlayer()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        PinballTable table = active(event.getPlayer());
        if (table != null) {
            event.setCancelled(true);
            flip(table, 1);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (active(event.getPlayer()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventory(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player && active(player) != null) event.setCancelled(true);
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) { leave(event.getPlayer(), null); }
    @EventHandler public void onDeath(PlayerDeathEvent event) { leave(event.getEntity(), "Partida cancelada"); }
    @EventHandler public void onWorldChange(PlayerChangedWorldEvent event) { leave(event.getPlayer(), "Partida cancelada"); }

    private void leave(Player player, String reason) {
        PinballTable table = active(player);
        if (table != null) stop(table, reason);
    }

    private void suspend(PinballTable table) {
        stop(table, "Partida cancelada al descargar la zona");
        table.despawn();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkUnload(ChunkUnloadEvent event) {
        for (PinballTable table : tables.values()) {
            if (table.worldId.equals(event.getWorld().getUID()) && table.usesChunk(event.getChunk().getX(),
                    event.getChunk().getZ())) suspend(table);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        for (PinballTable table : tables.values()) {
            if (table.worldId.equals(event.getWorld().getUID())) suspend(table);
        }
    }
}
