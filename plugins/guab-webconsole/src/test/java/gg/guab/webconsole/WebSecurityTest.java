package gg.guab.webconsole;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebSecurityTest {

    @Test
    void tokensMustBeLongPrintableAndNotThePlaceholder() {
        assertFalse(WebSecurity.isStrongToken(null));
        assertFalse(WebSecurity.isStrongToken(""));
        assertFalse(WebSecurity.isStrongToken("short-token"));
        assertFalse(WebSecurity.isStrongToken("x".repeat(WebSecurity.MIN_TOKEN_LENGTH - 1)));
        assertFalse(WebSecurity.isStrongToken(WebSecurity.DEFAULT_TOKEN));
        assertFalse(WebSecurity.isStrongToken(
                WebSecurity.DEFAULT_TOKEN.toUpperCase(java.util.Locale.ROOT)));
        assertFalse(WebSecurity.isStrongToken("x".repeat(40) + " "),
                "a token with whitespace is refused");

        assertTrue(WebSecurity.isStrongToken("x".repeat(WebSecurity.MIN_TOKEN_LENGTH)));
        assertTrue(WebSecurity.isStrongToken("0123456789abcdef0123456789abcdef"));
    }

    @Test
    void onlyLoopbackBindsAreTreatedAsLocal() {
        assertTrue(WebSecurity.isLoopbackBind(null));
        assertTrue(WebSecurity.isLoopbackBind(""));
        assertTrue(WebSecurity.isLoopbackBind("127.0.0.1"));
        assertTrue(WebSecurity.isLoopbackBind("127.10.20.30"));
        assertTrue(WebSecurity.isLoopbackBind("localhost"));
        assertTrue(WebSecurity.isLoopbackBind("LOCALHOST"));
        assertTrue(WebSecurity.isLoopbackBind("::1"));
        assertTrue(WebSecurity.isLoopbackBind("[::1]"));

        assertFalse(WebSecurity.isLoopbackBind("0.0.0.0"));
        assertFalse(WebSecurity.isLoopbackBind("::"));
        assertFalse(WebSecurity.isLoopbackBind("192.168.1.20"));
        assertFalse(WebSecurity.isLoopbackBind("example.com"));
        assertFalse(WebSecurity.isLoopbackBind("127.evil.example"),
                "a hostname beginning with 127. is not loopback");
        assertFalse(WebSecurity.isLoopbackBind("127.0.0.1.nip.io"));
        assertFalse(WebSecurity.isLoopbackBind("127.0.0.999"));
    }

    @Test
    void normalizationCollapsesWhitespaceAndLeadingSlashes() {
        assertEquals("op player", WebSecurity.normalizeCommand("  /  op   player "));
        assertEquals("OP player", WebSecurity.normalizeCommand("/\t/OP\tplayer"));
        assertEquals("op", WebSecurity.normalizeCommand("/ /op"));
        assertEquals("say hello world", WebSecurity.normalizeCommand("say\nhello\r\nworld"));
        assertEquals("", WebSecurity.normalizeCommand("   /  "));
        assertEquals("", WebSecurity.normalizeCommand(null));
    }

    @Test
    void commandNameStripsNamespaceAndCase() {
        assertEquals("stop", WebSecurity.commandName("minecraft:stop"));
        assertEquals("stop", WebSecurity.commandName("  /Minecraft:STOP  now"));
        assertEquals("execute", WebSecurity.commandName("/execute as @a run say hi"));
        assertEquals("ban-ip", WebSecurity.commandName("bukkit:ban-ip 10.0.0.1"));
        assertEquals("", WebSecurity.commandName("   "));
    }

    @Test
    void defaultDenySetCoversTheDestructiveCommands() {
        Set<String> deny = WebSecurity.denySet(WebSecurity.DEFAULT_BLOCKED_COMMANDS);

        assertEquals(12, deny.size());
        for (String command : List.of("op", "deop", "stop", "restart", "ban", "ban-ip",
                "pardon", "kick", "whitelist", "execute", "function", "reload")) {
            assertTrue(deny.contains(command), command + " should be denied");
        }
        assertFalse(deny.contains("say"));
        assertFalse(deny.contains("points"));
    }

    @Test
    void denySetNormalizesConfiguredEntries() {
        Set<String> deny = WebSecurity.denySet(List.of(" /Op ", "minecraft:stop", "  ", "say"));

        assertEquals(Set.of("op", "stop", "say"), deny);
        assertTrue(WebSecurity.denySet(null).isEmpty());
    }

    @Test
    void parseParametersDecodesAndKeepsOrder() {
        Map<String, String> params = WebSecurity.parseParameters(
                "cmd=points%20pgqn&msg=hello+world");

        assertEquals("points pgqn", params.get("cmd"));
        assertEquals("hello world", params.get("msg"));
        assertEquals(List.of("cmd", "msg"), List.copyOf(params.keySet()));
        assertTrue(WebSecurity.parseParameters(null).isEmpty());
        assertTrue(WebSecurity.parseParameters("   ").isEmpty());
        assertTrue(WebSecurity.parseParameters("flag").isEmpty());
    }

    @Test
    void parseParametersRejectsDuplicates() {
        WebSecurity.DuplicateParameterException duplicate = assertThrows(
                WebSecurity.DuplicateParameterException.class,
                () -> WebSecurity.parseParameters("cmd=list&cmd=op"));

        assertEquals("cmd", duplicate.parameter());
        assertThrows(WebSecurity.DuplicateParameterException.class,
                () -> WebSecurity.parseParameters("token=a&token=b"));
        assertThrows(WebSecurity.DuplicateParameterException.class,
                () -> WebSecurity.parseParameters("cmd=list&x=1&x=2"));
    }

    @Test
    void parseParametersRejectsBrokenPercentEncoding() {
        assertThrows(IllegalArgumentException.class,
                () -> WebSecurity.parseParameters("cmd=%ZZ"));
    }

    @Test
    void logSafeEscapesLineBreaksAndCapsLength() {
        assertEquals("list\\nop\\r", WebSecurity.logSafe("list\nop\r"));
        assertEquals("<null>", WebSecurity.logSafe(null));

        String longValue = "a".repeat(500);
        String safe = WebSecurity.logSafe(longValue);
        assertTrue(safe.endsWith("..."));
        assertEquals(243, safe.length());
        assertFalse(safe.contains("\n"));
    }
}
