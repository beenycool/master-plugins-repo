package gg.guab.items;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Snapshot of config.yml. Values are clamped to safe ranges so a bad edit cannot
 * send players into orbit or create impossible potion effects.
 */
public record ItemsConfig(
        double windChargePower,
        double windChargeVerticalBoost,
        double windChargeRadius,
        double windChargeKnockback,
        double windChargeKnockbackVertical,
        boolean windChargeConsume,
        int windChargeCooldownSeconds,
        int cloudStepCharges,
        double cloudStepJumpVelocity,
        int cloudStepCooldownSeconds,
        int cloudStepSoftLandingSeconds,
        int beerCooldownSeconds,
        int beerTapCooldownSeconds,
        double beerConsumeSeconds,
        boolean beerReturnEmptyBottle,
        boolean beerStatusBar,
        BeerEffects beerEffects,
        int maxGiveAmount) {

    public record BeerEffect(PotionEffectType type, int durationTicks, int amplifier) {
    }

    /**
     * The built-in pub effect layer. {@code beer.styles.<id>.effects} is a
     * separate extra list and is not controlled by these switches.
     */
    public record BeerEffects(
            boolean enabled,
            boolean styleEffects,
            boolean abvScaling,
            boolean hangover,
            boolean tierParticles,
            Map<String, Integer> styleSeconds) {

        public BeerEffects {
            styleSeconds = Map.copyOf(styleSeconds);
        }
    }

    public static ItemsConfig load(GuabItemsPlugin plugin) {
        FileConfiguration cfg = plugin.getConfig();
        return new ItemsConfig(
                Math.clamp(cfg.getDouble("wind-charge.power", 1.8), 0.0, 10.0),
                Math.clamp(cfg.getDouble("wind-charge.vertical-boost", 0.6), -2.0, 5.0),
                Math.clamp(cfg.getDouble("wind-charge.radius", 5.0), 0.0, 32.0),
                Math.clamp(cfg.getDouble("wind-charge.knockback", 1.2), 0.0, 10.0),
                Math.clamp(cfg.getDouble("wind-charge.knockback-vertical", 0.35), -2.0, 5.0),
                cfg.getBoolean("wind-charge.consume", true),
                Math.max(0, cfg.getInt("wind-charge.cooldown-seconds", 8)),
                Math.clamp(cfg.getInt("cloud-step.charges", 3), 1, CloudStep.MAX_CHARGES),
                Math.clamp(cfg.getDouble("cloud-step.jump-velocity", 0.72), 0.3, 1.6),
                Math.max(0, cfg.getInt("cloud-step.cooldown-seconds",
                        cfg.getInt("jump-boost.cooldown-seconds", 30))),
                Math.max(0, cfg.getInt("cloud-step.soft-landing-seconds", 4)),
                Math.max(0, cfg.getInt("beer.cooldown-seconds", 2)),
                Math.max(0, cfg.getInt("beer.tap-cooldown-seconds", 1)),
                Math.clamp(cfg.getDouble("beer.consume-seconds", 1.1), 0.2, 5.0),
                cfg.getBoolean("beer.return-empty-bottle", false),
                cfg.getBoolean("beer.status-bar", true),
                loadBeerEffects(cfg),
                Math.clamp(cfg.getInt("command.max-give-amount", 64), 1, 2304));
    }

    private static BeerEffects loadBeerEffects(FileConfiguration cfg) {
        Map<String, Integer> seconds = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : BeerEffectRules.DEFAULT_STYLE_SECONDS.entrySet()) {
            seconds.put(entry.getKey(), Math.clamp(
                    cfg.getInt("beer.effects.style-seconds." + entry.getKey(), entry.getValue()),
                    1, 120));
        }
        return new BeerEffects(
                cfg.getBoolean("beer.effects.enabled", true),
                cfg.getBoolean("beer.effects.style-effects", true),
                cfg.getBoolean("beer.effects.abv-scaling", true),
                cfg.getBoolean("beer.effects.hangover", true),
                cfg.getBoolean("beer.effects.tier-particles", true),
                seconds);
    }

    public static List<BeerEffect> parseEffects(List<?> raw) {
        List<BeerEffect> effects = new ArrayList<>();
        if (raw == null) {
            return effects;
        }
        for (Object entry : raw) {
            if (entry instanceof ConfigurationSection section) {
                effect(section.getString("type"),
                        section.getInt("duration-seconds", 8),
                        section.getInt("amplifier", 0)).ifPresent(effects::add);
            } else if (entry instanceof java.util.Map<?, ?> map) {
                effect(string(map.get("type")),
                        number(map.get("duration-seconds"), 8),
                        number(map.get("amplifier"), 0)).ifPresent(effects::add);
            }
        }
        return effects;
    }

    private static java.util.Optional<BeerEffect> effect(String name, int durationSeconds, int amplifier) {
        PotionEffectType type = resolveEffect(name);
        if (type == null) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(new BeerEffect(
                type,
                Math.max(1, durationSeconds) * 20,
                Math.clamp(amplifier, 0, 255)));
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }

    private static int number(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    public static PotionEffectType resolveEffect(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String id = name.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (!id.contains(":")) {
            id = "minecraft:" + id;
        }
        try {
            return Registry.MOB_EFFECT.get(NamespacedKey.fromString(id));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    public long beerCooldownMillis() {
        return beerCooldownSeconds * 1000L;
    }

    public long windChargeCooldownMillis() {
        return windChargeCooldownSeconds * 1000L;
    }

    public long cloudStepCooldownMillis() {
        return cloudStepCooldownSeconds * 1000L;
    }

    public long cloudStepSoftLandingMillis() {
        return cloudStepSoftLandingSeconds * 1000L;
    }
}
