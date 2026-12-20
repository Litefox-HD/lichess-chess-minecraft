package dev.lichesschess;

import java.util.UUID;

/** Everything the mod remembers about one player: Lichess login, current game and what their GUI shows. */
public class PlayerSession {
    public static final long CHALLENGE_TTL_MS = 120_000;

    public final UUID id;
    public final String name;
    public final ChessData data = new ChessData();

    public LichessClient client;   // null until /lichess token
    public LocalGame local;        // current game against another player on this server
    public ChessGame position;     // full position of the current Lichess game (for legal moves)
    public PlayerInfoPayload info; // names and ratings shown in the GUI
    public long legalMask;         // legal target squares of the selected piece, bit = file + 8*rank
    public ChessBoard shown = new ChessBoard();
    public int selF = -1, selR = -1;
    public String pendingUci;      // pawn move waiting for the promotion choice
    public int eventCode;          // 0 none, 1 move rejected, 2 game over, 3 check
    public boolean lastWhite = true;

    // incoming challenge from another player on this server
    public UUID challengerId;
    public String challengerName;
    public long challengeTime;

    public PlayerSession(UUID id, String name) {
        this.id = id;
        this.name = name;
    }

    public boolean inGame() {
        return local != null || (client != null && client.hasGame());
    }

    public boolean isWhite() {
        if (local != null) return local.isWhite(id);
        return client != null && client.isWhite();
    }

    public boolean hasLocalChallenge() {
        return challengerId != null && System.currentTimeMillis() - challengeTime < CHALLENGE_TTL_MS;
    }

    public boolean hasLichessChallenge() {
        return client != null && client.incomingId() != null;
    }

    public void select(int f, int r) {
        selF = f;
        selR = r;
    }

    public void deselect() {
        selF = -1;
        selR = -1;
        legalMask = 0;
    }
}
