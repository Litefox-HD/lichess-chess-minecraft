package dev.lichesschess;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Talks to the Lichess Board and Challenge APIs (https://lichess.org/api). One instance per logged-in player. */
public class LichessClient {
    private static final String API = "https://lichess.org";

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final Consumer<String> messages;
    private final Consumer<ChessGame> boardChanged;

    private volatile String token;
    private volatile String username;
    private volatile String gameId;
    private volatile boolean iAmWhite;
    private volatile boolean running;
    private volatile Thread eventThread;

    // clock (milliseconds remaining as of clockStamp); -1 = no clock
    private volatile long wtime = -1, btime = -1;
    private volatile long clockStamp;
    private volatile boolean clockRunning, clockWhiteMoves;

    /** Names and ratings of both players, e.g. "Elo 1523" or "Elo 1500?" for provisional ratings. */
    public record GameInfo(String whiteName, String whiteRating, String blackName, String blackRating) {
    }

    private volatile Consumer<GameInfo> infoListener;
    private volatile boolean oppDraw, myDraw; // draw offers in the running game

    public void setInfoListener(Consumer<GameInfo> listener) {
        infoListener = listener;
    }

    // pending incoming challenge
    private volatile String incomingId;
    private volatile String incomingFrom;
    private volatile String incomingTc;

    public LichessClient(Consumer<String> messages, Consumer<ChessGame> boardChanged) {
        this.messages = messages;
        this.boardChanged = boardChanged;
    }

    public void login(String newToken) {
        shutdown();
        token = newToken;
        running = true;
        Thread th = new Thread(() -> {
            try {
                HttpResponse<String> r = http.send(req("/api/account").GET().build(), BodyHandlers.ofString());
                if (r.statusCode() != 200) {
                    messages.accept("Login failed (HTTP " + r.statusCode() + "). Check the token and its scopes.");
                    running = false;
                    return;
                }
                username = JsonParser.parseString(r.body()).getAsJsonObject().get("username").getAsString();
                messages.accept("Logged in as " + username + ". Use the GUI or /lichess seek to find a game.");
                runEvents();
            } catch (InterruptedException ignored) {
            } catch (Exception e) {
                messages.accept("Login failed: " + e.getMessage());
            }
        }, "lichess-events");
        th.setDaemon(true);
        eventThread = th;
        th.start();
    }

    public void shutdown() {
        running = false;
        gameId = null;
        incomingId = null;
        Thread t = eventThread;
        if (t != null) t.interrupt();
    }

    public boolean isLoggedIn() {
        return username != null && running;
    }

    public boolean hasGame() {
        return gameId != null;
    }

    public boolean isWhite() {
        return iAmWhite;
    }

    public String incomingId() {
        return incomingId;
    }

    public boolean clockPresent() {
        return wtime >= 0 && btime >= 0;
    }

    public boolean clockRunning() {
        return clockRunning;
    }

    public long whiteMs() {
        long t = wtime;
        if (clockRunning && clockWhiteMoves) t -= System.currentTimeMillis() - clockStamp;
        return Math.max(0, t);
    }

    public long blackMs() {
        long t = btime;
        if (clockRunning && !clockWhiteMoves) t -= System.currentTimeMillis() - clockStamp;
        return Math.max(0, t);
    }

    public void clearClock() {
        wtime = -1;
        btime = -1;
        clockRunning = false;
    }

    public boolean oppDrawOffer() {
        return oppDraw;
    }

    public boolean myDrawOffer() {
        return myDraw;
    }

    /** Offers a draw, or accepts the opponent's offer. */
    public void offerDraw() {
        String id = gameId;
        if (id != null) post("/api/board/game/" + id + "/draw/yes", null);
    }

    public void declineDraw() {
        String id = gameId;
        if (id != null) post("/api/board/game/" + id + "/draw/no", null);
    }

    /** Starts an untimed casual game against Lichess's Stockfish (level 1-8). */
    public void challengeAi(int level, String color) {
        if (username == null) {
            messages.accept("Log in to Lichess first (button in the chess GUI).");
            return;
        }
        messages.accept("Starting a game against Stockfish level " + level + " on Lichess...");
        post("/api/challenge/ai", "level=" + level + "&color=" + color + "&variant=standard");
    }

    public void seek(int minutes, int increment) {
        if (username == null) {
            messages.accept("Log in to Lichess first (button in the chess GUI).");
            return;
        }
        String form = "rated=false&time=" + minutes + "&increment=" + increment + "&variant=standard&color=random";
        messages.accept("Looking for a casual " + minutes + "+" + increment + " game...");
        post("/api/board/seek", form);
    }

    /** Challenge a Lichess user. Needs the "challenge:write" token scope. */
    public void challenge(String user, int minutes, int increment) {
        if (username == null) {
            messages.accept("Log in to Lichess first (button in the chess GUI).");
            return;
        }
        String form = "rated=false&clock.limit=" + (minutes * 60) + "&clock.increment=" + increment
            + "&variant=standard&color=random";
        messages.accept("Challenging " + user + " to a casual " + minutes + "+" + increment
            + " game. They have to accept on Lichess.");
        post("/api/challenge/" + URLEncoder.encode(user, StandardCharsets.UTF_8), form);
    }

    public void acceptIncoming() {
        String id = incomingId;
        if (id == null) return;
        incomingId = null;
        post("/api/challenge/" + id + "/accept", null);
    }

    public void declineIncoming() {
        String id = incomingId;
        if (id == null) return;
        incomingId = null;
        post("/api/challenge/" + id + "/decline", null);
        messages.accept("Challenge declined.");
    }

    public void move(String uci) {
        String id = gameId;
        if (id == null) {
            messages.accept("No active game.");
            return;
        }
        post("/api/board/game/" + id + "/move/" + uci, null);
    }

    public void resign() {
        String id = gameId;
        if (id == null) {
            messages.accept("No active game.");
            return;
        }
        post("/api/board/game/" + id + "/resign", null);
    }

    // ---- internals ----

    private HttpRequest.Builder req(String path) {
        return HttpRequest.newBuilder(URI.create(API + path))
                .header("Authorization", "Bearer " + token)
                .timeout(Duration.ofHours(3));
    }

    /** POST on a background thread; only errors are reported (a seek stays open until a game is found). */
    private void post(String path, String form) {
        Thread th = new Thread(() -> {
            try {
                HttpRequest.Builder b = req(path);
                if (form != null) {
                    b.header("Content-Type", "application/x-www-form-urlencoded")
                     .POST(HttpRequest.BodyPublishers.ofString(form));
                } else {
                    b.POST(HttpRequest.BodyPublishers.noBody());
                }
                HttpResponse<String> r = http.send(b.build(), BodyHandlers.ofString());
                if (r.statusCode() != 200) messages.accept("Lichess: " + r.body());
            } catch (InterruptedException ignored) {
            } catch (IOException e) {
                messages.accept("Network error: " + e.getMessage());
            }
        }, "lichess-post");
        th.setDaemon(true);
        th.start();
    }

    private void runEvents() throws InterruptedException {
        while (running) {
            try {
                HttpResponse<Stream<String>> r = http.send(req("/api/stream/event").GET().build(), BodyHandlers.ofLines());
                if (r.statusCode() != 200) {
                    messages.accept("Event stream error: HTTP " + r.statusCode());
                    running = false;
                    return;
                }
                r.body().forEach(this::onEvent);
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                if (running) messages.accept("Connection lost, retrying...");
            }
            if (running) Thread.sleep(3000);
        }
    }

    private void readClock(JsonObject state, boolean whiteToMove, boolean running) {
        try {
            if (state.has("wtime") && state.has("btime")) {
                wtime = state.get("wtime").getAsLong();
                btime = state.get("btime").getAsLong();
                clockStamp = System.currentTimeMillis();
                clockWhiteMoves = whiteToMove;
                clockRunning = running;
            }
        } catch (RuntimeException e) {
            // unlimited game or unexpected format: no clock
        }
    }

    private static String playerName(JsonObject p) {
        if (p == null) return "?";
        if (p.has("name") && !p.get("name").isJsonNull()) return p.get("name").getAsString();
        if (p.has("aiLevel")) return "Stockfish";
        return "Anonymous";
    }

    private static String ratingText(JsonObject p) {
        if (p != null && p.has("aiLevel")) return "Level " + p.get("aiLevel").getAsInt();
        if (p == null || !p.has("rating") || p.get("rating").isJsonNull()) return "Elo -";
        String r = "Elo " + p.get("rating").getAsInt();
        boolean provisional = p.has("provisional") && p.get("provisional").getAsBoolean();
        return provisional ? r + "?" : r;
    }

    private static String str(JsonObject o, String key, String fallback) {
        return (o != null && o.has(key) && !o.get(key).isJsonNull()) ? o.get(key).getAsString() : fallback;
    }

    private static JsonObject obj(JsonObject o, String key) {
        return (o != null && o.has(key) && o.get(key).isJsonObject()) ? o.getAsJsonObject(key) : null;
    }

    private void onEvent(String line) {
        if (line.isBlank()) return; // keep-alive
        JsonObject o = JsonParser.parseString(line).getAsJsonObject();
        String type = str(o, "type", "");
        switch (type) {
            case "gameStart" -> {
                JsonObject game = obj(o, "game");
                String id = str(game, "gameId", str(game, "id", null));
                if (id == null || gameId != null) return; // one game at a time
                incomingId = null;
                clearClock();
                oppDraw = false;
                myDraw = false;
                gameId = id;
                Thread th = new Thread(() -> streamGame(id), "lichess-game-" + id);
                th.setDaemon(true);
                th.start();
            }
            case "challenge" -> onChallenge(obj(o, "challenge"));
            case "challengeCanceled" -> {
                String id = str(obj(o, "challenge"), "id", "");
                if (id.equals(incomingId)) {
                    incomingId = null;
                    messages.accept("The challenge was canceled.");
                }
            }
            case "challengeDeclined" -> {
                String who = str(obj(obj(o, "challenge"), "destUser"), "name", "Your opponent");
                messages.accept(who + " declined your challenge.");
            }
            default -> {
            }
        }
    }

    private void onChallenge(JsonObject ch) {
        if (ch == null) return;
        JsonObject challenger = obj(ch, "challenger");
        String fromId = str(challenger, "id", "");
        if (username != null && username.equalsIgnoreCase(fromId)) return; // our own outgoing challenge
        String id = str(ch, "id", null);
        if (id == null) return;
        String name = str(challenger, "name", "Someone");
        String variant = str(obj(ch, "variant"), "key", "standard");
        if (!"standard".equals(variant)) {
            post("/api/challenge/" + id + "/decline", null);
            messages.accept("Declined a " + variant + " challenge from " + name + " (only standard chess is supported).");
            return;
        }
        String tc = str(obj(ch, "timeControl"), "show", "");
        incomingId = id;
        incomingFrom = name;
        incomingTc = tc;
        messages.accept("Challenge from " + name + (tc.isEmpty() ? "" : " (" + tc + ")") + " on Lichess.");
    }

    private void streamGame(String id) {
        messages.accept("Game started: https://lichess.org/" + id);
        try {
            HttpResponse<Stream<String>> r = http.send(req("/api/board/game/stream/" + id).GET().build(), BodyHandlers.ofLines());
            r.body().forEach(l -> onGameLine(id, l));
        } catch (Exception e) {
            messages.accept("Game stream ended: " + e.getMessage());
        }
        if (id.equals(gameId)) gameId = null;
    }

    private void onGameLine(String id, String line) {
        if (line.isBlank()) return;
        JsonObject o = JsonParser.parseString(line).getAsJsonObject();
        String type = str(o, "type", "");
        if (type.equals("gameFull")) {
            String whiteId = str(obj(o, "white"), "id", "");
            iAmWhite = username != null && username.equalsIgnoreCase(whiteId);
            messages.accept("You play " + (iAmWhite ? "white" : "black") + ".");
            Consumer<GameInfo> il = infoListener;
            if (il != null) {
                JsonObject w = obj(o, "white"), b = obj(o, "black");
                il.accept(new GameInfo(playerName(w), ratingText(w), playerName(b), ratingText(b)));
            }
            apply(id, obj(o, "state"));
        } else if (type.equals("gameState")) {
            apply(id, o);
        }
    }

    private void apply(String id, JsonObject state) {
        if (state == null) return;
        String moves = str(state, "moves", "").trim();
        String status = str(state, "status", "started");
        ChessGame pos = new ChessGame();
        int count = 0;
        if (!moves.isEmpty()) {
            for (String m : moves.split(" ")) {
                pos.applyTrusted(m);
                count++;
            }
        }
        boolean whiteToMove = count % 2 == 0;
        boolean started = status.equals("created") || status.equals("started");
        readClock(state, whiteToMove, started && count >= 2); // the clock starts after both players moved once
        boolean wd = started && state.has("wdraw") && state.get("wdraw").getAsBoolean();
        boolean bd = started && state.has("bdraw") && state.get("bdraw").getAsBoolean();
        boolean opp = iAmWhite ? bd : wd;
        if (opp && !oppDraw) messages.accept("Your opponent offers a draw.");
        oppDraw = opp;
        myDraw = iAmWhite ? wd : bd;
        boardChanged.accept(pos);

        if (started) {
            if (whiteToMove == iAmWhite) messages.accept("Your move.");
        } else {
            String winner = state.has("winner") ? ", winner: " + str(state, "winner", "") : "";
            messages.accept("Game over (" + status + winner + ").");
            if (id.equals(gameId)) gameId = null;
        }
    }
}
