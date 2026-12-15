package dev.trick.statsplus;

import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class StatContext {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final Pattern PAPI_PATTERN = Pattern.compile("%([^%\\s]+)%");
    private static final Pattern LEGACY_AMPERSAND = Pattern.compile("&(?:[0-9a-fA-Fk-oK-OrR]|#[0-9a-fA-F]{6}|[xX](?:&[0-9a-fA-F]){6})");

    private final Player player;
    private final boolean placeholderApiEnabled;
    private Period currentPeriod = Period.ALL_TIME;

    StatContext(Player player) {
        this.player = player;
        this.placeholderApiEnabled = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
    }

    Period period() {
        return currentPeriod;
    }

    void setPeriod(Period period) {
        this.currentPeriod = period;
    }

    String format(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }

        String resolved = text
                .replace("{player}", MINI_MESSAGE.escapeTags(player.getName()))
                .replace("{period}", currentPeriod.displayName());

        if (!placeholderApiEnabled || resolved.indexOf('%') < 0) {
            return resolved;
        }
        return replacePlaceholderApi(resolved);
    }

    double parseNumber(String text) {
        if (text == null || text.isBlank()) {
            return -1;
        }
        String stripped = MiniMessage.miniMessage().stripTags(format(text));
        String digits = stripped.replaceAll("[^0-9.\\-]", "");
        try {
            return Double.parseDouble(digits);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private String replacePlaceholderApi(String text) {
        Matcher matcher = PAPI_PATTERN.matcher(text);
        StringBuilder result = new StringBuilder();

        while (matcher.find()) {
            String token = matcher.group();
            String value = PlaceholderAPI.setPlaceholders(player, token);
            String converted = token.equals(value) ? MINI_MESSAGE.escapeTags(token) : formatPlaceholderValue(value);
            matcher.appendReplacement(result, Matcher.quoteReplacement(converted));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String formatPlaceholderValue(String text) {
        if (text.indexOf('§') >= 0) {
            return MINI_MESSAGE.serialize(LegacyComponentSerializer.legacySection().deserialize(text));
        }
        if (LEGACY_AMPERSAND.matcher(text).find()) {
            return MINI_MESSAGE.serialize(LegacyComponentSerializer.legacyAmpersand().deserialize(text));
        }
        return MINI_MESSAGE.escapeTags(text);
    }
}
