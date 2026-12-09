package gg.guab.blocks;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

public record BlocksConfig(
        boolean enabled,
        double fakeChance,
        int fakeRestoreDelayTicks,
        Sound fakeBreakSound,
        Sound fakeCrackSound,
        int fakeCrackTicks,
        int fakeMaxGroupBlocks,
        boolean restoreOnDisable,
        List<JinxType> jinxTypes,
        int jinxMinDurationSeconds,
        int jinxMaxDurationSeconds,
        int jinxSlownessAmplifier,
        String jinxPostEffect,
        int jinxPostEffectTicks,
        int swapCooldownSeconds,
        int swapExcludeRadius,
        int swapWindupTicks,
        int inspectRangeBlocks,
        int inspectRefreshTicks,
        int perPlayerCooldownSeconds,
        int perBlockCooldownSeconds) {

    public static BlocksConfig load(GuabBlocksPlugin plugin) {
        var cfg = plugin.getConfig();

        // The pre-jinx "potion.effects" list is deliberately not read any more:
        // attribute twists replaced it. Old configs still load with the key
        // present (see config.yml) and blocks.yml "effect:" values still map the
        // legacy potion names through JinxType.fromLegacyEffect.
        List<JinxType> jinxTypes = parseJinxTypes(cfg.getStringList("jinx.types"));
        if (jinxTypes.isEmpty()) {
            jinxTypes = List.of(JinxType.SHRINK, JinxType.GIANT, JinxType.FROST, JinxType.TRIP);
        }

        int minJinx = Math.clamp(cfg.getInt("jinx.min-duration-seconds", 5), 1, 30);
        int maxJinx = Math.clamp(cfg.getInt("jinx.max-duration-seconds", 8), minJinx, 30);
        String postEffect = cfg.getString("jinx.post-effect", "minecraft:creeper");

        return new BlocksConfig(
                cfg.getBoolean("enabled", true),
                Math.clamp(cfg.getDouble("fake.chance", 0.6), 0.0, 1.0),
                Math.max(1, cfg.getInt("fake.restore-delay-ticks", 60)),
                resolveSound(cfg.getString("fake.break-sound", "block.glass.break"),
                        Sound.BLOCK_GLASS_BREAK, plugin.getLogger()),
                resolveSound(cfg.getString("fake.crack-sound", "block.stone.hit"),
                        Sound.BLOCK_STONE_HIT, plugin.getLogger()),
                Math.clamp(cfg.getInt("fake.crack-ticks", 6), 2, 20),
                Math.clamp(cfg.getInt("fake.max-group-blocks", 25), 1, 64),
                cfg.getBoolean("fake.restore-on-disable", true),
                List.copyOf(jinxTypes),
                minJinx,
                maxJinx,
                Math.clamp(cfg.getInt("jinx.slowness-amplifier", 0), 0, 255),
                postEffect == null || postEffect.isBlank() ? "minecraft:creeper" : postEffect.trim(),
                Math.clamp(cfg.getInt("jinx.post-effect-ticks", 12), 0, 60),
                Math.max(0, cfg.getInt("swap.cooldown-seconds", 30)),
                Math.max(0, cfg.getInt("swap.exclude-radius", 16)),
                Math.clamp(cfg.getInt("swap.windup-ticks", 15), 0, 60),
                Math.clamp(cfg.getInt("inspect.range-blocks", 48), 8, 128),
                Math.clamp(cfg.getInt("inspect.refresh-ticks", 20), 10, 200),
                Math.max(0, cfg.getInt("cooldowns.per-player-seconds", 5)),
                Math.max(0, cfg.getInt("cooldowns.per-block-seconds", 10)));
    }

    /** Parses {@code jinx.types}, ignoring unknown ids but keeping at least one known type. */
    public static List<JinxType> parseJinxTypes(List<String> raw) {
        List<JinxType> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (String value : raw) {
            JinxType type = JinxType.parse(value);
            if (type != null && !out.contains(type)) {
                out.add(type);
            }
        }
        return out;
    }

    public long perPlayerCooldownMillis() {
        return perPlayerCooldownSeconds * 1000L;
    }

    public long perBlockCooldownMillis() {
        return perBlockCooldownSeconds * 1000L;
    }

    public long swapCooldownMillis() {
        return swapCooldownSeconds * 1000L;
    }

    public static Sound resolveSound(String name, Sound fallback) {
        return resolveSound(name, fallback, null);
    }

    public static Sound resolveSound(String name, Sound fallback, Logger logger) {
        if (name == null || name.isBlank()) {
            return fallback;
        }
        Sound direct = enumSound(name);
        if (direct != null) {
            return direct;
        }
        String key = soundKey(name);
        if (key == null) {
            return fallback;
        }
        try {
            Sound sound = Registry.SOUNDS.get(NamespacedKey.fromString(key));
            if (sound == null) {
                if (logger != null) {
                    logger.warning("Unknown sound '" + name + "' (resolved to " + key
                            + "); falling back to " + fallback.key().asString() + ".");
                }
                return fallback;
            }
            return sound;
        } catch (IllegalArgumentException exception) {
            if (logger != null) {
                logger.warning("Invalid sound key '" + name + "' (resolved to " + key
                        + "); falling back to " + fallback.key().asString() + ".");
            }
            return fallback;
        }
    }

    public static boolean isKnownSound(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        if (enumSound(name) != null) {
            return true;
        }
        String key = soundKey(name);
        if (key == null) {
            return false;
        }
        try {
            return Registry.SOUNDS.get(NamespacedKey.fromString(key)) != null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Normalizes a sound key without destroying the underscores that are part of
     * Minecraft sound names. For example {@code block.note_block.hat} must stay
     * exactly that, not become {@code block.note.block.hat}.
     */
    public static String soundKey(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String raw = name.trim();
        if (raw.contains(":") || raw.contains(".")) {
            String id = raw.toLowerCase(Locale.ROOT);
            return id.contains(":") ? id : "minecraft:" + id;
        }
        Sound sound = enumSound(raw);
        if (sound != null) {
            return sound.key().asString();
        }
        String id = raw.toLowerCase(Locale.ROOT);
        return id.contains(":") ? id : "minecraft:" + id;
    }

    private static Sound enumSound(String name) {
        try {
            return Sound.valueOf(name.trim().toUpperCase(Locale.ROOT).replace('.', '_'));
        } catch (IllegalArgumentException | LinkageError exception) {
            return null;
        }
    }
}
