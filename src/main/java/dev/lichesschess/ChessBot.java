package dev.lichesschess;

/** An engine that picks a move for a position. Level 1 (weakest) to 8 (strongest). */
public interface ChessBot {
    /** Returns a move such as e2e4 or e7e8q, or null if there is no legal move. May take a while: call off the main thread. */
    String bestMove(ChessGame position, int level) throws Exception;

    String name();

    void close();
}
