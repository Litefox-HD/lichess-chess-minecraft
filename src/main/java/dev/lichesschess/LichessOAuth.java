package dev.lichesschess;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Log in with Lichess": the player approves the login in the browser and the mod receives a token,
 * so nobody has to copy a token around. This is the OAuth2 authorization code flow with PKCE, which Lichess
 * supports without registration. A tiny web server on localhost catches the redirect from the browser.
 */
public final class LichessOAuth {
    public static final String CLIENT_ID = "lichess-minecraft-chess-mod";
    public static final String SCOPES = "board:play challenge:write";
    private static final int FIRST_PORT = 38_200, PORT_TRIES = 20;
    private static final Pattern ACCESS_TOKEN = Pattern.compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String baseUrl;

    public LichessOAuth() {
        this("https://lichess.org");
    }

    LichessOAuth(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    /**
     * Starts the login. openBrowser receives the page the player has to open; the returned future completes with the
     * access token, or fails with an IOException that says what went wrong (denied, timed out, ...).
     */
    public CompletableFuture<String> login(Consumer<String> openBrowser, long timeoutMs) {
        CompletableFuture<String> result = new CompletableFuture<>();
        final ServerSocket server;
        try {
            server = bindLoopback();
        } catch (IOException e) {
            result.completeExceptionally(new IOException("could not open a local port for the login (" + e.getMessage() + ")", e));
            return result;
        }
        String verifier = randomUrlSafe(32);
        String state = randomUrlSafe(16);
        String redirect = "http://localhost:" + server.getLocalPort() + "/callback";
        String url = baseUrl + "/oauth?" + query(
            "response_type", "code",
            "client_id", CLIENT_ID,
            "redirect_uri", redirect,
            "scope", SCOPES,
            "state", state,
            "code_challenge_method", "S256",
            "code_challenge", challengeFor(verifier));

        Thread thread = new Thread(() -> {
            try {
                String code = waitForCode(server, state, System.currentTimeMillis() + timeoutMs);
                result.complete(exchange(code, verifier, redirect));
            } catch (Exception e) {
                result.completeExceptionally(e);
            } finally {
                try {
                    server.close();
                } catch (IOException ignored) {
                    // already closed
                }
            }
        }, "lichess-oauth");
        thread.setDaemon(true);
        thread.start();

        openBrowser.accept(url);
        return result;
    }

    // ---- PKCE ----

    public static String challengeFor(String verifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-256 is always available
        }
    }

    private static String randomUrlSafe(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String query(String... keyValues) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keyValues.length; i += 2) {
            if (i > 0) sb.append('&');
            sb.append(URLEncoder.encode(keyValues[i], StandardCharsets.UTF_8)).append('=')
              .append(URLEncoder.encode(keyValues[i + 1], StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    // ---- the local redirect listener ----

    private static ServerSocket bindLoopback() throws IOException {
        InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        for (int i = 0; i < PORT_TRIES; i++) {
            try {
                return new ServerSocket(FIRST_PORT + i, 1, loopback);
            } catch (IOException busy) {
                // try the next port
            }
        }
        return new ServerSocket(0, 1, loopback);
    }

    private static String waitForCode(ServerSocket server, String expectedState, long deadline) throws IOException {
        while (true) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) throw new IOException("the login was not completed in time");
            server.setSoTimeout((int) Math.min(left, Integer.MAX_VALUE));
            Socket socket;
            try {
                socket = server.accept();
            } catch (SocketTimeoutException e) {
                throw new IOException("the login was not completed in time");
            }
            try (socket) {
                socket.setSoTimeout(5_000);
                String requestLine = readRequestLine(socket);
                if (requestLine == null) continue; // an empty connection from the browser
                String[] parts = requestLine.split(" ");
                if (parts.length < 2 || !parts[1].startsWith("/callback")) {
                    respond(socket, 404, "Not found");
                    continue;
                }
                Map<String, String> params = parseQuery(parts[1]);
                if (!expectedState.equals(params.get("state"))) {
                    respond(socket, 400, "This login link does not belong to the running login. You can close this tab.");
                    continue;
                }
                if (params.containsKey("error")) {
                    respond(socket, 200, "Login cancelled. You can close this tab and go back to Minecraft.");
                    throw new IOException("the login was cancelled or denied (" + params.get("error") + ")");
                }
                String code = params.get("code");
                if (code == null || code.isEmpty()) {
                    respond(socket, 400, "No login code received.");
                    continue;
                }
                respond(socket, 200, "Logged in with Lichess. You can close this tab and go back to Minecraft.");
                return code;
            } catch (SocketTimeoutException | java.net.SocketException ignored) {
                // a connection that never sent a request: wait for the next one
            }
        }
    }

    private static String readRequestLine(Socket socket) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
        String first = in.readLine();
        if (first == null || first.isBlank()) return null;
        String line;
        while ((line = in.readLine()) != null && !line.isEmpty()) {
            // skip the headers
        }
        return first;
    }

    private static Map<String, String> parseQuery(String target) {
        Map<String, String> params = new HashMap<>();
        int q = target.indexOf('?');
        if (q < 0) return params;
        for (String pair : target.substring(q + 1).split("&")) {
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            params.put(URLDecoder.decode(key, StandardCharsets.UTF_8), URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return params;
    }

    private static void respond(Socket socket, int status, String message) throws IOException {
        String html = "<!doctype html><html><head><meta charset=\"utf-8\"><title>Lichess login</title></head>"
            + "<body style=\"font-family:sans-serif;text-align:center;margin-top:20vh\"><h2>" + message + "</h2></body></html>";
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + (status == 200 ? " OK" : " Error") + "\r\n"
            + "Content-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
        OutputStream out = socket.getOutputStream();
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    // ---- exchanging the code for a token ----

    private String exchange(String code, String verifier, String redirect) throws IOException, InterruptedException {
        String form = query(
            "grant_type", "authorization_code",
            "code", code,
            "code_verifier", verifier,
            "redirect_uri", redirect,
            "client_id", CLIENT_ID);
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/token"))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form))
            .build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Lichess did not accept the login (HTTP " + response.statusCode() + ")");
        }
        Matcher m = ACCESS_TOKEN.matcher(response.body());
        if (!m.find()) throw new IOException("Lichess sent no token");
        return m.group(1);
    }
}
