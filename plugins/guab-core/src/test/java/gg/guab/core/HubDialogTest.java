package gg.guab.core;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HubDialogTest {

    private static HubTile tile(int index) {
        return HubTile.builder("tile" + index)
                .order(index)
                .core(player -> {
                })
                .build();
    }

    @Test
    void theHubCapIsEightAndKeepsTheFirstEightTiles() {
        assertEquals(8, HubService.MAX_TILES);

        List<HubTile> all = IntStream.range(0, 10)
                .mapToObj(HubDialogTest::tile)
                .toList();
        List<HubTile> page = GuabHubDialog.pageTiles(all);

        assertEquals(8, page.size());
        assertEquals(all.subList(0, 8), page);
    }

    @Test
    void smallerListsAreReturnedInFullAndNullIsEmpty() {
        List<HubTile> three = List.of(tile(0), tile(1), tile(2));

        assertEquals(three, GuabHubDialog.pageTiles(three));
        assertTrue(GuabHubDialog.pageTiles(null).isEmpty());
        assertTrue(GuabHubDialog.pageTiles(List.of()).isEmpty());
    }
}
