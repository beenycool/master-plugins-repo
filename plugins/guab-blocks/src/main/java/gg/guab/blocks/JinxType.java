package gg.guab.blocks;

import java.util.List;
import java.util.Locale;

/**
 * The physical jinx flavours that replaced the old nausea/action-bar potion
 * prank. Each flavour is a short attribute twist; {@link JinxManager} also
 * flashes one 12-tick post effect so the prank reads instantly without leaving
 * a lingering potion icon.
 *
 * <p>The enum is deliberately free of Bukkit types: unit tests can assert the
 * registry without booting a server.</p>
 */
public enum JinxType {

    /** Tiny victim: scale 1.0 -> 0.45. */
    SHRINK("shrink", "Tiny", 1.7f, false,
            List.of(new AttributeTwist("scale", -0.55, AttributeTwist.Operation.ADD_NUMBER))),

    /** Giant victim: scale 1.0 -> 1.55. */
    GIANT("giant", "Giant", 0.65f, false,
            List.of(new AttributeTwist("scale", 0.55, AttributeTwist.Operation.ADD_NUMBER))),

    /** Blue-ice feet: friction 0.6 -> ~0.98 for six seconds. */
    FROST("frost", "Slippery", 0.9f, false,
            List.of(new AttributeTwist("friction_modifier", 0.38, AttributeTwist.Operation.ADD_NUMBER))),

    /** No step-up plus a touch of slowness: every kerb becomes a wall. */
    TRIP("trip", "Tripper", 1.25f, true,
            List.of(new AttributeTwist("step_height", -0.6, AttributeTwist.Operation.ADD_NUMBER)));

    private final String id;
    private final String displayName;
    private final float pitch;
    private final boolean slowness;
    private final List<AttributeTwist> twists;

    JinxType(String id, String displayName, float pitch, boolean slowness, List<AttributeTwist> twists) {
        this.id = id;
        this.displayName = displayName;
        this.pitch = pitch;
        this.slowness = slowness;
        this.twists = List.copyOf(twists);
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    /** Pitch for the jinx sting; small victims get a high squeak, giants a low boom. */
    public float pitch() {
        return pitch;
    }

    /** Whether the shrine also applies a short level-0 slowness. */
    public boolean slowness() {
        return slowness;
    }

    public List<AttributeTwist> twists() {
        return twists;
    }

    /** Accepts jinx ids and the old potion-effect names still found in blocks.yml. */
    public static JinxType parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String id = normalize(raw);
        for (JinxType type : values()) {
            if (type.id.equals(id) || type.name().toLowerCase(Locale.ROOT).equals(id)) {
                return type;
            }
        }
        return null;
    }

    /**
     * Maps legacy {@code effect: nausea} style entries onto the closest physical
     * jinx. Unknown effects return null so callers can fall back to the config
     * list instead of failing.
     */
    public static JinxType fromLegacyEffect(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String id = normalize(raw);
        return switch (id) {
            case "nausea", "confusion", "slowness", "blindness", "darkness" -> TRIP;
            case "weakness", "mining_fatigue", "hunger" -> SHRINK;
            case "levitation", "jump_boost", "speed" -> GIANT;
            case "ice", "frost", "blue_ice" -> FROST;
            default -> null;
        };
    }

    /**
     * Resolves a blocks.yml {@code effect:} value: a current jinx id first, then
     * the old potion-effect names. Null for unknown values so callers can fall
     * back to the config list.
     */
    public static JinxType resolve(String raw) {
        JinxType type = parse(raw);
        return type != null ? type : fromLegacyEffect(raw);
    }

    private static String normalize(String raw) {
        return raw.trim().toLowerCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
    }
}
