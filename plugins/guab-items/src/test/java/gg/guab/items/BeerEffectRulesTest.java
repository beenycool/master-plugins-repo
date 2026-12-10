package gg.guab.items;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeerEffectRulesTest {

    private static final Map<String, Integer> BASES = BeerEffectRules.DEFAULT_STYLE_SECONDS;

    @Test
    void everyStyleHasAnImmediateSignature() {
        assertStyle("lager", 4.2, BeerEffectRules.Kind.SPEED, 15);
        assertStyle("stout", 4.1, BeerEffectRules.Kind.RESISTANCE, 15);
        assertStyle("ale", 4.5, BeerEffectRules.Kind.STRENGTH, 12);
        assertStyle("cider", 4.5, BeerEffectRules.Kind.JUMP_BOOST, 15);
        assertStyle("alcohol_free", 0.0, BeerEffectRules.Kind.REGENERATION, 6);
    }

    @Test
    void aPintThatIsNotOnTheStyleTableHasNoSignature() {
        assertNull(BeerEffectRules.styleEffect("baileys_lime", 17.0, true, BASES));
        assertNull(BeerEffectRules.styleEffect("unknown", 4.0, true, BASES));
        assertNull(BeerEffectRules.styleEffect(null, 4.0, true, BASES));
    }

    @Test
    void abvScalingIsModestAndClamped() {
        assertEquals(15, BeerEffectRules.scaledSeconds(15, 4.0, true));
        assertEquals(12, BeerEffectRules.scaledSeconds(15, 0.1, true));
        assertEquals(21, BeerEffectRules.scaledSeconds(15, 20.0, true));
        assertEquals(6, BeerEffectRules.scaledSeconds(6, 0.0, true));
        assertEquals(15, BeerEffectRules.scaledSeconds(15, 20.0, false));
        assertEquals(1, BeerEffectRules.scaledSeconds(0, 4.0, true));
    }

    @Test
    void tipsyAndSoberHaveNoNegativeTierEffect() {
        assertTrue(BeerEffectRules.tierEffects(0).isEmpty());
        assertTrue(BeerEffectRules.tierEffects(1).isEmpty());
    }

    @Test
    void theTierLadderOnlyRefreshesSlownessAndKeepsNauseaShort() {
        List<BeerEffectRules.Effect> merry = BeerEffectRules.tierEffects(2);
        assertEquals(1, merry.size());
        assertEffect(merry.get(0), BeerEffectRules.Kind.SLOWNESS, 6, 0, true);

        List<BeerEffectRules.Effect> drunk = BeerEffectRules.tierEffects(3);
        assertEffect(find(drunk, BeerEffectRules.Kind.SLOWNESS),
                BeerEffectRules.Kind.SLOWNESS, 6, 0, true);
        assertEffect(find(drunk, BeerEffectRules.Kind.NAUSEA),
                BeerEffectRules.Kind.NAUSEA, 8, 0, false);
        assertNull(find(drunk, BeerEffectRules.Kind.DARKNESS));

        List<BeerEffectRules.Effect> wrecked = BeerEffectRules.tierEffects(4);
        assertEquals(1, wrecked.size());
        assertEffect(wrecked.get(0), BeerEffectRules.Kind.SLOWNESS, 6, 0, true);
    }

    @Test
    void absolutelyWetherspoonsAddsSlownessTwoAndSubtleDarkness() {
        List<BeerEffectRules.Effect> effects = BeerEffectRules.tierEffects(5);
        assertEffect(find(effects, BeerEffectRules.Kind.SLOWNESS),
                BeerEffectRules.Kind.SLOWNESS, 6, 1, true);
        assertEffect(find(effects, BeerEffectRules.Kind.NAUSEA),
                BeerEffectRules.Kind.NAUSEA, 6, 0, false);
        assertEffect(find(effects, BeerEffectRules.Kind.DARKNESS),
                BeerEffectRules.Kind.DARKNESS, 4, 0, false);
    }

    @Test
    void plannedAmplifiersNeverGoAboveOne() {
        assertEquals(1, new BeerEffectRules.Effect(BeerEffectRules.Kind.SPEED, 5, 7).amplifier());
        assertEquals(0, new BeerEffectRules.Effect(BeerEffectRules.Kind.SPEED, 5, -2).amplifier());
    }

    @Test
    void theTierDecisionUsesTheExistingLadder() {
        assertEquals(0, BeerEffectRules.tierLevel(0.0));
        assertEquals(0, BeerEffectRules.tierLevel(2.99));
        assertEquals(1, BeerEffectRules.tierLevel(3.0));
        assertEquals(2, BeerEffectRules.tierLevel(5.0));
        assertEquals(3, BeerEffectRules.tierLevel(7.0));
        assertEquals(4, BeerEffectRules.tierLevel(9.5));
        assertEquals(5, BeerEffectRules.tierLevel(13.0));
        assertEquals(5, BeerEffectRules.tierLevel(99.0));
    }

    @Test
    void theHangoverIsShortAndOnlyHasLevelOneEffects() {
        List<BeerEffectRules.Effect> hangover = BeerEffectRules.hangoverEffects();
        assertEffect(find(hangover, BeerEffectRules.Kind.NAUSEA),
                BeerEffectRules.Kind.NAUSEA, 10, 0, false);
        assertEffect(find(hangover, BeerEffectRules.Kind.WEAKNESS),
                BeerEffectRules.Kind.WEAKNESS, 10, 0, false);
        assertEffect(find(hangover, BeerEffectRules.Kind.SLOWNESS),
                BeerEffectRules.Kind.SLOWNESS, 5, 0, false);
    }

    private static void assertStyle(String styleId, double abv,
                                    BeerEffectRules.Kind kind, int seconds) {
        BeerEffectRules.Effect effect = BeerEffectRules.styleEffect(
                styleId, abv, true, BASES);
        assertNotNull(effect);
        assertEffect(effect, kind, seconds, 0, false);
    }

    private static void assertEffect(BeerEffectRules.Effect effect,
                                     BeerEffectRules.Kind kind, int seconds,
                                     int amplifier, boolean refresh) {
        assertNotNull(effect);
        assertEquals(kind, effect.kind());
        assertEquals(seconds, effect.seconds());
        assertEquals(amplifier, effect.amplifier());
        assertEquals(refresh, effect.refresh());
    }

    private static BeerEffectRules.Effect find(List<BeerEffectRules.Effect> effects,
                                               BeerEffectRules.Kind kind) {
        return effects.stream().filter(effect -> effect.kind() == kind)
                .findFirst().orElse(null);
    }
}
