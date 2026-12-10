package gg.guab.items;

import java.util.List;
import java.util.Map;

/**
 * Pure planning for the pub's effects. Keeping this free of Bukkit types makes
 * the style signatures, ABV scaling and tier ladder testable without a server.
 *
 * <p>Every amplifier is capped at I. The tier refresh effects are re-applied
 * while the tier holds; one-shot effects (nausea, darkness) are only applied
 * when the player enters that tier.</p>
 */
final class BeerEffectRules {

    /** The potion effects the pub's built-in layer can hand out. */
    enum Kind {
        SPEED,
        RESISTANCE,
        STRENGTH,
        JUMP_BOOST,
        REGENERATION,
        SLOWNESS,
        NAUSEA,
        DARKNESS,
        WEAKNESS
    }

    /** One planned effect. {@code refresh} means re-apply while the tier holds. */
    record Effect(Kind kind, int seconds, int amplifier, boolean refresh) {

        Effect {
            amplifier = Math.clamp(amplifier, 0, 1);
        }

        Effect(Kind kind, int seconds, int amplifier) {
            this(kind, seconds, amplifier, false);
        }
    }

    /** Default base duration for a style, before ABV scaling. */
    static final Map<String, Integer> DEFAULT_STYLE_SECONDS = Map.of(
            "lager", 15,
            "stout", 15,
            "ale", 12,
            "cider", 15,
            "alcohol_free", 6);

    /** The signature effect each style adds to every pint. */
    private static final Map<String, Kind> SIGNATURES = Map.of(
            "lager", Kind.SPEED,
            "stout", Kind.RESISTANCE,
            "ale", Kind.STRENGTH,
            "cider", Kind.JUMP_BOOST,
            "alcohol_free", Kind.REGENERATION);

    /** A short refresh that outlives the one-second meter tick. */
    private static final int TIER_REFRESH_SECONDS = 6;

    private BeerEffectRules() {
    }

    /** Tier level 0 (sober) through 5 (absolutely Wetherspoons). */
    static int tierLevel(double units) {
        return DrunkTiers.levelFor(units);
    }

    /**
     * Scales a base duration by ABV. A normal 4% pint is the base; weak pints
     * shorten and strong pints lengthen within 0.8x–1.4x. Alcohol-free stays at
     * its base because there is no alcohol to scale.
     */
    static int scaledSeconds(int baseSeconds, double abv, boolean scaling) {
        int base = Math.max(1, baseSeconds);
        if (!scaling || abv <= 0.0) {
            return base;
        }
        double factor = Math.clamp(1.0 + (abv - 4.0) / 20.0, 0.8, 1.4);
        return Math.max(1, (int) Math.round(base * factor));
    }

    /**
     * The pint's signature effect, or null for an unknown or lethal style.
     * Amplifiers never exceed I.
     */
    static Effect styleEffect(String styleId, double abv, boolean scaling,
                              Map<String, Integer> baseSeconds) {
        if (styleId == null || baseSeconds == null) {
            return null;
        }
        Kind kind = SIGNATURES.get(styleId);
        Integer base = baseSeconds.get(styleId);
        if (kind == null || base == null) {
            return null;
        }
        return new Effect(kind, scaledSeconds(base, abv, scaling), 0);
    }

    /**
     * The effects for a tier. Tipsy adds nothing negative; Merry/Drunk/Wrecked
     * hug a refreshed Slowness I, and the top tier adds Slowness II plus short
     * nausea and a subtle darkness.
     */
    static List<Effect> tierEffects(int level) {
        return switch (level) {
            case 2 -> List.of(
                    new Effect(Kind.SLOWNESS, TIER_REFRESH_SECONDS, 0, true));
            case 3 -> List.of(
                    new Effect(Kind.SLOWNESS, TIER_REFRESH_SECONDS, 0, true),
                    new Effect(Kind.NAUSEA, 8, 0));
            case 4 -> List.of(
                    new Effect(Kind.SLOWNESS, TIER_REFRESH_SECONDS, 0, true));
            case 5 -> List.of(
                    new Effect(Kind.SLOWNESS, TIER_REFRESH_SECONDS, 1, true),
                    new Effect(Kind.NAUSEA, 6, 0),
                    new Effect(Kind.DARKNESS, 4, 0));
            default -> List.of();
        };
    }

    /** The morning-after set: nausea and weakness first, then the wobble. */
    static List<Effect> hangoverEffects() {
        return List.of(
                new Effect(Kind.NAUSEA, 10, 0),
                new Effect(Kind.WEAKNESS, 10, 0),
                new Effect(Kind.SLOWNESS, 5, 0));
    }
}
