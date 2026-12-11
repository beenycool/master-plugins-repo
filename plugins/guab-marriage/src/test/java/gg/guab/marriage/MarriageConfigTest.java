package gg.guab.marriage;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarriageConfigTest {

    @Test
    void emptyConfigUsesTheDocumentedDefaults() {
        MarriageConfig config = MarriageConfig.load(new YamlConfiguration());

        assertEquals(0, config.configVersion());
        assertTrue(config.enabled());
        assertEquals(0, config.weddingCost());
        assertTrue(config.weddingAnnounce());
        assertEquals(60, config.proposalTimeoutSeconds());
        assertEquals(30, config.proposalCooldownSeconds());
        assertEquals(300, config.proposalRepromptSeconds());
        assertEquals(0, config.divorceCost());
        assertEquals(60, config.teleportCooldownSeconds());
        assertEquals(3, config.teleportWarmupSeconds());
        assertEquals(60, config.homeCooldownSeconds());
        assertEquals(30, config.kissCooldownSeconds());
        assertEquals(4.0, config.kissRange(), 0.0001);
        assertTrue(config.ringEnabled());
        assertEquals(5.0, config.ringProposalRange(), 0.0001);

        assertFalse(config.scene().enabled());
        assertTrue(config.scene().freezePlayers());
        assertTrue(config.scene().protectCouple());
        assertTrue(config.scene().fireworks());
        assertTrue(config.scene().returnAfter());
        assertEquals(24, config.scene().announceRadius());
        assertEquals(15, config.scene().vowTimeoutSeconds());
        assertEquals("I do.", config.scene().defaultVow());
        assertEquals(3, config.scene().vows().size());
        assertTrue(config.scene().crowd().enabled());
        assertEquals(10, config.scene().crowd().count());
        assertEquals(4.5, config.scene().crowd().radius(), 0.0001);
        assertEquals(0.2, config.scene().crowd().babyChance(), 0.0001);
        assertFalse(config.scene().venue().usable());
    }

    @Test
    void costsAndCooldownsAreClamped() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("config-version", -3);
        yaml.set("wedding.cost", -5);
        yaml.set("divorce.cost", Integer.MAX_VALUE);
        yaml.set("proposal.timeout-seconds", 0);
        yaml.set("proposal.cooldown-seconds", -5);
        yaml.set("proposal.reprompt-seconds", Integer.MAX_VALUE);
        yaml.set("teleport.cooldown-seconds", -50);
        yaml.set("teleport.warmup-seconds", -1);

        MarriageConfig config = MarriageConfig.load(yaml);

        assertEquals(0, config.configVersion());
        assertEquals(0, config.weddingCost());
        assertEquals(MarriageConfig.MAX_COST, config.divorceCost());
        assertEquals(1, config.proposalTimeoutSeconds());
        assertEquals(0, config.proposalCooldownSeconds());
        assertEquals(MarriageConfig.MAX_COOLDOWN_SECONDS, config.proposalRepromptSeconds());
        assertEquals(0, config.teleportCooldownSeconds());
        assertEquals(0, config.teleportWarmupSeconds());
    }

    @Test
    void rangesAreClampedAndNonFiniteFallsBack() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("kiss.range", 999.0);
        yaml.set("ring.proposal-range", 999.0);
        MarriageConfig high = MarriageConfig.load(yaml);
        assertEquals(MarriageConfig.MAX_RANGE, high.kissRange(), 0.0001);
        assertEquals(MarriageConfig.MAX_RANGE, high.ringProposalRange(), 0.0001);

        yaml.set("kiss.range", Double.NaN);
        MarriageConfig fallback = MarriageConfig.load(yaml);
        assertEquals(4.0, fallback.kissRange(), 0.0001);
    }

    @Test
    void sceneValuesAreClampedAndVowsAreCleaned() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("wedding.scene.announce-radius", 999);
        yaml.set("wedding.scene.vow-timeout-seconds", -2);
        yaml.set("wedding.scene.crowd.count", 999);
        yaml.set("wedding.scene.crowd.radius", 0.0);
        yaml.set("wedding.scene.crowd.baby-chance", 5.0);
        yaml.set("wedding.scene.venue.partner-offset", 999.0);
        yaml.set("wedding.scene.vows", List.of("  one  ", "", "two"));

        MarriageConfig config = MarriageConfig.load(yaml);

        assertEquals(MarriageConfig.MAX_ANNOUNCE_RADIUS, config.scene().announceRadius());
        assertEquals(1, config.scene().vowTimeoutSeconds());
        assertEquals(MarriageConfig.MAX_CROWD, config.scene().crowd().count());
        assertEquals(2.0, config.scene().crowd().radius(), 0.0001);
        assertEquals(1.0, config.scene().crowd().babyChance(), 0.0001);
        assertEquals(6.0, config.scene().venue().partnerOffset(), 0.0001);
        assertEquals(List.of("one", "two"), config.scene().vows());
    }

    @Test
    void blankVowListFallsBackToTheDefaults() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("wedding.scene.vows", List.of("", "   "));

        MarriageConfig config = MarriageConfig.load(yaml);

        assertEquals(3, config.scene().vows().size());
        assertTrue(config.scene().vows().get(0).contains("last orders"));
    }

    @Test
    void venueIsOnlyUsableWithADestination() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("wedding.scene.venue.enabled", true);
        yaml.set("wedding.scene.venue.world", "guab_casino");
        yaml.set("wedding.scene.venue.x", 10.5);
        yaml.set("wedding.scene.venue.y", 65.0);
        yaml.set("wedding.scene.venue.z", -13.5);
        yaml.set("wedding.scene.venue.yaw", 90.0);

        MarriageConfig config = MarriageConfig.load(yaml);

        assertTrue(config.scene().venue().usable());
        assertEquals("guab_casino", config.scene().venue().world());
        assertEquals(10.5, config.scene().venue().x(), 0.0001);
        assertEquals(90.0f, config.scene().venue().yaw(), 0.0001);

        yaml.set("wedding.scene.venue.world", "   ");
        assertFalse(MarriageConfig.load(yaml).scene().venue().usable());
    }

    @Test
    void booleanSwitchesAreReadAndMillisHelpersMatchSeconds() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("enabled", false);
        yaml.set("wedding.announce", false);
        yaml.set("ring.enabled", false);
        yaml.set("wedding.scene.enabled", false);
        yaml.set("wedding.scene.freeze-players", false);
        yaml.set("wedding.scene.protect-couple", false);
        yaml.set("wedding.scene.fireworks", false);
        yaml.set("wedding.scene.return-after", false);
        yaml.set("wedding.scene.crowd.enabled", false);
        yaml.set("proposal.timeout-seconds", 12);
        yaml.set("teleport.cooldown-seconds", 3);
        yaml.set("home.cooldown-seconds", 4);
        yaml.set("kiss.cooldown-seconds", 5);

        MarriageConfig config = MarriageConfig.load(yaml);

        assertFalse(config.enabled());
        assertFalse(config.weddingAnnounce());
        assertFalse(config.ringEnabled());
        assertFalse(config.scene().enabled());
        assertFalse(config.scene().freezePlayers());
        assertFalse(config.scene().protectCouple());
        assertFalse(config.scene().fireworks());
        assertFalse(config.scene().returnAfter());
        assertFalse(config.scene().crowd().enabled());
        assertEquals(12_000L, config.proposalTimeoutMillis());
        assertEquals(3_000L, config.teleportCooldownMillis());
        assertEquals(4_000L, config.homeCooldownMillis());
        assertEquals(5_000L, config.kissCooldownMillis());
    }
}
