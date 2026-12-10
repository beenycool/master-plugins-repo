package gg.guab.items;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeerShopExportTest {

    private static BeerBrand brand(int index, int price) {
        BeerStyle style = new BeerStyle("lager", "Lager", 4.0, 568, price,
                NamedTextColor.GOLD, List.of(), List.of(), List.of(), false);
        return new BeerBrand("brand" + index, "Brand " + index, style,
                "guab:beer_stella", 4.0, 568);
    }

    private static List<BeerBrand> brands(int count) {
        List<BeerBrand> brands = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            brands.add(brand(index, index + 1));
        }
        return brands;
    }

    @Test
    void sixteenBrandsFillSlotsZeroToFifteen() {
        List<BeerShopExport.Entry> entries = BeerShopExport.entries(brands(16));

        assertEquals(16, entries.size());
        for (int slot = 0; slot < 16; slot++) {
            assertEquals(slot, entries.get(slot).slot());
            assertEquals(slot + 1L, entries.get(slot).price());
        }
    }

    @Test
    void extraBrandsAreDroppedAndPricesStayAboveZero() {
        List<BeerBrand> brands = brands(18);
        brands.set(0, brand(0, 0));
        brands.set(1, brand(1, -10));

        List<BeerShopExport.Entry> entries = BeerShopExport.entries(brands);

        assertEquals(16, entries.size());
        assertEquals(1L, entries.get(0).price());
        assertEquals(1L, entries.get(1).price());
        assertEquals(16L, entries.get(15).price());
    }

    @Test
    void emptyInputProducesNoEntries() {
        assertTrue(BeerShopExport.entries(null).isEmpty());
        assertTrue(BeerShopExport.entries(List.of()).isEmpty());
    }

    @Test
    void theYamlUsesVersionTwoAndWritesAPricePerSlot() {
        List<BeerShopExport.Entry> entries = BeerShopExport.entries(brands(2));
        YamlConfiguration yaml = BeerShopExport.yaml(entries, ignored -> null);

        assertEquals(2, yaml.getInt("version"));
        assertEquals(1L, yaml.getLong("items.0.price"));
        assertEquals(2L, yaml.getLong("items.1.price"));
        assertTrue(yaml.saveToString().contains("items:"));
    }
}
