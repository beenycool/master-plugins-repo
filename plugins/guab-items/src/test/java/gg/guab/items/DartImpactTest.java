package gg.guab.items;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DartImpactTest {

    private static DartsGeometry.Hit hit(int number, int multiplier, int score, String label) {
        return new DartsGeometry.Hit(number, multiplier, score, label, false, 0, 0);
    }

    @Test
    void ringLabelsStayCompact() {
        assertEquals("T20", DartImpact.label(hit(20, 3, 60, "T20"), DartsGame.Kind.THROW));
        assertEquals("D20", DartImpact.label(hit(20, 2, 40, "D20"), DartsGame.Kind.THROW));
    }

    @Test
    void bullseyeAndOuterBullAreSpelledOut() {
        assertEquals("BULL 50", DartImpact.label(hit(25, 2, 50, "Bullseye 50"), DartsGame.Kind.THROW));
        assertEquals("BULL 25", DartImpact.label(hit(25, 1, 25, "Outer bull 25"), DartsGame.Kind.THROW));
    }

    @Test
    void bustWinsOverTheHitLabel() {
        assertEquals("BUST", DartImpact.label(hit(20, 3, 60, "T20"), DartsGame.Kind.BUST));
    }

    @Test
    void missesAndCheckoutsReadClearly() {
        assertEquals("MISS", DartImpact.label(DartsGeometry.Hit.miss(), DartsGame.Kind.THROW));
        assertEquals("MISS", DartImpact.label(null, DartsGame.Kind.TURN_END));
        assertEquals("CHECKOUT", DartImpact.label(hit(20, 2, 40, "D20"), DartsGame.Kind.CHECKOUT));
    }
}
