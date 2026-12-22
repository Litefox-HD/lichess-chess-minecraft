package dev.lichesschess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Talks to a real Stockfish. Skipped when none is installed. */
class StockfishBotTest {
    private static String findStockfish() {
        for (String candidate : new String[]{"/usr/games/stockfish", "/usr/bin/stockfish", "/usr/local/bin/stockfish"}) {
            if (Files.isExecutable(Path.of(candidate))) return candidate;
        }
        try {
            Process p = new ProcessBuilder("stockfish").start();
            p.destroy();
            return "stockfish";
        } catch (Exception e) {
            return null;
        }
    }

    @Test
    void speaksUci() throws Exception {
        String command = findStockfish();
        assumeTrue(command != null, "no Stockfish installed");
        ChessBot sf = new StockfishBot(command);
        try {
            assertEquals("a1a8", sf.bestMove(ChessGame.fromFen("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1"), 8));
            ChessGame g = new ChessGame();
            String move = sf.bestMove(g.snapshot(), 1);
            assertNotNull(move);
            assertNull(g.play(move));
        } finally {
            sf.close();
        }
    }
}
