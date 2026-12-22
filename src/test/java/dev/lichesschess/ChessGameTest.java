package dev.lichesschess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ChessGameTest {

    private static void play(ChessGame g, String... moves) {
        for (String m : moves) assertNull(g.play(m), "move " + m + " should be legal in " + g.toFen());
    }

    private static boolean hasMove(ChessGame g, String uci) {
        return g.legalMoves().stream().anyMatch(m -> m.uci().equals(uci));
    }

    // ---- move generation (well-known perft numbers) ----

    @Test
    void perftStartPosition() {
        ChessGame g = new ChessGame();
        assertEquals(20, g.perft(1));
        assertEquals(400, g.perft(2));
        assertEquals(8902, g.perft(3));
        assertEquals(197281, g.perft(4));
    }

    @Test
    void perftKiwipeteCastlingAndEnPassant() {
        String fen = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1";
        assertEquals(48, ChessGame.fromFen(fen).perft(1));
        assertEquals(2039, ChessGame.fromFen(fen).perft(2));
        assertEquals(97862, ChessGame.fromFen(fen).perft(3));
    }

    @Test
    void perftEndgameWithPins() {
        String fen = "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1";
        assertEquals(14, ChessGame.fromFen(fen).perft(1));
        assertEquals(191, ChessGame.fromFen(fen).perft(2));
        assertEquals(2812, ChessGame.fromFen(fen).perft(3));
        assertEquals(43238, ChessGame.fromFen(fen).perft(4));
    }

    @Test
    void perftPromotions() {
        String fen = "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1";
        assertEquals(6, ChessGame.fromFen(fen).perft(1));
        assertEquals(264, ChessGame.fromFen(fen).perft(2));
        assertEquals(9467, ChessGame.fromFen(fen).perft(3));
    }

    @Test
    void perftMixedPosition() {
        String fen = "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8";
        assertEquals(44, ChessGame.fromFen(fen).perft(1));
        assertEquals(1486, ChessGame.fromFen(fen).perft(2));
        assertEquals(62379, ChessGame.fromFen(fen).perft(3));
    }

    // ---- castling ----

    @Test
    void castlingMovesKingAndRook() {
        ChessGame g = ChessGame.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1");
        assertTrue(hasMove(g, "e1g1"));
        assertTrue(hasMove(g, "e1c1"));
        play(g, "e1g1");
        ChessBoard b = g.toBoard();
        assertEquals('K', b.get(6, 0));
        assertEquals('R', b.get(5, 0));
        assertEquals(' ', b.get(7, 0));
        play(g, "e8c8");
        assertEquals('k', g.toBoard().get(2, 7));
        assertEquals('r', g.toBoard().get(3, 7));
    }

    @Test
    void cannotCastleThroughAttackedSquare() {
        ChessGame g = ChessGame.fromFen("r3k2r/8/8/8/8/8/5r2/R3K2R w KQkq - 0 1"); // f1 is attacked
        assertFalse(hasMove(g, "e1g1"));
        assertTrue(hasMove(g, "e1c1"));
    }

    @Test
    void cannotCastleOutOfCheck() {
        ChessGame g = ChessGame.fromFen("r3k2r/8/8/8/4r3/8/8/R3K2R w KQkq - 0 1");
        assertFalse(hasMove(g, "e1g1"));
        assertFalse(hasMove(g, "e1c1"));
    }

    @Test
    void movingARookLosesThatCastlingSide() {
        ChessGame g = ChessGame.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1");
        play(g, "a1a2", "a8a7", "a2a1", "a7a8");
        assertFalse(hasMove(g, "e1c1"));
        assertTrue(hasMove(g, "e1g1"));
    }

    // ---- en passant ----

    @Test
    void enPassantCaptureRemovesThePawn() {
        ChessGame g = ChessGame.fromFen("rnbqkbnr/ppp1pppp/8/8/3pP3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 3");
        assertTrue(hasMove(g, "d4e3"));
        play(g, "d4e3");
        assertEquals(' ', g.toBoard().get(4, 3)); // the white pawn on e4 is gone
        assertEquals('p', g.toBoard().get(4, 2));
    }

    @Test
    void enPassantIsOnlyPossibleDirectlyAfterTheDoubleStep() {
        ChessGame g = ChessGame.fromFen("rnbqkbnr/ppp1pppp/8/8/3pP3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 3");
        assertFalse(hasMove(g, "d4e3"));
    }

    // ---- promotion ----

    @Test
    void promotionNeedsAPieceLetter() {
        ChessGame g = ChessGame.fromFen("8/P6k/8/8/8/8/7K/8 w - - 0 1");
        assertNotNull(g.play("a7a8"));
        assertNull(g.play("a7a8n")); // underpromotion works
        assertEquals('N', g.toBoard().get(0, 7));
    }

    @Test
    void promotionByCapture() {
        ChessGame g = ChessGame.fromFen("1r5k/P7/8/8/8/8/8/K7 w - - 0 1");
        assertTrue(hasMove(g, "a7b8q"));
        play(g, "a7b8q");
        assertEquals('Q', g.toBoard().get(1, 7));
    }

    // ---- illegal moves ----

    @Test
    void illegalMovesAreRejected() {
        ChessGame g = new ChessGame();
        assertNotNull(g.play("e2e5"));   // too far
        assertNotNull(g.play("e7e5"));   // not your piece
        assertNotNull(g.play("e1e2"));   // blocked by own pawn
    }

    @Test
    void pinnedPieceCannotMove() {
        ChessGame g = ChessGame.fromFen("4k3/8/8/8/4r3/8/4N3/4K3 w - - 0 1");
        assertTrue(g.legalMoves().stream().noneMatch(m -> m.ff() == 4 && m.fr() == 1));
    }

    @Test
    void kingCannotMoveIntoCheck() {
        ChessGame g = ChessGame.fromFen("4k3/8/8/8/8/8/r7/4K3 w - - 0 1");
        assertFalse(hasMove(g, "e1e2"));
        assertTrue(hasMove(g, "e1d1") || hasMove(g, "e1f1"));
    }

    // ---- end of the game ----

    @Test
    void foolsMateIsCheckmate() {
        ChessGame g = new ChessGame();
        play(g, "f2f3", "e7e5", "g2g4", "d8h4");
        assertTrue(g.isOver());
        assertTrue(g.result().startsWith("Checkmate - Black"));
        assertEquals(-1, g.winner());
        assertNotNull(g.play("a2a3")); // nothing can be played afterwards
    }

    @Test
    void stalemateIsADraw() {
        ChessGame g = ChessGame.fromFen("7k/8/6K1/8/8/8/8/5Q2 w - - 0 1");
        play(g, "f1f7");
        assertTrue(g.isOver());
        assertTrue(g.result().startsWith("Stalemate"));
        assertEquals(0, g.winner());
    }

    @Test
    void insufficientMaterialIsADraw() {
        ChessGame g = ChessGame.fromFen("8/8/8/4k3/8/8/3K4/6N1 w - - 0 1");
        play(g, "g1f3");
        assertTrue(g.isOver());
        assertTrue(g.result().contains("insufficient"));
    }

    @Test
    void fiftyMoveRule() {
        ChessGame g = ChessGame.fromFen("4k3/8/8/8/8/8/4K3/R7 w - - 99 80");
        play(g, "a1a2");
        assertTrue(g.isOver());
        assertTrue(g.result().contains("fifty-move"));
    }

    @Test
    void threefoldRepetition() {
        ChessGame g = new ChessGame();
        play(g, "g1f3", "g8f6", "f3g1", "f6g8", "g1f3", "g8f6", "f3g1");
        assertFalse(g.isOver());
        play(g, "f6g8"); // the start position for the third time
        assertTrue(g.isOver());
        assertTrue(g.result().contains("threefold"));
    }

    @Test
    void repetitionIgnoresAnEnPassantSquareThatCannotBeUsed() {
        // After 1.e4 the en passant square is set, but black has no pawn that could capture there.
        // The same position reached later without the double step is therefore the SAME position.
        ChessGame g = new ChessGame();
        play(g, "e2e4", "g8f6", "b1c3", "f6g8", "c3b1", "g8f6", "b1c3", "f6g8");
        assertFalse(g.isOver());
        play(g, "c3b1"); // third time black faces this position
        assertTrue(g.isOver(), "third occurrence should end the game");
        assertTrue(g.result().contains("threefold"));
    }

    @Test
    void resignationAndAgreedDraw() {
        ChessGame a = new ChessGame();
        a.resign(true);
        assertEquals(-1, a.winner());
        ChessGame b = new ChessGame();
        b.resign(false);
        assertEquals(1, b.winner());
        ChessGame c = new ChessGame();
        c.agreeDraw();
        assertTrue(c.isOver());
        assertEquals(0, c.winner());
    }

    // ---- bookkeeping ----

    @Test
    void lastMoveIsTracked() {
        ChessGame g = new ChessGame();
        assertEquals(-1, g.toBoard().lastFrom);
        play(g, "e2e4");
        assertEquals(12, g.toBoard().lastFrom);
        assertEquals(28, g.toBoard().lastTo);
    }

    @Test
    void trustedMovesGiveTheSamePositionAsPlayedMoves() {
        String[] moves = {"e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "g8f6", "e1g1", "f6e4", "d2d4", "e5d4", "f1e1", "d7d5", "c4d5", "d8d5"};
        ChessGame played = new ChessGame(), trusted = new ChessGame();
        for (String m : moves) {
            assertNull(played.play(m));
            trusted.applyTrusted(m);
        }
        assertEquals(played.toFen(), trusted.toFen());
    }

    @Test
    void fenRoundTrip() {
        assertEquals(ChessGame.START_FEN, new ChessGame().toFen());
        ChessGame g = new ChessGame();
        play(g, "e2e4");
        assertEquals("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1", g.toFen());
        play(g, "c7c5", "g1f3");
        assertEquals("rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2", g.toFen());
        assertEquals(g.perft(2), ChessGame.fromFen(g.toFen()).perft(2));
    }

    @Test
    void legalMovesListIsConsistentWithPerft() {
        List<ChessGame.Move> moves = new ChessGame().legalMoves();
        assertEquals(20, moves.size());
    }
}
