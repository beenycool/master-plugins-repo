package gg.guab.items;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Central table for the pub's drunk tiers, the universal drunk effects and the
 * signature effect each style adds to every pint.
 */
final class DrunkEffects {

    private DrunkEffects() {
    }

    /** One potion effect in a plan. Durations are refreshed while the tier holds. */
    record EffectSpec(PotionEffectType type, int seconds, int amplifier, boolean refresh) {

        EffectSpec {
            amplifier = Math.clamp(amplifier, 0, 1);
        }

        void apply(Player player) {
            player.addPotionEffect(new PotionEffect(type, Math.max(1, seconds) * 20, amplifier,
                    false, true, true));
        }
    }

    /** The drunk ladder, ordered from sober to absolutely Wetherspoons. */
    enum Tier {
        SOBER(0, DrunkTiers.SOBER, "Sober", NamedTextColor.GRAY),
        TIPSY(1, DrunkTiers.TIPSY, "Tipsy", NamedTextColor.YELLOW),
        MERRY(2, DrunkTiers.MERRY, "Merry", NamedTextColor.GOLD),
        DRUNK(3, DrunkTiers.DRUNK, "Drunk", NamedTextColor.RED),
        WRECKED(4, DrunkTiers.WRECKED, "Wrecked", NamedTextColor.DARK_RED),
        ABSOLUTELY_WETHERSPOONS(5, DrunkTiers.ABSOLUTELY_WETHERSPOONS,
                "Absolutely Wetherspoons", NamedTextColor.DARK_PURPLE);

        private final int level;
        private final double minimumUnits;
        private final String label;
        private final NamedTextColor colour;

        Tier(int level, double minimumUnits, String label, NamedTextColor colour) {
            this.level = level;
            this.minimumUnits = minimumUnits;
            this.label = label;
            this.colour = colour;
        }

        int level() {
            return level;
        }

        double minimumUnits() {
            return minimumUnits;
        }

        String label() {
            return label;
        }

        NamedTextColor colour() {
            return colour;
        }
    }

    /** Only the tier effects this plugin actually applied, per player. */
    private static final Map<UUID, Set<PotionEffectType>> TIER_APPLIED = new HashMap<>();

    /** Only the pint/hangover effects this plugin applied, per player. */
    private static final Map<UUID, Set<PotionEffectType>> PINT_APPLIED = new HashMap<>();

    /** When each player is next allowed to stumble, in epoch millis. */
    private static final Map<UUID, Long> NEXT_STUMBLE = new HashMap<>();

    /** A stumble can only happen this often. */
    private static final long STUMBLE_COOLDOWN_MILLIS = 12_000L;
    /** Chance per one-second check once the cooldown has expired. */
    private static final int STUMBLE_CHANCE = 8;

    static Tier forUnits(double units) {
        Tier[] tiers = Tier.values();
        return tiers[DrunkTiers.levelFor(units)];
    }

    /**
     * Applies or refreshes the tier. Entry effects (nausea, darkness) only land
     * when the tier changes; the short Slowness refresh is reapplied while the
     * tier holds so it expires cleanly when the player sobers up.
     */
    static void applyTier(Player player, Tier tier, Tier previous) {
        if (tier == Tier.SOBER) {
            clearTier(player);
            return;
        }
        boolean changed = previous != tier;
        if (changed) {
            clearTier(player);
        }
        for (BeerEffectRules.Effect effect : BeerEffectRules.tierEffects(tier.level())) {
            if (changed || effect.refresh()) {
                applyTracked(TIER_APPLIED, player, spec(effect));
            }
        }
    }

    /** Every pint's style signature, applied immediately even before tipsy. */
    static void applyPint(Player player, String styleId, double abv,
                          ItemsConfig.BeerEffects settings) {
        if (!settings.enabled() || !settings.styleEffects()) {
            return;
        }
        BeerEffectRules.Effect effect = BeerEffectRules.styleEffect(
                styleId, abv, settings.abvScaling(), settings.styleSeconds());
        if (effect != null) {
            applyTracked(PINT_APPLIED, player, spec(effect));
        }
    }

    /**
     * The tier 4+ look: a slow amber ring at the player's feet. It is subtle on
     * purpose and never sits at eye level, so the dartboard and the bar stay
     * readable.
     */
    static void ambient(Player player, Tier tier, int tickCounter) {
        if (tier.level() < Tier.WRECKED.level() || player.getWorld() == null) {
            return;
        }
        if (tickCounter % 2 != 0) {
            return;
        }
        long phase = tickCounter / 2L;
        var world = player.getWorld();
        var base = player.getLocation();
        int points = tier.level() >= Tier.ABSOLUTELY_WETHERSPOONS.level() ? 8 : 6;
        double radius = tier.level() >= Tier.ABSOLUTELY_WETHERSPOONS.level() ? 1.9 : 1.5;
        for (int index = 0; index < points; index++) {
            double angle = phase * 0.16 + (Math.PI * 2.0 * index / points);
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            double y = 0.12 + Math.sin(angle * 2.0 + phase * 0.12) * 0.06;
            world.spawnParticle(Particle.DUST, base.clone().add(x, y, z), 1,
                    0.04, 0.02, 0.04, 0.0,
                    new Particle.DustOptions(Color.fromRGB(0xF2A93B), 0.8f));
        }
    }

