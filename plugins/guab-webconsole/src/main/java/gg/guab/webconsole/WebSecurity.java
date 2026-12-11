package gg.guab.webconsole;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure security helpers for the web console: token validation, bind-address
 * classification, command normalization and the deny set. Kept free of Bukkit
 * and {@code com.sun.net.httpserver} so the rules can be unit-tested without a
 * server.
 */
final class WebSecurity {

    /** Vault-style tokens shorter than this are refused at startup. */
    static final int MIN_TOKEN_LENGTH = 32;

    /** The shipped placeholder; it must never be accepted as a real token. */
    static final String DEFAULT_TOKEN = "change-me-to-a-long-random-string";

    static final String DEFAULT_BIND = "127.0.0.1";

    /**
     * Shipped deny list. It is matched against the first command token after
     * whitespace normalization and namespace stripping, so {@code /minecraft:op}
     * and {@code " /  op player"} are both refused.
     */
    static final List<String> DEFAULT_BLOCKED_COMMANDS = List.of(
            "op", "deop", "stop", "restart", "ban", "ban-ip", "pardon",
            "kick", "whitelist", "execute", "function", "reload");

    private WebSecurity() {
    }

    /** A token is strong when it is long enough, printable and not the placeholder. */
    static boolean isStrongToken(String token) {
        if (token == null || token.length() < MIN_TOKEN_LENGTH
                || DEFAULT_TOKEN.equalsIgnoreCase(token)) {
            return false;
        }
        for (int index = 0; index < token.length(); index++) {
            char character = token.charAt(index);
            if (Character.isWhitespace(character) || Character.isISOControl(character)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether a bind address only accepts local connections. Unknown values are
     * treated as remote (fail closed), so a typo cannot silently expose the
     * listener.
     */
    static boolean isLoopbackBind(String bind) {
        if (bind == null || bind.isBlank()) {
            return true;
        }
        String value = bind.trim();
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.equals("localhost")
                || lower.equals("::1")
                || lower.equals("0:0:0:0:0:0:0:1")
                || isLoopbackIpv4(lower);
    }

    /**
     * Parses a dotted IPv4 literal strictly. A hostname such as
     * {@code 127.evil.example} must not count as loopback, or the remote-bind
     * guard could be bypassed with a DNS name.
     */
    private static boolean isLoopbackIpv4(String value) {
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4 || !parts[0].equals("127")) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) {
                return false;
            }
            for (int index = 0; index < part.length(); index++) {
                if (!Character.isDigit(part.charAt(index))) {
                    return false;
                }
            }
            if (Integer.parseInt(part) > 255) {
                return false;
            }
        }
        return true;
    }

    /**
     * Trims, collapses every whitespace run to one space and drops control
     * characters, then removes leading slashes. Normalizing before the deny
     * check stops {@code "/  /op"} and tab-separated variants from slipping
     * through.
     */
    static String normalizeCommand(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length());
        boolean pendingSpace = false;
        for (int index = 0; index < raw.length(); index++) {
            char character = raw.charAt(index);
            if (Character.isWhitespace(character) || Character.isSpaceChar(character)) {
                if (out.length() > 0) {
                    pendingSpace = true;
                }
                continue;
            }
            if (Character.isISOControl(character)) {
                continue;
            }
            if (pendingSpace) {
                out.append(' ');
                pendingSpace = false;
            }
            out.append(character);
        }
        String command = out.toString().strip();
        while (command.startsWith("/")) {
            command = command.substring(1).strip();
        }
        return command;
    }

    /**
     * The lower-case command name used for the deny check: the first token with
     * any {@code namespace:} prefix removed. {@code "minecraft:stop"} becomes
     * {@code "stop"}.
     */
    static String commandName(String command) {
        String normalized = normalizeCommand(command);
        if (normalized.isEmpty()) {
            return "";
        }
        int space = normalized.indexOf(' ');
        String token = space < 0 ? normalized : normalized.substring(0, space);
        int colon = token.indexOf(':');
        if (colon >= 0) {
            token = token.substring(colon + 1);
        }
        return token.toLowerCase(Locale.ROOT);
    }

    /** Builds the deny set from configured command names (slashes/namespaces tolerated). */
    static Set<String> denySet(List<String> configured) {
        Set<String> deny = new LinkedHashSet<>();
        if (configured == null) {
            return Set.of();
        }
        for (String entry : configured) {
            String name = commandName(entry);
            if (!name.isEmpty()) {
                deny.add(name);
            }
        }
        return Set.copyOf(deny);
    }

    /**
     * Parses an {@code application/x-www-form-urlencoded} string (a query or a
     * form body). Duplicate keys are rejected instead of letting the last one
     * win, which keeps {@code cmd} unambiguous.
     */
    static Map<String, String> parseParameters(String raw) {
        Map<String, String> values = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return values;
        }
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int split = pair.indexOf('=');
            if (split < 0) {
                continue;
            }
            String key = decode(pair.substring(0, split));
            String value = decode(pair.substring(split + 1));
            if (values.putIfAbsent(key, value) != null) {
                throw new DuplicateParameterException(key);
            }
        }
        return values;
    }

    /**
     * Makes a value safe for one log line: CR, LF, tabs and other control
     * characters are escaped or replaced, and the value is capped.
     */
    static String logSafe(String value) {
        if (value == null) {
            return "<null>";
        }
        int limit = Math.min(value.length(), 240);
        StringBuilder out = new StringBuilder(limit + 8);
        for (int index = 0; index < limit; index++) {
            char character = value.charAt(index);
            switch (character) {
                case '\r' -> out.append("\\r");
                case '\n' -> out.append("\\n");
                case '\t' -> out.append("\\t");
                default -> {
                    if (Character.isISOControl(character)) {
                        out.append('?');
                    } else {
                        out.append(character);
                    }
                }
            }
        }
        if (value.length() > limit) {
            out.append("...");
        }
        return out.toString();
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    /** Raised when a query or form repeats a parameter name. */
    static final class DuplicateParameterException extends IllegalArgumentException {

        private final String parameter;

        private DuplicateParameterException(String parameter) {
            super("duplicate parameter: " + parameter);
            this.parameter = parameter;
        }

        String parameter() {
            return parameter;
        }
    }
}
