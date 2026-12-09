package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CasinoHudContextTest {

    private static Blackjack.View view(boolean revealing, boolean holeCardHidden) {
        List<Blackjack.CardView> dealer = holeCardHidden
                ? List.of(new Blackjack.CardView("10♠", false, false, 10),
                        new Blackjack.CardView("??", false, true, 0))
                : List.of(new Blackjack.CardView("10♠", false, false, 10),
                        new Blackjack.CardView("7♥", true, false, 7));
        return new Blackjack.View(
                dealer,
                List.of(new Blackjack.CardView("9♣", false, false, 9),
                        new Blackjack.CardView("6♦", true, false, 6)),
                holeCardHidden ? 10 : 17,
                15,
                50L,
                true,
                System.currentTimeMillis() + 60_000L,
                revealing);
    }

    private static String plain(List<String> lines) {
        return String.join("\n", lines)
                .replaceAll("&.", "")
                .toLowerCase(Locale.ROOT);
    }

    @Test
    void aLiveHandShowsOnlyTheHandStatus() {
        List<String> lines = CasinoHudContext.linesFor(view(false, true));

        assertEquals(3, lines.size());
        String plain = plain(lines);
        assertTrue(plain.contains("hand: 15"));
        assertTrue(plain.contains("bet"));
        assertTrue(plain.contains("dealer: 10"));
        assertFalse(plain.contains("balance"), "the sidebar must not show a balance during a hand");
        assertFalse(plain.contains("/bj"), "the sidebar must not show command instructions");
    }

    @Test
    void aRevealingHandShowsTheRevealNote() {
        List<String> lines = CasinoHudContext.linesFor(view(true, false));

        assertTrue(plain(lines).contains("revealing"));
        assertFalse(plain(lines).contains("balance"));
    }

    @Test
    void aSettledHandLeavesNothingStaleBehind() {
        assertTrue(CasinoHudContext.linesFor(null).isEmpty());
    }
}
