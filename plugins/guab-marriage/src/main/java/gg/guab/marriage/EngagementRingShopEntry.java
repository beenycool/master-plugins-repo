package gg.guab.marriage;

import gg.guab.core.YamlFiles;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The recoverable copy of SShop's Engagement Ring entry.
 *
 * <p>The file is a fragment of {@code plugins/SShop/shop.yml}: copy
 * {@code price} and {@code item} under {@code items.<slot>:}, then run
 * {@code /shop reload}. The item is minted by
 * {@link MarriageItems#createEngagementRing()}, so the
 * {@code guabmarriage:engagement_ring} PDC key and the
 * {@code guab:wedding_ring} model stay identical to what SShop sells.</p>
 */
final class EngagementRingShopEntry {

    /** Price of the live shop entry, in Guab points. */
    static final long PRICE = 50L;

    static final String FILE_NAME = "engagement-ring-shop.yml";

    private EngagementRingShopEntry() {
    }

    static YamlConfiguration yaml(MarriageItems items) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of(
                "Engagement Ring entry for plugins/SShop/shop.yml.",
                "Copy price and item under items.<slot>:, then run /shop reload."));
        yaml.set("price", PRICE);
        yaml.set("item", items.createEngagementRing());
        return yaml;
    }

    /**
     * Writes the entry when it is missing or differs from the current item
     * definition. Returns true only when the file was written.
     */
    static boolean refresh(Path file, MarriageItems items) throws IOException {
        YamlConfiguration yaml = yaml(items);
        String rendered = yaml.saveToString();
        if (Files.isRegularFile(file)) {
            String existing = Files.readString(file, StandardCharsets.UTF_8);
            if (rendered.equals(existing)) {
                return false;
            }
        }
        YamlFiles.writeAtomic(file, yaml);
        return true;
    }

    static Path write(Path file, MarriageItems items) throws IOException {
        YamlFiles.writeAtomic(file, yaml(items));
        return file;
    }
}
