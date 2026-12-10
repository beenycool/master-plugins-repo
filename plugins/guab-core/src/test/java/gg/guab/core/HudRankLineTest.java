package gg.guab.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HudRankLineTest {

    @Test
    void viewersInsideTheDisplayedTopGetNoRankLine() {
        assertEquals("", HudManager.rankLine(1, 9_999, 3));
        assertEquals("", HudManager.rankLine(3, 640, 3));
    }

    @Test
    void viewersOutsideTheTopGetTheirOwnLine() {
        assertEquals("&7#57 &fYou &8\u00B7 &61,234",
                HudManager.rankLine(57, 1_234, 3));
    }

    @Test
    void unknownRankGetsNoRankLine() {
        assertEquals("", HudManager.rankLine(0, 0, 3));
        assertEquals("", HudManager.rankLine(-1, 0, 3));
    }

    @Test
    void theBalanceUsesTheSameThousandsSeparatorsAsPoints() {
        assertEquals("&7#4 &fYou &8\u00B7 &61,234,567",
                HudManager.rankLine(4, 1_234_567, 3));
    }

    @Test
    void aTemplateWithNoTopTokenShowsEveryoneTheirRank() {
        assertEquals("&7#1 &fYou &8\u00B7 &69,999",
                HudManager.rankLine(1, 9_999, 0));
    }

    @Test
    void theDisplayedTopCountIsTheLargestTopTokenCappedAtThree() {
        assertEquals(2, HudManager.topSlots(
                List.of("&6#1 &f%top1% &8| &7#2 &f%top2%")));
        assertEquals(3, HudManager.topSlots(List.of("%top1%", "%top5%")));
        assertEquals(3, HudManager.topSlots(List.of("&7#10 &f%top10%")));
    }

    @Test
    void aTemplateWithoutTopTokensShowsNoBoard() {
        assertEquals(0, HudManager.topSlots(List.of(
                "&7Points &8\u00BB &6%points%", "&7Online &8\u00BB &f%online%")));
        assertEquals(0, HudManager.topSlots(List.of()));
        assertEquals(0, HudManager.topSlots(null));
        assertEquals(0, HudManager.topSlots(List.of("%top0%")));
    }

    @Test
    void onlyCollapsedRankLinesDisappearWhenEmpty() {
        assertTrue(HudManager.dropRankLine("%rankline%", ""));
        assertTrue(HudManager.dropRankLine("  %rankline%  ", " "));
        assertTrue(HudManager.dropRankLine("&7%rankline%", "&7"));
        assertTrue(HudManager.dropRankLine("\u00A78%rankline%", "\u00A78"));
        assertFalse(HudManager.dropRankLine("%rankline%",
                "&7#57 &fYou &8\u00B7 &61,234"));
        assertFalse(HudManager.dropRankLine("&7%rankline%",
                "&7&7#57 &fYou &8\u00B7 &61,234"));
        assertFalse(HudManager.dropRankLine("&7Rank &8\u00BB &f%rankline%", ""));
        assertFalse(HudManager.dropRankLine("&7Cash & Carry", ""));
        assertFalse(HudManager.dropRankLine("%points%", ""));
        assertFalse(HudManager.dropRankLine(null, ""));
    }

    @Test
    void legacyColoursAreStrippedButLiteralTextIsKept() {
        assertEquals("%rankline%", HudManager.stripLegacyFormatting("&7%rankline%"));
        assertEquals("Cash & Carry", HudManager.stripLegacyFormatting("&7Cash & Carry"));
        assertEquals("", HudManager.stripLegacyFormatting("&l&o"));
        assertEquals("", HudManager.stripLegacyFormatting(null));
    }
}
