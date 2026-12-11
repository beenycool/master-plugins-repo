package gg.guab.rickroll;

import org.bukkit.GameMode;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

public record RickrollConfig(
        double chance,
        long cooldownMillis,
        int testCooldownSeconds,
        int stopMinSeconds,
        boolean packEnabled,
        String packUrl,
        boolean preload,
        boolean remindOnDecline,
        int declineRetries,
        int declineRetrySeconds,
        int packTimeoutSeconds,
        String packFile,
        String worldName,
        int introTicks,
        int fallbackSeconds,
        double screenWidth,
        double screenHeight,
        int showSeconds,
        double lyricsOffsetSeconds,
        int fps,
        int frameCount,
        String sha1,
        boolean postEffectsEnabled,
        String blurKey,
        String flashKey,
        int flashTicks,
        boolean cameraIntroEnabled,
        int cameraIntroDurationTicks,
        boolean paused,
        List<String> ignoreWorlds,
        Set<GameMode> ignoreGameModes,
        int joinGraceSeconds,
        int teleportGraceSeconds,
        boolean ignoreVehicles,
        boolean ignoreGliding) {

    public RickrollConfig {
        ignoreWorlds = ignoreWorlds == null ? List.of() : List.copyOf(ignoreWorlds);
        ignoreGameModes = ignoreGameModes == null ? Set.of() : Set.copyOf(ignoreGameModes);
    }

    public static RickrollConfig load(GuabRickrollPlugin plugin) {
        var cfg = plugin.getConfig();

        Properties props = new Properties();
        Path propsPath = plugin.getDataFolder().toPath().resolve("pack.properties");
        if (Files.isRegularFile(propsPath)) {
            try (Reader reader = Files.newBufferedReader(propsPath)) {
                props.load(reader);
            } catch (IOException exception) {
                plugin.getLogger().warning("Could not read pack.properties: " + exception.getMessage());
            }
        }

        int fps = Math.clamp(parseInt(props.getProperty("fps"), cfg.getInt("pack.fps", 10)), 1, 20);
        int frames = Math.max(1, parseInt(props.getProperty("frames"), 1));
        int duration = Math.max(1, parseInt(props.getProperty("duration"), cfg.getInt("show-seconds", 30)));

        // Deprecated legacy fallback only. Activity suppression comes from
        // GuabCore's ActivityService; an unset or empty list means no world is
        // ignored by name.
        List<String> ignoreWorlds = cfg.getStringList("trigger.ignore-worlds");

        boolean packEnabled = cfg.getBoolean("pack.enabled", true);
        String packUrl = cfg.getString("pack.url", "");
        String sha1 = props.getProperty("sha1", "");
        if (packEnabled && packUrl != null && !packUrl.isBlank()) {
            logHashProblem(plugin, propsPath, sha1);
        }

        return new RickrollConfig(
                Math.clamp(cfg.getDouble("chance", 0.05), 0.0, 1.0),
                Math.max(0, cfg.getLong("cooldown-seconds", 300)) * 1000L,
                Math.max(0, cfg.getInt("test-cooldown-seconds", 60)),
                Math.max(0, cfg.getInt("stop.min-seconds", 10)),
                packEnabled,
                packUrl,
                cfg.getBoolean("pack.preload", true),
                cfg.getBoolean("pack.remind-on-decline", true),
                Math.clamp(cfg.getInt("pack.decline-retries", 2), 0, 5),
                Math.clamp(cfg.getInt("pack.decline-retry-seconds", 10), 1, 60),
                Math.max(1, cfg.getInt("pack.timeout-seconds", 180)),
                cfg.getString("pack.file", "/resourcepack/rickroll.zip"),
                cfg.getString("cinema.world", "guab_cinema"),
                Math.max(0, cfg.getInt("cinema.intro-ticks", 40)),
                Math.max(1, cfg.getInt("cinema.fallback-seconds", 15)),
                cfg.getDouble("cinema.width", 20.0),
                cfg.getDouble("cinema.height", 11.25),
                duration,
                cfg.getDouble("lyrics-offset-seconds", 0.0),
                fps,
                frames,
                sha1,
                cfg.getBoolean("cinema.post-effects.enabled", true),
                cfg.getString("cinema.post-effects.blur-key", ""),
                cfg.getString("cinema.post-effects.flash-key", "minecraft:invert"),
                Math.clamp(cfg.getInt("cinema.post-effects.flash-ticks", 8), 0, 40),
                cfg.getBoolean("cinema.camera-intro.enabled", true),
                Math.clamp(cfg.getInt("cinema.camera-intro.duration-ticks", 40), 1, 120),
                cfg.getBoolean("trigger.paused", false),
                ignoreWorlds,
                parseGameModes(plugin, cfg.getStringList("trigger.ignore-gamemodes")),
                Math.max(0, cfg.getInt("trigger.join-grace-seconds", 30)),
                Math.max(0, cfg.getInt("trigger.teleport-grace-seconds", 5)),
                cfg.getBoolean("trigger.ignore-vehicles", true),
                cfg.getBoolean("trigger.ignore-gliding", true));
    }

    private static Set<GameMode> parseGameModes(GuabRickrollPlugin plugin, List<String> raw) {
        List<String> names = raw.isEmpty()
                ? List.of("SPECTATOR", "CREATIVE")
                : raw;
        List<GameMode> modes = new ArrayList<>();
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            try {
                modes.add(GameMode.valueOf(name.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException exception) {
                plugin.getLogger().warning("Ignoring unknown trigger.ignore-gamemodes entry '" + name + "'.");
            }
        }
        return Set.copyOf(modes);
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    /**
     * A configured pack URL is only usable when pack.properties supplied a
     * complete SHA-1. Paper accepts a null hash, but then the client cannot
     * verify the download and silently rejects the pack when the file changes.
     */
    private static void logHashProblem(GuabRickrollPlugin plugin, Path propsPath, String sha1) {
        if (!Files.isRegularFile(propsPath)) {
            plugin.getLogger().severe("Rickroll pack.properties is missing at " + propsPath
                    + "; refusing to send the show pack until it exists with a valid SHA-1.");
            return;
        }
        if (sha1 == null || sha1.isBlank()) {
            plugin.getLogger().severe("Rickroll pack.properties has no sha1; refusing to send the show pack.");
            return;
        }
        if (!isValidSha1(sha1)) {
            plugin.getLogger().severe("Rickroll pack.properties sha1 is not a 40-character hexadecimal SHA-1 ("
                    + sha1.trim() + "); refusing to send the show pack.");
        }
    }

    /** True when the configured rickroll pack can actually be requested. */
    public boolean packUsable() {
        return packEnabled && packUrl != null && !packUrl.isBlank() && isValidSha1(sha1);
    }

    /** A SHA-1 must be exactly 40 hex characters (20 bytes), ignoring surrounding whitespace. */
    public static boolean isValidSha1(String sha1) {
        return packHash(sha1).length == 20;
    }

    /** The chance a natural trigger actually shows, accounting for the pause switch. */
    public double effectiveChance() {
        return paused ? 0.0 : chance;
    }

    public byte[] packHash() {
        return packHash(sha1);
    }

    /**
     * Parses a hexadecimal SHA-1 into the byte array Paper expects. Only an exact
     * 40-character hex digest is accepted; anything else returns an empty array
     * instead of throwing while a player is being sent a pack.
     */
    public static byte[] packHash(String sha1) {
        if (sha1 == null) {
            return new byte[0];
        }
        String value = sha1.trim();
        if (value.length() != 40) {
            return new byte[0];
        }
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int high = Character.digit(value.charAt(i * 2), 16);
            int low = Character.digit(value.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) {
                return new byte[0];
            }
            out[i] = (byte) ((high << 4) | low);
        }
        return out;
    }
}
