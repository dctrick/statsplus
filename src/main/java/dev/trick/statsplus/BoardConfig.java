package dev.trick.statsplus;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

final class BoardConfig {

    static final int MAX_TILES = 6;
    static final int MAX_TABS = 6;

    record Tile(
            Material icon,
            String label,
            Map<Period, String> periodValues,
            String defaultValue,
            String barPlaceholder,
            Material stripOverride
    ) {
        String valueFor(Period period) {
            return periodValues.getOrDefault(period, defaultValue);
        }
    }

    record Tab(
            Period period,
            Material icon,
            String label,
            String color,
            Material accent
    ) {
        String colorTag() {
            return "<" + color + ">";
        }
    }

    final double placeDistance;
    final double viewDistance;
    final double scale;
    final int refreshTicks;
    final boolean lookAtViewer;
    final boolean copyEquipment;
    final boolean animate;
    final boolean spin;
    final boolean flipIcons;

    final String clickSound;
    final String pageSound;

    final Material tileBlock;
    final Material pedestalBlock;
    final Material barBackgroundBlock;

    final String nameFormat;
    final String infoFormat;
    final String subtitleFormat;
    final String tileLabelFormat;
    final String tileValueFormat;
    final String tabFormat;
    final String tabSelectedFormat;

    final List<Tile> tiles;
    final List<Tab> tabs;
    private final ConfigurationSection messages;

    BoardConfig(FileConfiguration config, Logger logger) {
        this.placeDistance = readFiniteDouble(config, "board.distance", 4.5, 0.5);
        this.viewDistance = readFiniteDouble(config, "board.view-distance", 24.0, 1.0);
        this.scale = readFiniteDouble(config, "board.scale", 1.0, 0.2);
        this.refreshTicks = Math.max(1, config.getInt("board.refresh-ticks", 20));
        this.lookAtViewer = config.getBoolean("board.look-at-viewer", true);
        this.copyEquipment = config.getBoolean("board.copy-equipment", false);
        this.animate = config.getBoolean("board.animate", true);
        this.spin = config.getBoolean("board.spin", true);
        this.flipIcons = config.getBoolean("board.flip-icons", false);

        this.clickSound = config.getString("sounds.click", "");
        this.pageSound = config.getString("sounds.page", "");

        this.tileBlock = readBlockMaterial(config, "style.tile-block", Material.BLACK_CONCRETE, logger);
        this.pedestalBlock = readItemMaterial(config, "style.pedestal-block", Material.POLISHED_BLACKSTONE, logger);
        this.barBackgroundBlock = readBlockMaterial(config, "style.bar-background", Material.GRAY_CONCRETE, logger);

        this.nameFormat = config.getString("style.name", "<white><bold>{player}");
        this.infoFormat = config.getString("style.info", "<green>● ONLINE</green>  <dark_gray>/</dark_gray>  {color}<bold>{period}");
        this.subtitleFormat = config.getString("style.subtitle", "");
        this.tileLabelFormat = config.getString("style.tile-label", "{color}{label}");
        this.tileValueFormat = config.getString("style.tile-value", "<white><bold>{value}");
        this.tabFormat = config.getString("style.tab", "<#8a8a8a>{label}");
        this.tabSelectedFormat = config.getString("style.tab-selected", "{color}<bold>{label}");

        this.messages = config.getConfigurationSection("messages");

        this.tiles = List.copyOf(loadTiles(config, logger));
        this.tabs = List.copyOf(loadTabs(config, logger));
    }

    String message(String key) {
        if (messages == null) {
            return "";
        }
        String text = messages.getString(key);
        if (text == null || text.isEmpty()) {
            return "";
        }
        String prefix = messages.getString("prefix", "");
        return prefix + text;
    }

