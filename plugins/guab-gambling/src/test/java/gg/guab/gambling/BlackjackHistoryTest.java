package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlackjackHistoryTest {

    @Test
    void aNetAboveIntMaxKeepsTheWholeLong() {
        // net = 2,147,483,648: one point above Integer.MAX_VALUE.
        String line = Blackjack.historyLine("Win", 1_000_000_000L, 3_147_483_648L);
        assertTrue(line.contains("bet &f1,000,000,000"), line);
        assertTrue(line.contains("&a+2,147,483,648"), line);
        assertFalse(line.contains("2,147,483,647"), "the net must not clamp at int max: " + line);
    }

    @Test
    void aNetBelowIntMinKeepsTheWholeLong() {
        // net = -2,999,999,999: below Integer.MIN_VALUE.
        String line = Blackjack.historyLine("Loss", 3_000_000_000L, 1L);
        assertTrue(line.contains("&c-2,999,999,999"), line);
        assertFalse(line.contains("-2,147,483,648"), "the net must not clamp at int min: " + line);
    }

    @Test
    void ordinaryNetsKeepTheirSignAndGrouping() {
        assertTrue(Blackjack.historyLine("Win", 1_000L, 2_500L).contains("&a+1,500"));
        assertTrue(Blackjack.historyLine("Loss", 1_000L, 0L).contains("&c-1,000"));
        assertTrue(Blackjack.historyLine("Push", 1_000L, 1_000L).contains("&70"));
    }
}
