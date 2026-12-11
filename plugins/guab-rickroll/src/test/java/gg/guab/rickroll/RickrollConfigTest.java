package gg.guab.rickroll;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RickrollConfigTest {

    private static final String VALID_SHA1 = "9958af43e39a0fcc6c00aef86ff6d737f4b48090";

    @Test
    void packHashParsesAFortyCharacterSha1() {
        assertArrayEquals(new byte[] {
                        0x00, 0x01, (byte) 0xab, (byte) 0xcd, (byte) 0xef,
                        0x00, 0x01, (byte) 0xab, (byte) 0xcd, (byte) 0xef,
                        0x00, 0x01, (byte) 0xab, (byte) 0xcd, (byte) 0xef,
                        0x00, 0x01, (byte) 0xab, (byte) 0xcd, (byte) 0xef},
                RickrollConfig.packHash("0001ABCDEF0001ABCDEF0001ABCDEF0001ABCDEF"));
    }

    @Test
    void blankOrInvalidHashFallsBackToEmpty() {
        assertEquals(0, RickrollConfig.packHash(null).length);
        assertEquals(0, RickrollConfig.packHash("").length);
        assertEquals(0, RickrollConfig.packHash("0").length);
        assertEquals(0, RickrollConfig.packHash("abc").length);
        assertEquals(0, RickrollConfig.packHash("0001ABCDEF").length);
        assertEquals(0, RickrollConfig.packHash("zz0001ABCDEF0001ABCDEF0001ABCDEF0001ABCD").length);
        assertEquals(0, RickrollConfig.packHash(VALID_SHA1 + "0").length);
        assertEquals(0, RickrollConfig.packHash(VALID_SHA1.substring(1)).length);
        assertEquals(0, RickrollConfig.packHash("../etc".repeat(7)).length);
    }

    @Test
    void packHashAcceptsWhitespace() {
        assertArrayEquals(RickrollConfig.packHash(VALID_SHA1),
                RickrollConfig.packHash("  " + VALID_SHA1.toUpperCase() + " \n"));
    }

    @Test
    void validityRequiresExactlyTwentyBytes() {
        assertTrue(RickrollConfig.isValidSha1(VALID_SHA1));
        assertTrue(RickrollConfig.isValidSha1(" " + VALID_SHA1 + " "));
        assertFalse(RickrollConfig.isValidSha1(null));
        assertFalse(RickrollConfig.isValidSha1(""));
        assertFalse(RickrollConfig.isValidSha1(VALID_SHA1.substring(0, 39)));
        assertFalse(RickrollConfig.isValidSha1(VALID_SHA1 + "0"));
    }
}
