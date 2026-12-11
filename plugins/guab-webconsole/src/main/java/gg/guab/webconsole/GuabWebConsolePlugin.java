package gg.guab.webconsole;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A tiny token-protected HTTP endpoint that executes Minecraft commands with
 * {@code curl}. Bind it to loopback and use an SSH tunnel.
 *
 * <p>{@code GET /command?cmd=list} or {@code POST /command} with
 * {@code Authorization: Bearer ...}. Tokens in query strings are refused so
 * they cannot leak through access logs or shell history.</p>
 */
public final class GuabWebConsolePlugin extends JavaPlugin {

    private static final int DEFAULT_MAX_BODY_BYTES = 16 * 1024;
    private static final int MAX_TRACKED_IPS = 512;
    private static final int MAX_CONNECTIONS = 64;
    private static final long RATE_WINDOW_MILLIS = 60_000L;

    private HttpServer server;
    private ExecutorService executor;
    private String token;
    private String bind;
    private int port;
    private int timeoutSeconds;
    private int maxCommandLength;
    private int maxBodyBytes;
    private int rateLimitPerMinute;
    private int globalRateLimitPerMinute;
    private List<String> allowedIps;
    private Set<String> blockedCommands;
    private RequestRateLimiter rateLimiter;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        if (!getConfig().getBoolean("web.enabled", true)) {
            getLogger().info("Web console disabled in config.");
            return;
        }
        this.token = getConfig().getString("web.token", "");
        if (!WebSecurity.isStrongToken(token)) {
            getLogger().severe("Web console not started: web.token must be at least "
                    + WebSecurity.MIN_TOKEN_LENGTH
                    + " printable characters and not the placeholder.");
            return;
        }
        this.bind = getConfig().getString("web.bind", WebSecurity.DEFAULT_BIND);
        if (bind == null || bind.isBlank()) {
            bind = WebSecurity.DEFAULT_BIND;
        }
        this.port = getConfig().getInt("web.port", 39100);
        this.timeoutSeconds = clamp(
                getConfig().getInt("web.request-timeout-seconds", 10), 1, 120);
        this.maxCommandLength = clamp(
                getConfig().getInt("web.max-command-length", 1000), 32, 10_000);
        this.maxBodyBytes = clamp(
                getConfig().getInt("web.max-body-bytes", DEFAULT_MAX_BODY_BYTES),
                1024, 1024 * 1024);
        this.rateLimitPerMinute = clamp(
                getConfig().getInt("web.rate-limit-per-minute", 60), 1, 100_000);
        this.globalRateLimitPerMinute = clamp(
                getConfig().getInt("web.global-rate-limit-per-minute", 600), 1, 1_000_000);

        List<String> configuredBlocked;
        try {
            // Fail closed: a scalar where a list belongs refuses to start rather
            // than silently falling back to "nothing is blocked".
            this.allowedIps = readStringList("web.allowed-ips", List.of());
            configuredBlocked = readStringList("web.blocked-commands", null);
            if (configuredBlocked == null) {
                // Older configs used blocked-prefixes; read them as command names.
                configuredBlocked = readStringList("web.blocked-prefixes", null);
            }
        } catch (IllegalArgumentException exception) {
            getLogger().severe("Web console not started: " + exception.getMessage()
                    + ". Use a YAML list of strings.");
            return;
        }
        if (configuredBlocked == null) {
            configuredBlocked = WebSecurity.DEFAULT_BLOCKED_COMMANDS;
        }
        this.blockedCommands = WebSecurity.denySet(configuredBlocked);
        this.rateLimiter = new RequestRateLimiter(rateLimitPerMinute, globalRateLimitPerMinute,
                MAX_TRACKED_IPS, RATE_WINDOW_MILLIS);

        if (!WebSecurity.isLoopbackBind(bind)) {
            if (!getConfig().getBoolean("web.allow-remote", false)) {
                getLogger().severe("Web console not started: web.bind " + bind
                        + " is not loopback. Set web.allow-remote: true and a non-empty"
                        + " web.allowed-ips, or keep 127.0.0.1 and use an SSH tunnel.");
                return;
            }
            if (allowedIps.isEmpty()) {
                getLogger().severe("Web console not started: web.bind " + bind
                        + " is not loopback and web.allowed-ips is empty."
                        + " List the allowed source IPs as well as web.allow-remote: true.");
                return;
            }
            getLogger().warning("Web console bound to " + bind + " and restricted to "
                    + allowedIps.size() + " source IP(s). Plain HTTP tokens are sniffable;"
                    + " put TLS in front of it.");
        }

