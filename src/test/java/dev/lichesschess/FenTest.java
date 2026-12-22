package dev.lichesschess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FenTest {
    private static void assertRejected(String fen, String expectedPart) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> ChessGame.fromFen(fen),
            "should be rejected: " + fen);
        assertTrue(e.getMessage().startsWith("Invalid FEN"), e.getMessage());
        assertTrue(e.getMessage().contains(expectedPart), "message '" + e.getMessage() + "' should mention '" + expectedPart + "'");
    }

    @Test
    void rejectsEmptyInput() {
        assertRejected("", "empty");
        assertRejected("   ", "empty");
        assertRejected(null, "empty");
    }

    @Test
    void rejectsWrongNumberOfRanks() {
        assertRejected("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP w KQkq - 0 1", "8 ranks");
    }

    @Test
    void rejectsBadRanks() {
        assertRejected("rnbqkbnr/pppppppp/9/8/8/8/PPPPPPPP/RNBQKBNR w", "unknown piece");
        assertRejected("rnbqkbnr/ppppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w", "more than 8");
        assertRejected("rnbqkbn/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w", "7 squares");
        assertRejected("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNX w", "unknown piece 'X'");
    }

    @Test
    void rejectsMissingOrExtraKings() {
        assertRejected("rnbq1bnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", "king");
        assertRejected("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKKBNR w KQkq - 0 1", "king");
    }

    @Test
    void rejectsBadFields() {
        String board = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR";
        assertRejected(board, "side to move");
        assertRejected(board + " x KQkq - 0 1", "'w' or 'b'");
        assertRejected(board + " w KKQ - 0 1", "castling");
        assertRejected(board + " w KQkq e4 0 1", "en passant");
        assertRejected(board + " w KQkq - abc 1", "halfmove clock");
        assertRejected(board + " w KQkq - 0 -3", "move number");
    }

    @Test
    void acceptsShortenedFen() {
        ChessGame g = ChessGame.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w");
        assertEquals(20, g.legalMoves().size());
    }
}