    private static List<Tile> loadTiles(FileConfiguration config, Logger logger) {
        List<Tile> loaded = new ArrayList<>();
        List<Map<?, ?>> rawTiles = config.getMapList("tiles");
        if (rawTiles.size() > MAX_TILES) {
            logger.warning("Configured " + rawTiles.size() + " tiles; only the first " + MAX_TILES + " will be shown.");
        }

        for (Map<?, ?> entry : rawTiles) {
            if (loaded.size() >= MAX_TILES) {
                break;
            }

            Material icon = parseItemMaterial(readString(entry, "icon", "PAPER"), Material.PAPER, logger);
            String label = readString(entry, "label", "");

            Map<Period, String> periodValues = new EnumMap<>(Period.class);
            String defaultValue = "";
            Object rawValue = entry.get("value");

            if (rawValue instanceof Map<?, ?> perPeriod) {
                for (Map.Entry<?, ?> pair : perPeriod.entrySet()) {
                    String key = String.valueOf(pair.getKey());
                    String val = pair.getValue() == null ? "" : String.valueOf(pair.getValue());
                    if (key.equalsIgnoreCase("default")) {
                        defaultValue = val;
                    } else {
                        Period period = Period.parse(key);
                        if (period != null) {
                            periodValues.put(period, val);
                        } else {
                            logger.warning("Unknown period '" + key + "' in tile '" + label + "'");
                        }
                    }
                }
            } else {
                defaultValue = readString(entry, "value", "");
            }

            String rawBar = readString(entry, "bar", null);
            String bar = (rawBar == null || rawBar.isBlank()) ? null : rawBar;

            Material stripOverride = null;
            if (entry.containsKey("strip")) {
                String rawStrip = readString(entry, "strip", "");
                if (!rawStrip.isBlank()) {
                    stripOverride = parseOptionalBlockMaterial(rawStrip, logger);
                }
            }

            loaded.add(new Tile(icon, label, Collections.unmodifiableMap(periodValues), defaultValue, bar, stripOverride));
        }
        return loaded;
    }

    private static List<Tab> loadTabs(FileConfiguration config, Logger logger) {
        List<Tab> loaded = new ArrayList<>();
        ConfigurationSection section = config.getConfigurationSection("periods");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                ConfigurationSection tabSection = section.getConfigurationSection(key);
                if (tabSection == null) {
                    logger.warning("Period '" + key + "' must be a configuration section; skipping.");
                    continue;
                }
                Period period = Period.parse(key);
                if (period == null) {
                    logger.warning("Unknown period '" + key + "' (expected all_time, monthly, weekly, or daily)");
                    continue;
                }
                if (!tabSection.getBoolean("enabled", true)) {
                    continue;
                }
                if (loaded.size() >= MAX_TABS) {
                    logger.warning("More than " + MAX_TABS + " periods enabled; ignoring '" + key + "'.");
                    continue;
                }

                Material icon = readItemMaterial(tabSection, "icon", Material.CLOCK, logger);
                String label = tabSection.getString("label", key.toUpperCase(Locale.ROOT));
                String color = tabSection.getString("color", "#ff4d4d");
                Material accent = readBlockMaterial(tabSection, "accent", Material.RED_CONCRETE, logger);

                loaded.add(new Tab(period, icon, label, color, accent));
            }
        }

        if (loaded.isEmpty()) {
            loaded.add(new Tab(Period.ALL_TIME, Material.NETHER_STAR, "ALL TIME", "#ff4d4d", Material.RED_CONCRETE));
        }
        return loaded;
    }

    private static double readFiniteDouble(FileConfiguration config, String path, double fallback, double min) {
        double value = config.getDouble(path, fallback);
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, value);
    }

    private static String readString(Map<?, ?> map, String key, String fallback) {
        Object value = map.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    private static Material readBlockMaterial(ConfigurationSection section, String path, Material fallback, Logger logger) {
        String raw = section.getString(path);
        return raw == null ? fallback : parseBlockMaterial(raw, fallback, logger);
    }

    private static Material readItemMaterial(ConfigurationSection section, String path, Material fallback, Logger logger) {
        String raw = section.getString(path);
        return raw == null ? fallback : parseItemMaterial(raw, fallback, logger);
    }

    private static Material parseBlockMaterial(String raw, Material fallback, Logger logger) {
        Material material = Material.matchMaterial(raw);
        if (material == null || !material.isBlock()) {
            logger.warning("Invalid block material '" + raw + "', using " + fallback);
            return fallback;
        }
        return material;
    }

    private static Material parseOptionalBlockMaterial(String raw, Logger logger) {
        Material material = Material.matchMaterial(raw);
        if (material == null || !material.isBlock()) {
            logger.warning("Invalid block material '" + raw + "' for strip; using tab accent instead.");
            return null;
        }
        return material;
    }

    private static Material parseItemMaterial(String raw, Material fallback, Logger logger) {
        Material material = Material.matchMaterial(raw);
        if (material == null || !material.isItem()) {
            logger.warning("Invalid item material '" + raw + "', using " + fallback);
            return fallback;
        }
        return material;
    }
}
