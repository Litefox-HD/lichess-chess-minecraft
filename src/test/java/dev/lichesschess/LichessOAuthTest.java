package dev.lichesschess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LichessOAuthTest {
    private HttpServer fakeLichess;
    private final AtomicReference<Map<String, String>> tokenRequest = new AtomicReference<>();
    private int tokenStatus = 200;
    private String baseUrl;

    @BeforeEach
    void startFakeLichess() throws IOException {
        fakeLichess = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        fakeLichess.createContext("/api/token", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            tokenRequest.set(parse(body));
            byte[] answer = (tokenStatus == 200
                ? "{\"token_type\":\"Bearer\",\"access_token\":\"lip_secret123\",\"expires_in\":31536000}"
                : "{\"error\":\"invalid_grant\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(tokenStatus, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        fakeLichess.start();
        baseUrl = "http://127.0.0.1:" + fakeLichess.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        fakeLichess.stop(0);
    }

    private static Map<String, String> parse(String query) {
        Map<String, String> m = new HashMap<>();
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            m.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return m;
    }

    private static String get(String url) throws Exception {
        HttpResponse<String> r = HttpClient.newHttpClient()
            .send(HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.ofString());
        return r.statusCode() + " " + r.body();
    }

    @Test
    void pkceChallengeMatchesTheRfcExample() {
        // RFC 7636, appendix B
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            LichessOAuth.challengeFor("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
    }

    @Test
    void fullLoginReturnsTheTokenAndProvesPossessionOfTheVerifier() throws Exception {
        AtomicReference<Map<String, String>> authRequest = new AtomicReference<>();
        CompletableFuture<String> future = new LichessOAuth(baseUrl).login(url -> {
            assertTrue(url.startsWith(baseUrl + "/oauth?"), url);
            authRequest.set(parse(url.substring(url.indexOf('?') + 1)));
            Map<String, String> a = authRequest.get();
            new Thread(() -> {
                try {
                    // a stray request and a request with a wrong state must not end the login
                    get(a.get("redirect_uri").replace("/callback", "/favicon.ico"));
                    assertTrue(get(a.get("redirect_uri") + "?code=evil&state=wrong").startsWith("400"));
                    // the real redirect from Lichess
                    assertTrue(get(a.get("redirect_uri") + "?code=abc123&state=" + a.get("state")).startsWith("200"));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }).start();
        }, 20_000);

        assertEquals("lip_secret123", future.get(20, TimeUnit.SECONDS));

        Map<String, String> auth = authRequest.get();
        assertEquals("code", auth.get("response_type"));
        assertEquals("S256", auth.get("code_challenge_method"));
        assertEquals(LichessOAuth.SCOPES, auth.get("scope"));
        assertTrue(auth.get("redirect_uri").startsWith("http://localhost:"));

        Map<String, String> token = tokenRequest.get();
        assertEquals("authorization_code", token.get("grant_type"));
        assertEquals("abc123", token.get("code"));
        assertEquals(auth.get("redirect_uri"), token.get("redirect_uri"));
        assertEquals(LichessOAuth.CLIENT_ID, token.get("client_id"));
        // the verifier sent now must hash to the challenge sent at the start
        assertEquals(auth.get("code_challenge"), LichessOAuth.challengeFor(token.get("code_verifier")));
    }

    @Test
    void deniedLoginFailsWithAReadableMessage() {
        CompletableFuture<String> future = new LichessOAuth(baseUrl).login(url -> {
            Map<String, String> a = parse(url.substring(url.indexOf('?') + 1));
            new Thread(() -> {
                try {
                    get(a.get("redirect_uri") + "?error=access_denied&state=" + a.get("state"));
                } catch (Exception ignored) {
                    // the test checks the future
                }
            }).start();
        }, 20_000);
        ExecutionException e = assertThrows(ExecutionException.class, () -> future.get(20, TimeUnit.SECONDS));
        assertTrue(e.getCause().getMessage().contains("denied"), e.getCause().getMessage());
    }

    @Test
    void rejectedCodeExchangeFails() {
        tokenStatus = 400;
        CompletableFuture<String> future = new LichessOAuth(baseUrl).login(url -> {
            Map<String, String> a = parse(url.substring(url.indexOf('?') + 1));
            new Thread(() -> {
                try {
                    get(a.get("redirect_uri") + "?code=abc&state=" + a.get("state"));
                } catch (Exception ignored) {
                    // the test checks the future
                }
            }).start();
        }, 20_000);
        ExecutionException e = assertThrows(ExecutionException.class, () -> future.get(20, TimeUnit.SECONDS));
        assertTrue(e.getCause().getMessage().contains("HTTP 400"), e.getCause().getMessage());
    }

    @Test
    void timesOutWhenNobodyApproves() {
        CompletableFuture<String> future = new LichessOAuth(baseUrl).login(url -> { }, 600);
        ExecutionException e = assertThrows(ExecutionException.class, () -> future.get(10, TimeUnit.SECONDS));
        assertTrue(e.getCause().getMessage().contains("not completed in time"), e.getCause().getMessage());
    }
}