    /** The small amber ring that lands under the feet when a pint is finished. */
    static void pintRing(Player player) {
        if (player.getWorld() == null) {
            return;
        }
        var base = player.getLocation();
        for (int index = 0; index < 10; index++) {
            double angle = Math.PI * 2.0 * index / 10;
            player.getWorld().spawnParticle(Particle.DUST,
                    base.clone().add(Math.cos(angle) * 0.55, 0.12, Math.sin(angle) * 0.55),
                    1, 0.02, 0.01, 0.02, 0.0,
                    new Particle.DustOptions(Color.fromRGB(0xF2A93B), 0.9f));
        }
    }

    /**
     * A rare stagger at Wrecked+: a short nudge and a hiccup, no more than once
     * every twelve seconds. Never teleports and never takes the room away.
     *
     * @return true when a stumble happened and the caller should toast it
     */
    static boolean maybeStumble(Player player, Tier tier) {
        if (tier.level() < Tier.WRECKED.level() || player.getWorld() == null) {
            return false;
        }
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        if (now < NEXT_STUMBLE.getOrDefault(id, 0L)) {
            return false;
        }
        if (ThreadLocalRandom.current().nextInt(100) >= STUMBLE_CHANCE) {
            return false;
        }
        NEXT_STUMBLE.put(id, now + STUMBLE_COOLDOWN_MILLIS);
        double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2.0);
        Vector velocity = player.getVelocity();
        player.setVelocity(velocity.add(new Vector(
                Math.cos(angle) * 0.16, 0.02, Math.sin(angle) * 0.16)));
        GuabSounds.play(player, GuabSounds.HICCUP, 0.6f, 0.9f);
        return true;
    }

    /** The morning-after effects, all amplifier I and short. */
    static void applyHangover(Player player) {
        for (BeerEffectRules.Effect effect : BeerEffectRules.hangoverEffects()) {
            applyTracked(PINT_APPLIED, player, spec(effect));
        }
    }

    private static EffectSpec spec(BeerEffectRules.Effect effect) {
        return new EffectSpec(typeOf(effect.kind()), effect.seconds(),
                effect.amplifier(), effect.refresh());
    }

    private static PotionEffectType typeOf(BeerEffectRules.Kind kind) {
        return switch (kind) {
            case SPEED -> PotionEffectType.SPEED;
            case RESISTANCE -> PotionEffectType.RESISTANCE;
            case STRENGTH -> PotionEffectType.STRENGTH;
            case JUMP_BOOST -> PotionEffectType.JUMP_BOOST;
            case REGENERATION -> PotionEffectType.REGENERATION;
            case SLOWNESS -> PotionEffectType.SLOWNESS;
            case NAUSEA -> PotionEffectType.NAUSEA;
            case DARKNESS -> PotionEffectType.DARKNESS;
            case WEAKNESS -> PotionEffectType.WEAKNESS;
        };
    }

    private static void applyTracked(Map<UUID, Set<PotionEffectType>> applied,
                                     Player player, EffectSpec effect) {
        effect.apply(player);
        applied.computeIfAbsent(player.getUniqueId(),
                id -> new HashSet<>()).add(effect.type());
    }

    /** Removes only the tier effects this plugin applied. */
    static void clearTier(Player player) {
        Set<PotionEffectType> types = TIER_APPLIED.remove(player.getUniqueId());
        if (types == null) {
            return;
        }
        // A hangover can own the same potion type (nausea/slowness); leave those
        // alone so sobering up does not cut the morning after short.
        Set<PotionEffectType> pint = PINT_APPLIED.getOrDefault(player.getUniqueId(), Set.of());
        for (PotionEffectType type : types) {
            if (!pint.contains(type)) {
                player.removePotionEffect(type);
            }
        }
    }

    /**
     * Removes the tier and every pint/hangover effect the pub applied. A Speed
     * potion from another source is left alone unless the pub handed out Speed.
     */
    static void clear(Player player) {
        NEXT_STUMBLE.remove(player.getUniqueId());
        removeApplied(TIER_APPLIED, player.getUniqueId(), player);
        removeApplied(PINT_APPLIED, player.getUniqueId(), player);
    }

    static void forget(UUID player) {
        TIER_APPLIED.remove(player);
        PINT_APPLIED.remove(player);
        NEXT_STUMBLE.remove(player);
    }

    private static void removeApplied(Map<UUID, Set<PotionEffectType>> applied,
                                      UUID id, Player player) {
        Set<PotionEffectType> types = applied.remove(id);
        if (types == null) {
            return;
        }
        for (PotionEffectType type : types) {
            player.removePotionEffect(type);
        }
    }
}
