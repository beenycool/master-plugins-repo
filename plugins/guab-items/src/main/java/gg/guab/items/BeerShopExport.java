package gg.guab.items;

import gg.guab.core.YamlFiles;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Builds the SShop v2 beer entries used by {@code /guabitems beerexport}.
 *
 * <p>The export is deliberately kept separate from {@code plugins/SShop/shop.yml};
 * a merge tool or an operator copies the {@code items.<slot>} entries into the
 * live shop and runs {@code /shop reload}. SShop stores a complete Bukkit
 * {@link ItemStack}, so the PDC brand/style/type keys, item model and consumable
 * components survive the round trip exactly as {@link ItemFactory} built them.</p>
 *
 * <p>Slot and price decisions are pure Java so they can be tested without a
 * server. Only {@link #yaml(List, Function)} touches Bukkit item serialization.</p>
 */
final class BeerShopExport {

    /** The SShop product grid accepts slots 0-20; the sixteen pints use 0-15. */
    static final int SLOT_COUNT = 16;
    static final String FILE_NAME = "beer-shop.yml";

    record Entry(int slot, long price, BeerBrand brand) {
    }

    private BeerShopExport() {
    }

    /**
     * The first sixteen brands in beer order, one per product slot. Prices come
     * from the style and are clamped to SShop's minimum of one point.
     */
    static List<Entry> entries(List<BeerBrand> brands) {
        if (brands == null || brands.isEmpty()) {
            return List.of();
        }
        List<Entry> entries = new ArrayList<>();
        int limit = Math.min(SLOT_COUNT, brands.size());
        for (int slot = 0; slot < limit; slot++) {
            BeerBrand brand = brands.get(slot);
            if (brand == null || brand.style() == null) {
                continue;
            }
            entries.add(new Entry(slot, Math.max(1L, brand.style().price()), brand));
        }
        return List.copyOf(entries);
    }

    /** A complete SShop v2 file fragment with a numbered entry per pint. */
    static YamlConfiguration yaml(List<Entry> entries, Function<BeerBrand, ItemStack> itemFactory) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of(
                "SShop v2 beer export from GuabItems.",
                "Merge with tools/merge-sshop-beer.py --shop shop.yml --beers beer-shop.yml,",
                "then run /shop reload. Slots 0-15 hold up to sixteen branded pints;",
                "prices mirror the GuabItems style prices at export time."));
        yaml.set("version", 2);
        if (entries == null) {
            return yaml;
        }
        for (Entry entry : entries) {
            String path = "items." + entry.slot();
            yaml.set(path + ".price", entry.price());
            yaml.set(path + ".item", itemFactory.apply(entry.brand()));
        }
        return yaml;
    }

    static Path write(Path file, List<Entry> entries,
                      Function<BeerBrand, ItemStack> itemFactory) throws IOException {
        YamlFiles.writeAtomic(file, yaml(entries, itemFactory));
        return file;
    }
}
