package gg.guab.marriage;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarriageConfigMigrationTest {

    @Test
    void versionZeroConfigGetsThreeSecondWarmupAndVersionTwo() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("teleport.warmup-seconds", 0);

        MarriageConfigMigration.Result result = MarriageConfigMigration.apply(yaml);

        assertTrue(result.changed());
        assertEquals(2, yaml.getInt("config-version"));
        assertEquals(3, yaml.getInt("teleport.warmup-seconds"));
        assertEquals(2, result.toVersion());
        assertTrue(result.summary().contains("config-version: missing -> 2"));
        assertTrue(result.summary().contains("teleport.warmup-seconds: 0 -> 3"));

        MarriageConfig loaded = MarriageConfig.load(yaml);
        assertEquals(2, loaded.configVersion());
        assertEquals(3, loaded.teleportWarmupSeconds());
    }

    @Test
    void versionOneConfigAlwaysMigratesToTheSafeWarmup() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("config-version", 1);
        yaml.set("teleport.warmup-seconds", 0);

        MarriageConfigMigration.Result result = MarriageConfigMigration.apply(yaml);

        assertTrue(result.changed());
        assertEquals(2, yaml.getInt("config-version"));
        assertEquals(3, yaml.getInt("teleport.warmup-seconds"));
        assertTrue(result.summary().contains("config-version: 1 -> 2"));
    }

    @Test
    void oldConfigKeepsACustomNonZeroWarmup() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("config-version", 1);
        yaml.set("teleport.warmup-seconds", 10);

        MarriageConfigMigration.Result result = MarriageConfigMigration.apply(yaml);

        assertTrue(result.changed());
        assertEquals(2, yaml.getInt("config-version"));
        assertEquals(10, yaml.getInt("teleport.warmup-seconds"));
        assertFalse(result.summary().contains("teleport.warmup-seconds"));
        assertEquals(10, MarriageConfig.load(yaml).teleportWarmupSeconds());
    }

    @Test
    void missingWarmupOnACurrentConfigIsFilledIn() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("config-version", 2);

        MarriageConfigMigration.Result result = MarriageConfigMigration.apply(yaml);

        assertTrue(result.changed());
        assertEquals(3, yaml.getInt("teleport.warmup-seconds"));
        assertEquals(2, yaml.getInt("config-version"));
        assertTrue(result.summary().contains("teleport.warmup-seconds: missing -> 3"));
    }

    @Test
    void currentConfigKeepsAnExplicitZeroWarmup() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("config-version", 2);
        yaml.set("teleport.warmup-seconds", 0);

        MarriageConfigMigration.Result result = MarriageConfigMigration.apply(yaml);

        assertFalse(result.changed());
        assertEquals(0, yaml.getInt("teleport.warmup-seconds"));
    }

    @Test
    void deadCommandEraKeysAreRemovedAndCostsAreUntouched() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("config-version", 1);
        yaml.set("teleport.warmup-seconds", 0);
        yaml.set("wedding.cost", 500);
        yaml.set("divorce.cost", 120);
        yaml.set("proposal.cooldown-seconds", 30);
        yaml.set("divorce.confirm-seconds", 30);
        yaml.set("gift.cooldown-seconds", 10);
        yaml.set("gift.range", 5.0);
        yaml.set("ring.cooldown-seconds", 300);
        yaml.set("ring.propose-cooldown-seconds", 5);
        yaml.set("pvp.default", false);

        MarriageConfigMigration.Result result = MarriageConfigMigration.apply(yaml);

        assertEquals(500, yaml.getInt("wedding.cost"));
        assertEquals(120, yaml.getInt("divorce.cost"));

        MarriageConfig loaded = MarriageConfig.load(yaml);
        assertEquals(500, loaded.weddingCost());
        assertEquals(120, loaded.divorceCost());
        assertEquals(3, loaded.teleportWarmupSeconds());
        // proposal.cooldown-seconds is live again, so the old value survives.
        assertEquals(30, loaded.proposalCooldownSeconds());
        assertEquals(30, yaml.getInt("proposal.cooldown-seconds"));
        for (String key : new String[]{
                "divorce.confirm-seconds",
                "gift.cooldown-seconds",
                "gift.range",
                "ring.cooldown-seconds",
                "ring.propose-cooldown-seconds",
                "pvp.default"}) {
            assertFalse(yaml.contains(key, true), key + " should be removed");
        }
        assertNull(yaml.getConfigurationSection("gift"));
        assertNull(yaml.getConfigurationSection("pvp"));
        assertEquals(6, result.changes().stream()
                .filter(change -> change.startsWith("removed legacy key"))
                .count());
        assertTrue(result.summary().contains("removed legacy key pvp.default"));
    }

    @Test
    void runningTheMigrationTwiceIsANoOp() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("teleport.warmup-seconds", 0);
        yaml.set("gift.range", 5.0);

        assertTrue(MarriageConfigMigration.apply(yaml).changed());
        MarriageConfigMigration.Result second = MarriageConfigMigration.apply(yaml);

        assertFalse(second.changed());
        assertTrue(second.changes().isEmpty());
        assertFalse(yaml.contains("gift.range", true));
        assertEquals(3, yaml.getInt("teleport.warmup-seconds"));
    }

    @Test
    void newerSchemaIsNotDowngraded() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("config-version", 7);
        yaml.set("teleport.warmup-seconds", 4);

        MarriageConfigMigration.Result result = MarriageConfigMigration.apply(yaml);

        assertFalse(result.changed());
        assertEquals(7, yaml.getInt("config-version"));
        assertEquals(4, yaml.getInt("teleport.warmup-seconds"));
    }
}
