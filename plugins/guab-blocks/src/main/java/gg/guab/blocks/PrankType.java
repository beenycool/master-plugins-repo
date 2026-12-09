package gg.guab.blocks;

import java.util.Locale;

public enum PrankType {
    FAKE,
    JINX,
    SWAP;

    public static PrankType parse(String value) {
        if (value == null) {
            return null;
        }
        String id = value.trim().toLowerCase(Locale.ROOT);
        if (id.equals("potion")) {
            return JINX;
        }
        try {
            return valueOf(id.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Type id written to blocks.yml. JINX keeps the historical "potion" id so a
     * rollback to the old jar can still read the same tags; the loader accepts
     * both spellings.
     */
    public String storageId() {
        return this == JINX ? "potion" : id();
    }
}
