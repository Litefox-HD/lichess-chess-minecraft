package dev.lichesschess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SimpleBotTest {
    private final SimpleBot bot = new SimpleBot();

    @Test
    void findsMateInOne() {
        for (int level : new int[]{3, 5, 6}) {
            assertEquals("a1a8", bot.bestMove(ChessGame.fromFen("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1"), level), "level " + level);
        }
    }

    @Test
    void takesAFreeQueen() {
        assertEquals("d1d5", bot.bestMove(ChessGame.fromFen("4k3/8/8/3q4/8/8/8/3RK3 w - - 0 1"), 5));
    }

    @Test
    void playsALegalMoveOnEveryLevel() {
        for (int level = 1; level <= 6; level++) {
            ChessGame g = new ChessGame();
            String move = bot.bestMove(g.snapshot(), level);
            assertNotNull(move, "level " + level);
            assertNull(g.play(move), "level " + level + " played an illegal move " + move);
        }
    }

    @Test
    void returnsNullWhenThereIsNoMove() {
        // black is checkmated
        assertNull(bot.bestMove(ChessGame.fromFen("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"), 4));
    }

    @Test
    void selfPlayStaysLegal() {
        ChessGame g = new ChessGame();
        for (int ply = 0; ply < 40 && !g.isOver(); ply++) {
            String move = bot.bestMove(g.snapshot(), 2);
            assertNotNull(move);
            assertNull(g.play(move), "illegal bot move " + move + " in " + g.toFen());
        }
    }

    @Test
    void evaluationIsRoughlyEqualAtTheStartAndFavoursTheSideWithMoreMaterial() {
        assertTrue(Math.abs(SimpleBot.evaluate(new ChessGame())) < 50);
        // white is a queen up, white to move
        assertTrue(SimpleBot.evaluate(ChessGame.fromFen("4k3/8/8/8/8/8/8/3QK3 w - - 0 1")) > 500);
    }
}
