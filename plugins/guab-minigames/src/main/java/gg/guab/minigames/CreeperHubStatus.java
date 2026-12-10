package gg.guab.minigames;

import java.util.Locale;

/**
 * The live text for the {@code creeper} hub tile. Everything here is free of
 * Bukkit types so the label, tooltip and status strip can be tested without a
 * running server.
 */
final class CreeperHubStatus {

    static final String LABEL = "Creeper PvP";
    static final String IN_PIT_LABEL = "Leave Creeper PvP";
    static final String TOOLTIP = "Click to join the pit";
    static final String IN_PIT_TOOLTIP = "Click to leave the pit";

    private CreeperHubStatus() {
    }

    static String labelText(boolean inPit) {
        return inPit ? IN_PIT_LABEL : LABEL;
    }

    static String tooltipText(boolean inPit) {
        return inPit ? IN_PIT_TOOLTIP : TOOLTIP;
    }

    /**
     * The live state: the fighter count while a round is running, otherwise
     * whether the pit accepts new fighters.
     */
    static String state(boolean open, int fighters) {
        int count = Math.max(0, fighters);
        if (count > 0) {
            return count + " fighting";
        }
        return open ? "Open" : "Closed";
    }

    /**
     * The status strip: state plus the compact arena place when it is known,
     * for example {@code 3 fighting · Desert · x 32 / z 480}.
     */
    static String status(boolean open, int fighters,
                         String biomeKey, double centreX, double centreZ) {
        String state = state(open, fighters);
        String place = place(biomeKey, centreX, centreZ);
        return place == null ? state : state + " · " + place;
    }

    /** {@code Desert · x 32 / z 480}, or {@code null} when the place is not known. */
    static String place(String biomeKey, double centreX, double centreZ) {
        String biome = biomeLabel(biomeKey);
        if (biome == null || !Double.isFinite(centreX) || !Double.isFinite(centreZ)) {
            return null;
        }
        return biome + " · x " + Math.round(centreX) + " / z " + Math.round(centreZ);
    }

    /** {@code minecraft:snowy_plains} becomes {@code Snowy plains}. */
    static String biomeLabel(String key) {
        if (key == null) {
            return null;
        }
        String value = key.trim();
        int namespace = value.indexOf(':');
        if (namespace >= 0) {
            value = value.substring(namespace + 1);
        }
        if (value.isEmpty() || "unknown".equals(value.toLowerCase(Locale.ROOT))) {
            return null;
        }
        value = value.replace('_', ' ');
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }
}
