package dev.trick.statsplus;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class StatsCommand implements TabExecutor {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final List<String> SUBCOMMANDS = List.of("place", "remove", "list", "reload");

    private final StatsPlus plugin;

    StatsCommand(StatsPlus plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            String @NotNull [] args
    ) {
        if (!sender.hasPermission("statsplus.admin")) {
            send(sender, "no-permission");
            return true;
        }

        if (args.length == 0) {
            send(sender, "usage", "{label}", label);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "place" -> handlePlace(sender, args);
            case "remove" -> handleRemove(sender, label, args);
            case "list" -> handleList(sender);
            case "reload" -> {
                plugin.reload();
                send(sender, "reloaded");
            }
            default -> send(sender, "usage", "{label}", label);
        }
        return true;
    }

    private void handlePlace(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            send(sender, "player-only");
            return;
        }

        BoardManager manager = plugin.boardManager();
        String requestedId = args.length > 1 ? args[1] : null;

        if (requestedId != null && !requestedId.matches("[A-Za-z0-9_-]{1,32}")) {
            send(sender, "invalid-name");
            return;
        }

        Location target = StatsBoard.inFrontOf(player, plugin.boardConfig().placeDistance);
        String placedId = requestedId != null
                ? manager.place(requestedId, target)
                : manager.placeNext(target);

        if (placedId == null) {
            send(sender, "exists", "{id}", requestedId);
            return;
        }

        send(sender, "placed", "{id}", placedId);
    }

    private void handleRemove(CommandSender sender, String label, String[] args) {
        Location nearby = sender instanceof Player player ? player.getLocation() : null;
        if (args.length < 2 && nearby == null) {
            send(sender, "usage", "{label}", label);
            return;
        }

        String requestedId = args.length > 1 ? args[1] : null;
        BoardManager.PlacedBoard removed = plugin.boardManager().remove(requestedId, nearby);

        if (removed == null) {
            if (requestedId != null) {
                send(sender, "unknown", "{id}", requestedId);
            } else {
                send(sender, "none-nearby");
            }
            return;
        }

        send(sender, "removed", "{id}", removed.id);
    }

    private void handleList(CommandSender sender) {
        var boards = plugin.boardManager().all();
        send(sender, "list", "{count}", String.valueOf(boards.size()));

        for (BoardManager.PlacedBoard board : boards) {
            send(
                    sender,
                    "list-entry",
                    "{id}", board.id,
                    "{world}", board.world,
                    "{x}", String.valueOf((int) Math.floor(board.x)),
                    "{y}", String.valueOf((int) Math.floor(board.y)),
                    "{z}", String.valueOf((int) Math.floor(board.z))
            );
        }
    }

    @Override
    public List<String> onTabComplete(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            String @NotNull [] args
    ) {
        if (!sender.hasPermission("statsplus.admin")) {
            return List.of();
        }

        List<String> candidates = new ArrayList<>();
        if (args.length == 1) {
            candidates.addAll(SUBCOMMANDS);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
            for (BoardManager.PlacedBoard board : plugin.boardManager().all()) {
                candidates.add(board.id);
            }
        }

        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                matches.add(candidate);
            }
        }
        return matches;
    }

    private void send(CommandSender recipient, String key, String... replacements) {
        String message = plugin.boardConfig().message(key);
        if (message.isEmpty()) {
            return;
        }
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            message = message.replace(replacements[i], MINI_MESSAGE.escapeTags(replacements[i + 1]));
        }
        recipient.sendMessage(MINI_MESSAGE.deserialize(message));
    }
}
