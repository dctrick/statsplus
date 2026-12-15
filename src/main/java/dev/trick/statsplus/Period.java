package dev.trick.statsplus;

import java.util.Locale;

enum Period {
    ALL_TIME,
    MONTHLY,
    WEEKLY,
    DAILY;

    static Period parse(String raw) {
        if (raw == null) {
            return null;
        }
        String normalized = raw.trim()
                .toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        try {
            return valueOf(normalized);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    String displayName() {
        return name().replace('_', ' ');
    }
}
