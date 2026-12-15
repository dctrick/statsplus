package dev.trick.statsplus;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.logging.Level;

final class BoardManager {

    static final class PlacedBoard {
        final String id;
        final String world;
        final double x;
        final double y;
        final double z;
        final float yaw;
        final Map<UUID, StatsBoard> views = new ConcurrentHashMap<>();
        volatile ScheduledTask tickTask;
        long ticks;

        PlacedBoard(String id, String world, double x, double y, double z, float yaw) {
            this.id = id;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
        }

        Location location() {
            World bukkitWorld = Bukkit.getWorld(world);
            if (bukkitWorld == null) {
                return null;
            }
            return new Location(bukkitWorld, x, y, z, yaw, 0f);
        }
    }

    private static final double NEARBY_REMOVE_RADIUS = 10.0;
    private static final int PLAYER_SCAN_INTERVAL = 10;

    private final StatsPlus plugin;
    private final File storageFile;
    private final Map<String, PlacedBoard> boards = new ConcurrentSkipListMap<>();

    BoardManager(StatsPlus plugin) {
        this.plugin = plugin;
        this.storageFile = new File(plugin.getDataFolder(), "boards.yml");
        load();
    }

    void start() {
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            for (PlacedBoard board : boards.values()) {
                startTicking(board);
            }
        });
    }

    Collection<PlacedBoard> all() {
        return boards.values();
    }

    String place(String id, Location location) {
        String normalizedId = id.toLowerCase(Locale.ROOT);
        PlacedBoard board = new PlacedBoard(
                normalizedId,
                location.getWorld().getName(),
                location.getX(),
                location.getY(),
                location.getZ(),
                location.getYaw()
        );
        if (boards.putIfAbsent(normalizedId, board) != null) {
            return null;
        }
        save();
        startTicking(board);
        return normalizedId;
    }

    String placeNext(Location location) {
        int index = 1;
        while (true) {
            String candidate = "board-" + index++;
            String placed = place(candidate, location);
            if (placed != null) {
                return placed;
            }
        }
    }

    PlacedBoard remove(String id, Location nearby) {
        PlacedBoard board = id != null
                ? boards.get(id.toLowerCase(Locale.ROOT))
                : findNearest(nearby, NEARBY_REMOVE_RADIUS);

        if (board == null) {
            return null;
        }

        boards.remove(board.id);
        save();
        stopTicking(board);
        return board;
    }

    void rebuildAll() {
        for (PlacedBoard board : boards.values()) {
            Location base = board.location();
            if (base == null) {
                continue;
            }
            if (board.tickTask == null) {
                startTicking(board);
            } else {
                Bukkit.getRegionScheduler().execute(plugin, base, () -> closeViews(board, false));
            }
        }
    }

    void onWorldLoad(World world) {
        String worldName = world.getName();
        for (PlacedBoard board : boards.values()) {
            if (board.tickTask == null && board.world.equals(worldName)) {
                startTicking(board);
            }
        }
    }

    void closeAll() {
        for (PlacedBoard board : boards.values()) {
            if (board.tickTask == null) {
                continue;
            }
            board.tickTask.cancel();
            Location base = board.location();
            if (base != null && Bukkit.isOwnedByCurrentRegion(base)) {
                closeViews(board, false);
            }
        }
    }

    boolean isBoardEntity(Entity entity) {
        return entity.getPersistentDataContainer().has(plugin.boardTagKey(), PersistentDataType.BYTE);
    }

    void handleClick(Player viewer, Entity clicked) {
        for (PlacedBoard placed : boards.values()) {
            StatsBoard view = placed.views.get(viewer.getUniqueId());
            if (view != null && Bukkit.isOwnedByCurrentRegion(view.origin()) && view.owns(clicked)) {
                view.handleClick(clicked.getUniqueId());
                return;
            }
        }
    }

    private void startTicking(PlacedBoard board) {
        synchronized (board) {
            if (board.tickTask != null) {
                return;
            }
            Location base = board.location();
            if (base == null) {
                plugin.getLogger().warning("Board '" + board.id + "' is in world '" + board.world + "', which is not loaded.");
                return;
            }
            board.tickTask = Bukkit.getRegionScheduler().runAtFixedRate(plugin, base, task -> tick(board, base), 1L, 1L);
        }
    }

    private void stopTicking(PlacedBoard board) {
        ScheduledTask task;
        synchronized (board) {
            task = board.tickTask;
            board.tickTask = null;
        }
        if (task == null) {
            return;
        }
        task.cancel();
        Location base = board.location();
        if (base != null) {
            Bukkit.getRegionScheduler().execute(plugin, base, () -> closeViews(board, true));
        }
    }

    private void tick(PlacedBoard board, Location base) {
        BoardConfig config = plugin.boardConfig();
        double maxDistSquared = config.viewDistance * config.viewDistance;
        board.ticks++;

        Iterator<StatsBoard> iterator = board.views.values().iterator();
        while (iterator.hasNext()) {
            StatsBoard view = iterator.next();
            if (isInRange(view.viewer(), base, maxDistSquared) && !view.isBroken()) {
                continue;
            }
            boolean shouldAnimate = !view.isBroken() && view.viewer().isOnline();
            view.close(shouldAnimate);
            iterator.remove();
        }

        if (board.ticks % PLAYER_SCAN_INTERVAL == 0) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (!board.views.containsKey(player.getUniqueId()) && isInRange(player, base, maxDistSquared)) {
                    StatsBoard view = new StatsBoard(plugin, player, base);
                    try {
                        view.open();
                        board.views.put(player.getUniqueId(), view);
                    } catch (RuntimeException ex) {
                        view.close(false);
                        plugin.getLogger().log(Level.WARNING, "Failed to open board '" + board.id + "' for " + player.getName(), ex);
                    }
                }
            }
        }

        boolean shouldRefresh = board.ticks % config.refreshTicks == 0;
        for (StatsBoard view : board.views.values()) {
            view.tick();
            if (shouldRefresh) {
                view.refresh();
            }
        }
    }

    private void closeViews(PlacedBoard board, boolean animated) {
        for (StatsBoard view : board.views.values()) {
            view.close(animated);
        }
        board.views.clear();
    }

    private PlacedBoard findNearest(Location location, double maxDistance) {
        if (location == null) {
            return null;
        }

        PlacedBoard closest = null;
        double closestSquared = maxDistance * maxDistance;

        for (PlacedBoard board : boards.values()) {
            Location base = board.location();
            if (base == null || base.getWorld() != location.getWorld()) {
                continue;
            }
            double distSquared = base.distanceSquared(location);
            if (distSquared <= closestSquared) {
                closestSquared = distSquared;
                closest = board;
            }
        }
        return closest;
    }

    private static boolean isInRange(Player player, Location base, double maxDistSquared) {
        return player.isOnline()
                && Bukkit.isOwnedByCurrentRegion(player)
                && player.getWorld() == base.getWorld()
                && player.getLocation().distanceSquared(base) <= maxDistSquared;
    }

    private void load() {
        if (!storageFile.isFile()) {
            return;
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(storageFile);
        ConfigurationSection section = yaml.getConfigurationSection("boards");
        if (section == null) {
            return;
        }

        for (String id : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null) {
                continue;
            }
            String normalizedId = id.toLowerCase(Locale.ROOT);
            boards.put(normalizedId, new PlacedBoard(
                    normalizedId,
                    entry.getString("world", "world"),
                    entry.getDouble("x"),
                    entry.getDouble("y"),
                    entry.getDouble("z"),
                    (float) entry.getDouble("yaw")
            ));
        }
    }

    private synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (PlacedBoard board : boards.values()) {
            String path = "boards." + board.id;
            yaml.set(path + ".world", board.world);
            yaml.set(path + ".x", board.x);
            yaml.set(path + ".y", board.y);
            yaml.set(path + ".z", board.z);
            yaml.set(path + ".yaw", board.yaw);
        }

        try {
            yaml.save(storageFile);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Could not save boards.yml", ex);
        }
    }
}
