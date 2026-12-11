package gg.guab.marriage;

import org.bukkit.configuration.ConfigurationSection;

import java.util.List;

/**
 * Immutable, validated view of config.yml. Every numeric value is clamped so a
 * typo cannot create a negative cooldown, an absurd cost or an unlimited reach.
 */
public record MarriageConfig(
        int configVersion,
        boolean enabled,
        int weddingCost,
        boolean weddingAnnounce,
        int proposalTimeoutSeconds,
        int proposalCooldownSeconds,
        int proposalRepromptSeconds,
        int divorceCost,
        int teleportCooldownSeconds,
        int teleportWarmupSeconds,
        int homeCooldownSeconds,
        int kissCooldownSeconds,
        double kissRange,
        boolean ringEnabled,
        double ringProposalRange,
        SceneSettings scene) {

    public static final int MAX_COST = 1_000_000_000;
    public static final int MAX_COOLDOWN_SECONDS = 86_400;
    public static final int MAX_PROPOSAL_SECONDS = 3_600;
    public static final int MAX_CROWD = 40;
    public static final int MAX_ANNOUNCE_RADIUS = 128;
    public static final int MAX_VOW_SECONDS = 120;
    public static final double MIN_RANGE = 0.5;
    public static final double MAX_RANGE = 32.0;

    private static final List<String> DEFAULT_VOWS = List.of(
            "I do. For better, for worse, and for last orders.",
            "I do. Even when you steal the duvet.",
            "I do. But I'm keeping the dog.");

    /**
     * Everything that controls the ceremony itself. Kept separate from the
     * marriage rules so the service code stays readable.
     */
    public record SceneSettings(
            boolean enabled,
            boolean freezePlayers,
            boolean protectCouple,
            boolean fireworks,
            boolean returnAfter,
            int announceRadius,
            int vowTimeoutSeconds,
            String defaultVow,
            List<String> vows,
            CrowdSettings crowd,
            Venue venue) {

        public SceneSettings {
            defaultVow = clean(defaultVow);
            if (defaultVow.isBlank()) {
                defaultVow = "I do.";
            }
            vows = normalizeVows(vows);
        }

        private static List<String> normalizeVows(List<String> configured) {
            if (configured == null || configured.isEmpty()) {
                return DEFAULT_VOWS;
            }
            List<String> cleaned = configured.stream()
                    .map(SceneSettings::clean)
                    .filter(vow -> !vow.isBlank())
                    .limit(3)
                    .toList();
            return cleaned.isEmpty() ? DEFAULT_VOWS : List.copyOf(cleaned);
        }

        private static String clean(String value) {
            return value == null ? "" : value.trim();
        }
    }

    /** Temporary villagers in the crowd. */
    public record CrowdSettings(boolean enabled, int count, double radius, double babyChance) {
        public CrowdSettings {
            count = Math.clamp(count, 0, MAX_CROWD);
            if (!Double.isFinite(radius)) {
                radius = 4.5;
            }
            radius = Math.clamp(radius, 2.0, 12.0);
            if (!Double.isFinite(babyChance)) {
                babyChance = 0.2;
            }
            babyChance = Math.clamp(babyChance, 0.0, 1.0);
        }
    }

    /**
     * Optional fixed ceremony spot. x/y/z is the centre point between the
     * couple; they stand {@code partnerOffset} blocks apart, facing yaw toward
     * the officiant and the crowd.
     */
    public record Venue(
            boolean enabled,
            String world,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            double partnerOffset) {

        public Venue {
            world = world == null ? "" : world.trim();
            if (!Double.isFinite(x)) {
                x = 0.0;
            }
            if (!Double.isFinite(y)) {
                y = 0.0;
            }
            if (!Double.isFinite(z)) {
                z = 0.0;
            }
            if (!Float.isFinite(yaw)) {
                yaw = 0.0f;
            }
            if (!Float.isFinite(pitch)) {
                pitch = 0.0f;
            }
            if (!Double.isFinite(partnerOffset)) {
                partnerOffset = 2.0;
            }
            partnerOffset = Math.clamp(partnerOffset, 0.8, 6.0);
        }

        public boolean usable() {
            return enabled && !world.isBlank();
        }
    }

    public static MarriageConfig load(ConfigurationSection cfg) {
        return new MarriageConfig(
                Math.max(0, cfg.getInt("config-version", 0)),
                cfg.getBoolean("enabled", true),
                cost(cfg, "wedding.cost", 0),
                cfg.getBoolean("wedding.announce", true),
                Math.clamp(cfg.getInt("proposal.timeout-seconds", 60), 1, MAX_PROPOSAL_SECONDS),
                cooldown(cfg, "proposal.cooldown-seconds", 30),
                cooldown(cfg, "proposal.reprompt-seconds", 300),
                cost(cfg, "divorce.cost", 0),
                cooldown(cfg, "teleport.cooldown-seconds", 60),
                cooldown(cfg, "teleport.warmup-seconds",
                        MarriageConfigMigration.DEFAULT_TELEPORT_WARMUP_SECONDS),
                cooldown(cfg, "home.cooldown-seconds", 60),
                cooldown(cfg, "kiss.cooldown-seconds", 30),
                range(cfg, "kiss.range", 4.0),
                cfg.getBoolean("ring.enabled", true),
                range(cfg, "ring.proposal-range", 5.0),
                new SceneSettings(
                        cfg.getBoolean("wedding.scene.enabled", false),
                        cfg.getBoolean("wedding.scene.freeze-players", true),
                        cfg.getBoolean("wedding.scene.protect-couple", true),
                        cfg.getBoolean("wedding.scene.fireworks", true),
                        cfg.getBoolean("wedding.scene.return-after", true),
                        Math.clamp(cfg.getInt("wedding.scene.announce-radius", 24),
                                1, MAX_ANNOUNCE_RADIUS),
                        Math.clamp(cfg.getInt("wedding.scene.vow-timeout-seconds", 15),
                                1, MAX_VOW_SECONDS),
                        cfg.getString("wedding.scene.default-vow", "I do."),
                        cfg.getStringList("wedding.scene.vows"),
                        new CrowdSettings(
                                cfg.getBoolean("wedding.scene.crowd.enabled", true),
                                cfg.getInt("wedding.scene.crowd.count", 10),
                                cfg.getDouble("wedding.scene.crowd.radius", 4.5),
                                cfg.getDouble("wedding.scene.crowd.baby-chance", 0.2)),
                        new Venue(
                                cfg.getBoolean("wedding.scene.venue.enabled", false),
                                cfg.getString("wedding.scene.venue.world", ""),
                                cfg.getDouble("wedding.scene.venue.x", 0.0),
                                cfg.getDouble("wedding.scene.venue.y", 0.0),
                                cfg.getDouble("wedding.scene.venue.z", 0.0),
                                (float) cfg.getDouble("wedding.scene.venue.yaw", 0.0),
                                (float) cfg.getDouble("wedding.scene.venue.pitch", 0.0),
                                cfg.getDouble("wedding.scene.venue.partner-offset", 2.0))));
    }

    public long weddingCostLong() {
        return weddingCost;
    }

    public long divorceCostLong() {
        return divorceCost;
    }

    public long proposalTimeoutMillis() {
        return proposalTimeoutSeconds * 1000L;
    }

    public long proposalCooldownMillis() {
        return proposalCooldownSeconds * 1000L;
    }

    public long proposalRepromptMillis() {
        return proposalRepromptSeconds * 1000L;
    }

    public long teleportCooldownMillis() {
        return teleportCooldownSeconds * 1000L;
    }

    public long homeCooldownMillis() {
        return homeCooldownSeconds * 1000L;
    }

    public long kissCooldownMillis() {
        return kissCooldownSeconds * 1000L;
    }

    private static int cost(ConfigurationSection cfg, String path, int fallback) {
        return Math.clamp(cfg.getInt(path, fallback), 0, MAX_COST);
    }

    private static int cooldown(ConfigurationSection cfg, String path, int fallback) {
        return Math.clamp(cfg.getInt(path, fallback), 0, MAX_COOLDOWN_SECONDS);
    }

    private static double range(ConfigurationSection cfg, String path, double fallback) {
        double value = cfg.getDouble(path, fallback);
        if (!Double.isFinite(value)) {
            value = fallback;
        }
        return Math.clamp(value, MIN_RANGE, MAX_RANGE);
    }
}
