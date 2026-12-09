package gg.guab.marriage;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One-way config.yml migrations.
 *
 * <p>{@code saveDefaultConfig()} never merges new keys into an existing file,
 * so a server that has been live since the command era keeps the old values.
 * The important one is {@code teleport.warmup-seconds}: it shipped as {@code 0}
 * (instant travel) and the item-only ring expects a short warmup. The migration
 * only replaces a missing key or an explicit {@code 0}; an operator's custom
 * non-zero warmup is preserved. Old configs are bumped to version 2 and
 * rewritten atomically by the plugin.</p>
 *
 * <p>Keys the item-only flow never reads are deleted rather than left behind as
 * settings that look live but do nothing.</p>
 */
public final class MarriageConfigMigration {

    /** Current config schema. Bump this whenever a key changes meaning. */
    public static final int CURRENT_VERSION = 2;

    /** Version 0/1 shipped instant ring travel. */
    public static final int DEFAULT_TELEPORT_WARMUP_SECONDS = 3;

    /** Parsed by the old command/menu flow, never read by the rings. */
    private static final List<String> LEGACY_KEYS = List.of(
            "proposal.cooldown-seconds",
            "divorce.confirm-seconds",
            "gift.cooldown-seconds",
            "gift.range",
            "ring.cooldown-seconds",
            "ring.propose-cooldown-seconds",
            "pvp.default");

    /** Top-level sections that only held legacy keys and should disappear whole. */
    private static final List<String> LEGACY_SECTIONS = List.of("gift", "pvp");

    private MarriageConfigMigration() {
    }

    /**
     * Applies every migration to the section in place. The caller decides how
     * to persist it; {@link #apply(ConfigurationSection)} is deliberately pure
     * of file and Bukkit-server access so the rules can be unit-tested.
     */
    public static Result apply(ConfigurationSection cfg) {
        Objects.requireNonNull(cfg, "cfg");
        List<String> changes = new ArrayList<>();

        boolean versionPresent = cfg.isSet("config-version");
        int fromVersion = Math.max(0, cfg.getInt("config-version", 0));

        boolean warmupPresent = cfg.isSet("teleport.warmup-seconds");
        int previousWarmup = warmupPresent
                ? cfg.getInt("teleport.warmup-seconds", DEFAULT_TELEPORT_WARMUP_SECONDS)
                : DEFAULT_TELEPORT_WARMUP_SECONDS;
        // An absent key is always filled in. For a pre-v2 file, only the old
        // instant-travel 0 is replaced; a custom non-zero warmup (for example
        // 10) is the operator's decision and must survive. A version 2+ file
        // controls its own warmup, including an explicit 0.
        if (!warmupPresent || (fromVersion < CURRENT_VERSION && previousWarmup == 0)) {
            cfg.set("teleport.warmup-seconds", DEFAULT_TELEPORT_WARMUP_SECONDS);
            if (!warmupPresent) {
                changes.add("teleport.warmup-seconds: missing -> "
                        + DEFAULT_TELEPORT_WARMUP_SECONDS);
            } else {
                changes.add("teleport.warmup-seconds: 0 -> "
                        + DEFAULT_TELEPORT_WARMUP_SECONDS);
            }
        }

        for (String key : LEGACY_KEYS) {
            if (cfg.contains(key, true)) {
                cfg.set(key, null);
                changes.add("removed legacy key " + key);
            }
        }
        for (String section : LEGACY_SECTIONS) {
            pruneEmptySection(cfg, section);
        }

        int toVersion = Math.max(fromVersion, CURRENT_VERSION);
        if (!versionPresent || fromVersion != toVersion) {
            cfg.set("config-version", toVersion);
            changes.add("config-version: " + (versionPresent ? fromVersion : "missing")
                    + " -> " + toVersion);
        }

        return new Result(fromVersion, toVersion, !changes.isEmpty(), List.copyOf(changes));
    }

    private static void pruneEmptySection(ConfigurationSection cfg, String path) {
        ConfigurationSection section = cfg.getConfigurationSection(path);
        if (section != null && section.getKeys(false).isEmpty()) {
            cfg.set(path, null);
        }
    }

    /**
     * What the migration did. {@link #summary()} is the log line the plugin
     * writes, so operators can see exactly which live values changed.
     */
    public record Result(int fromVersion, int toVersion, boolean changed, List<String> changes) {

        public String summary() {
            return "Migrated config.yml to version " + toVersion + ": "
                    + String.join("; ", changes);
        }
    }
}
