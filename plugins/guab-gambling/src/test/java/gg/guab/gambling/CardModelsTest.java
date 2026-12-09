package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardModelsTest {

    @Test
    void everySuitMapsToItsGeneratedModel() {
        assertEquals("card_as", CardModels.card(new Blackjack.CardView("A♠", false, false, 1)));
        assertEquals("card_10h", CardModels.card(new Blackjack.CardView("10♥", true, false, 10)));
        assertEquals("card_2d", CardModels.card(new Blackjack.CardView("2♦", true, false, 2)));
        assertEquals("card_kc", CardModels.card(new Blackjack.CardView("K♣", false, false, 10)));
    }

    @Test
    void theHoleCardAlwaysUsesTheBackModel() {
        assertEquals("card_back", CardModels.card(new Blackjack.CardView("??", false, true, 0)));
        assertNull(CardModels.card(new Blackjack.CardView("??", false, false, 0)));
    }

    @Test
    void chipStacksUseGeneratedDenominations() {
        assertEquals(List.of("chip_10"), CardModels.chipStack(10));
        assertEquals(List.of("chip_100", "chip_100", "chip_10", "chip_10"),
                CardModels.chipStack(220));
        assertEquals("chip_10000", CardModels.chip(10_000));
        assertNull(CardModels.chip(25));
    }

    @Test
    void chipStacksAreCappedAndNeverEmptyForAPositiveBet() {
        List<String> huge = CardModels.chipStack(Long.MAX_VALUE);
        assertTrue(huge.size() <= 12);
        assertEquals(List.of("chip_10"), CardModels.chipStack(5));
        assertTrue(CardModels.chipStack(0).isEmpty());
    }

    @Test
    void chipStackHonoursTheLargestChipFirst() {
        assertEquals("chip_500", CardModels.chipStack(600).get(0));
        assertEquals("chip_10000", CardModels.chipStack(20_000).get(0));
    }
}
