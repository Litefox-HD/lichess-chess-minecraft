package dev.lichesschess;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A game on this Minecraft server: two players, or one player against the built-in/Stockfish bot. */
public class LocalGame {
    /** Stands in for the bot in the white/black slots. */
    public static final UUID BOT_ID = UUID.nameUUIDFromBytes("lichesschess-bot".getBytes(StandardCharsets.UTF_8));

    public final ChessGame rules = new ChessGame();
    public final UUID whiteId, blackId;
    public final String whiteName, blackName;

    public int botLevel;         // 0 = no bot, otherwise the bot's level (1-8)
    public UUID drawOfferedBy;   // pending draw offer, or null

    public LocalGame(UUID whiteId, String whiteName, UUID blackId, String blackName) {
        this.whiteId = whiteId;
        this.whiteName = whiteName;
        this.blackId = blackId;
        this.blackName = blackName;
    }

    public static LocalGame vsBot(UUID human, String humanName, boolean humanWhite, int level) {
        LocalGame g = humanWhite
            ? new LocalGame(human, humanName, BOT_ID, "Chess Bot")
            : new LocalGame(BOT_ID, "Chess Bot", human, humanName);
        g.botLevel = level;
        return g;
    }

    public boolean isWhite(UUID id) {
        return whiteId.equals(id);
    }

    public boolean hasBot() {
        return botLevel > 0;
    }

    public boolean isBot(UUID id) {
        return hasBot() && BOT_ID.equals(id);
    }

    public boolean botToMove() {
        if (!hasBot() || rules.isOver()) return false;
        return BOT_ID.equals(rules.whiteToMove() ? whiteId : blackId);
    }
}
