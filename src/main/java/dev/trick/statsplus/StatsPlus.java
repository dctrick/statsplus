package dev.trick.statsplus;

import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class StatsPlus extends JavaPlugin {

    private volatile BoardConfig boardConfig;
    private BoardManager boardManager;
    private NamespacedKey boardTagKey;

    @Override
    public void onEnable() {
        boardTagKey = new NamespacedKey(this, "board");

        saveDefaultConfig();
        boardConfig = new BoardConfig(getConfig(), getLogger());

        if (!getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            getLogger().warning("PlaceholderAPI not found. %placeholders% will not be parsed.");
        }

        boardManager = new BoardManager(this);
        getServer().getPluginManager().registerEvents(new BoardListener(boardManager), this);
        boardManager.start();

        PluginCommand command = getCommand("statsplus");
        if (command != null) {
            StatsCommand handler = new StatsCommand(this);
            command.setExecutor(handler);
            command.setTabCompleter(handler);
        }
    }

    @Override
    public void onDisable() {
        if (boardManager != null) {
            boardManager.closeAll();
        }
    }

    void reload() {
        reloadConfig();
        boardConfig = new BoardConfig(getConfig(), getLogger());
        boardManager.rebuildAll();
    }

    BoardConfig boardConfig() {
        return boardConfig;
    }

    BoardManager boardManager() {
        return boardManager;
    }

    NamespacedKey boardTagKey() {
        return boardTagKey;
    }
}
