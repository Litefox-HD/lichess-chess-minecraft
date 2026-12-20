package dev.lichesschess;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Talks to an external Stockfish (or any UCI engine) through the standard UCI protocol. */
public class StockfishBot implements ChessBot {
    private static final int[] SKILL = {0, 3, 6, 9, 12, 15, 18, 20};          // UCI "Skill Level" per bot level
    private static final int[] MOVE_MS = {50, 100, 150, 250, 400, 600, 900, 1500};
    private static final String EOF = "<<eof>>";

    private final Process process;
    private final BufferedWriter out;
    private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();

    public StockfishBot(String command) throws IOException, InterruptedException {
        process = new ProcessBuilder(command).redirectErrorStream(true).start();
        out = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) lines.add(line);
            } catch (IOException ignored) {
                // engine closed its output
            }
            lines.add(EOF);
        }, "stockfish-reader");
        reader.setDaemon(true);
        reader.start();
        try {
            send("uci");
            waitFor("uciok", 10_000);
            send("isready");
            waitFor("readyok", 10_000);
        } catch (IOException | InterruptedException e) {
            process.destroy();
            throw e;
        }
    }

    private void send(String command) throws IOException {
        out.write(command);
        out.write('\n');
        out.flush();
    }

    private String waitFor(String prefix, long timeoutMs) throws IOException, InterruptedException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (true) {
            long left = end - System.currentTimeMillis();
            String line = left > 0 ? lines.poll(left, TimeUnit.MILLISECONDS) : null;
            if (line == null) throw new IOException("the engine did not answer in time");
            if (line.equals(EOF)) throw new IOException("the engine exited");
            if (line.startsWith(prefix)) return line;
        }
    }

    @Override
    public synchronized String bestMove(ChessGame pos, int level) throws IOException, InterruptedException {
        int lv = Math.max(1, Math.min(8, level));
        send("setoption name Skill Level value " + SKILL[lv - 1]);
        send("isready");
        waitFor("readyok", 5_000);
        send("position fen " + pos.toFen());
        send("go movetime " + MOVE_MS[lv - 1]);
        String line = waitFor("bestmove", MOVE_MS[lv - 1] + 10_000L);
        String[] parts = line.split(" ");
        String move = parts.length > 1 ? parts[1] : null;
        return (move == null || move.equals("(none)")) ? null : move;
    }

    @Override
    public String name() {
        return "Stockfish";
    }

    @Override
    public void close() {
        try {
            send("quit");
        } catch (IOException ignored) {
            // already gone
        }
        process.destroy();
    }
}