        // Must run before the JDK creates its HTTP server: these properties are
        // read once by com.sun.net.httpserver.ServerImpl and stop a slow client
        // from holding a fixed-pool worker forever.
        tuneHttpServer();
        try {
            this.server = HttpServer.create(new InetSocketAddress(bind, port), 0);
        } catch (IOException | RuntimeException exception) {
            getLogger().severe("Could not bind web console on " + bind + ":" + port + " — "
                    + exception.getMessage());
            return;
        }
        this.executor = Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "GuabWebConsole");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/health", this::health);
        server.createContext("/command", this::command);
        server.start();
        getLogger().info("Web console listening on " + bind + ":" + port
                + " (Bearer token; loopback + SSH tunnel recommended).");
    }

    @Override
    public void onDisable() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private void health(HttpExchange exchange) {
        try {
            if (!"/health".equals(exchange.getRequestURI().getPath())) {
                respond(exchange, 404, "not found\n");
                return;
            }
            String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
            if (!method.equals("GET")) {
                respond(exchange, 405, "method not allowed\n");
                return;
            }
            String remote = remote(exchange);
            if (!ipAllowed(remote)) {
                respond(exchange, 403, "forbidden\n");
                return;
            }
            if (!rateLimiter.allow(remote, System.currentTimeMillis())) {
                respond(exchange, 429, "rate limited\n");
                return;
            }
            respond(exchange, 200, "ok\n");
        } finally {
            exchange.close();
        }
    }

    private void command(HttpExchange exchange) {
        String remote = remote(exchange);
        String loggedCommand = "";
        try {
            if (!"/command".equals(exchange.getRequestURI().getPath())) {
                respond(exchange, 404, "not found\n");
                return;
            }
            String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
            if (!method.equals("GET") && !method.equals("POST")) {
                respond(exchange, 405, "method not allowed\n");
                return;
            }
            if (!ipAllowed(remote)) {
                respond(exchange, 403, "forbidden\n");
                return;
            }
            // Count unauthenticated attempts too, so a token-guessing loop is
            // throttled before any body is read.
            if (!rateLimiter.allow(remote, System.currentTimeMillis())) {
                respond(exchange, 429, "rate limited\n");
                return;
            }

            if (!matches(headerToken(exchange))) {
                getLogger().warning("Rejected web command from "
                        + WebSecurity.logSafe(remote) + ": bad token.");
                respond(exchange, 401, "bad token\n");
                return;
            }

            Map<String, String> params;
            try {
                params = new LinkedHashMap<>(WebSecurity.parseParameters(
                        exchange.getRequestURI().getRawQuery()));
            } catch (WebSecurity.DuplicateParameterException exception) {
                respond(exchange, 400, "duplicate parameter\n");
                return;
            } catch (IllegalArgumentException exception) {
                respond(exchange, 400, "bad query\n");
                return;
            }
            if (method.equals("POST")) {
                // Only read the body after authentication and the IP/rate checks pass.
                Map<String, String> body = parseBody(exchange);
                for (Map.Entry<String, String> entry : body.entrySet()) {
                    if (params.putIfAbsent(entry.getKey(), entry.getValue()) != null) {
                        respond(exchange, 400, "duplicate parameter\n");
                        return;
                    }
                }
            }
            // Query/body tokens are refused outright: only a header can carry one.
            if (params.containsKey("token")) {
                respond(exchange, 400, "token must be sent in the Authorization header\n");
                return;
            }

            String command = WebSecurity.normalizeCommand(params.get("cmd"));
            if (command.isEmpty()) {
                respond(exchange, 400, "missing cmd\n");
                return;
            }
            loggedCommand = command;
            if (command.length() > maxCommandLength) {
                respond(exchange, 413, "command too long\n");
                return;
            }
            if (blockedCommands.contains(WebSecurity.commandName(command))) {
                getLogger().warning("Blocked web command from "
                        + WebSecurity.logSafe(remote) + ": /" + WebSecurity.logSafe(command));
                respond(exchange, 403, "command blocked\n");
                return;
            }

            List<String> output = run(command);
            getLogger().info("[" + WebSecurity.logSafe(remote) + "] /"
                    + WebSecurity.logSafe(command));
            respond(exchange, 200, output.isEmpty() ? "OK\n" : String.join("\n", output) + "\n");
        } catch (BodyTooLargeException exception) {
            respond(exchange, 413, "body too large\n");
        } catch (WebSecurity.DuplicateParameterException exception) {
            respond(exchange, 400, "duplicate parameter\n");
        } catch (IllegalArgumentException exception) {
            respond(exchange, 400, "bad request\n");
        } catch (Exception exception) {
            // The client gets a generic line; the log keeps the escaped detail
            // and the remote/command for an operator to trace.
            getLogger().warning("Web command failed from " + WebSecurity.logSafe(remote)
                    + " for /" + WebSecurity.logSafe(loggedCommand) + ": "
                    + WebSecurity.logSafe(String.valueOf(exception)));
            respond(exchange, 500, "server error\n");
        } finally {
            exchange.close();
        }
    }

    private String headerToken(HttpExchange exchange) {
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        if (authorization != null
                && authorization.toLowerCase(Locale.ROOT).startsWith("bearer ")) {
            String value = authorization.substring(7).trim();
            if (!value.isEmpty()) {
                return value;
            }
        }
        String direct = exchange.getRequestHeaders().getFirst("X-Guab-Token");
        if (direct != null && !direct.isBlank()) {
            return direct.trim();
        }
        String alternate = exchange.getRequestHeaders().getFirst("X-Auth-Token");
        if (alternate != null && !alternate.isBlank()) {
            return alternate.trim();
        }
        return null;
    }

    private List<String> run(String command) throws Exception {
        CompletableFuture<List<String>> future = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(this, () -> {
            List<String> lines = new ArrayList<>();
            try {
                CommandSender sender = Bukkit.createCommandSender(component ->
                        lines.add(LegacyComponentSerializer.legacySection().serialize(component)));
                Bukkit.dispatchCommand(sender, command);
                future.complete(lines);
            } catch (Throwable throwable) {
                future.completeExceptionally(throwable);
            }
        });
        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (TimeoutException exception) {
            return List.of("timed out on the server thread");
        }
    }

    private boolean matches(String provided) {
        if (provided == null) {
            return false;
        }
        return MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }

    private boolean ipAllowed(String remote) {
        return allowedIps.isEmpty() || allowedIps.contains(remote);
    }

    private Map<String, String> parseBody(HttpExchange exchange) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        long declared = parseContentLength(exchange);
        if (declared > maxBodyBytes) {
            throw new BodyTooLargeException();
        }
        try (InputStream stream = exchange.getRequestBody()) {
            byte[] data = readLimited(stream);
            String body = new String(data, StandardCharsets.UTF_8);
            if (body.isBlank()) {
                return Map.of();
            }
            if (contentType != null
                    && contentType.toLowerCase(Locale.ROOT)
                    .contains("application/x-www-form-urlencoded")) {
                Map<String, String> form = WebSecurity.parseParameters(body);
                if (form.containsKey("cmd")) {
                    return form;
                }
                // curl --data sends form encoding; treat a bare body as the command.
            }
            return Map.of("cmd", body.trim());
        }
    }

    private long parseContentLength(HttpExchange exchange) {
        String raw = exchange.getRequestHeaders().getFirst("Content-Length");
        if (raw == null || raw.isBlank()) {
            return -1L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException exception) {
            return -1L;
        }
    }

    private byte[] readLimited(InputStream stream) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[2048];
        int total = 0;
        int read;
        while ((read = stream.read(buffer)) != -1) {
            total += read;
            if (total > maxBodyBytes) {
                throw new BodyTooLargeException();
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private void respond(HttpExchange exchange, int status, String body) {
        try {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream stream = exchange.getResponseBody()) {
                stream.write(bytes);
            }
        } catch (IOException ignored) {
            // The client disconnected; nothing left to do.
        }
    }

    /**
     * Reads a YAML list strictly: a key that is present but is not a list of
     * strings raises, so a hand-edited {@code blocked-commands: op} cannot
     * quietly disable the deny list.
     */
    private List<String> readStringList(String path, List<String> fallback) {
        Object raw = getConfig().get(path);
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(path + " must be a YAML list, not a scalar");
        }
        List<String> values = new ArrayList<>(list.size());
        for (Object element : list) {
            if (!(element instanceof String text)) {
                throw new IllegalArgumentException(path + " must contain only strings");
            }
            values.add(text);
        }
        return List.copyOf(values);
    }

    private void tuneHttpServer() {
        setHttpProperty("sun.net.httpserver.maxReqTime",
                Integer.toString(Math.max(10, timeoutSeconds + 10)));
        setHttpProperty("sun.net.httpserver.maxRspTime",
                Integer.toString(Math.max(30, timeoutSeconds + 20)));
        setHttpProperty("sun.net.httpserver.maxConnections", Integer.toString(MAX_CONNECTIONS));
    }

    private void setHttpProperty(String key, String value) {
        try {
            System.setProperty(key, value);
        } catch (RuntimeException | LinkageError exception) {
            getLogger().warning("Could not set " + key + ": " + exception.getMessage());
        }
    }

    private static String remote(HttpExchange exchange) {
        try {
            return exchange.getRemoteAddress().getAddress().getHostAddress();
        } catch (RuntimeException exception) {
            return "unknown";
        }
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static final class BodyTooLargeException extends IOException {
        private BodyTooLargeException() {
            super("body too large");
        }
    }
}
