package gg.guab.items;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BarMenuTest {

    @Test
    void stylesLandOnTheExpectedTap() {
        assertEquals(BarMenu.Group.LAGERS, BarMenu.groupOf("lager"));
        assertEquals(BarMenu.Group.STOUTS_ALES_CIDER, BarMenu.groupOf("stout"));
        assertEquals(BarMenu.Group.STOUTS_ALES_CIDER, BarMenu.groupOf("ale"));
        assertEquals(BarMenu.Group.STOUTS_ALES_CIDER, BarMenu.groupOf("cider"));
        assertEquals(BarMenu.Group.SPECIALS, BarMenu.groupOf("alcohol_free"));
        assertEquals(BarMenu.Group.SPECIALS, BarMenu.groupOf("baileys_lime"));
    }

    @Test
    void styleIdsAreCaseAndSpaceInsensitive() {
        assertEquals(BarMenu.Group.STOUTS_ALES_CIDER, BarMenu.groupOf("  ALE "));
        assertEquals(BarMenu.Group.SPECIALS, BarMenu.groupOf("Alcohol-Free"));
    }

    @Test
    void unknownStylesStillGetATap() {
        assertEquals(BarMenu.Group.LAGERS, BarMenu.groupOf("weissbier"));
        assertEquals(BarMenu.Group.LAGERS, BarMenu.groupOf(null));
    }

    @Test
    void everyStyleBelongsToExactlyOneGroup() {
        Set<String> seen = new HashSet<>();
        for (BarMenu.Group group : BarMenu.Group.values()) {
            for (String style : BarMenu.styles(group)) {
                assertTrue(seen.add(style), "duplicate style " + style);
                assertEquals(group, BarMenu.groupOf(style));
            }
        }
        assertTrue(seen.contains("lager"));
        assertTrue(seen.contains("baileys_lime"));
        assertFalse(BarMenu.styles(BarMenu.Group.ROUNDS).contains("lager"));
    }

    @Test
    void sameAgainLabelNamesThePint() {
        assertEquals("Same again · 2x Guinness", BarMenu.againLabel("Guinness", 2));
        assertEquals("Same again · 1x house pint", BarMenu.againLabel(" ", 1));
    }
}
