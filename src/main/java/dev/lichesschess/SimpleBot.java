package dev.lichesschess;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A small built-in engine (alpha-beta search with material and piece-square evaluation).
 * No external files needed. Roughly club level at the top setting.
 */
public class SimpleBot implements ChessBot {
    private static final int INF = 1_000_000;
    private static final int MATE = 100_000;
    private static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0}; // p n b r q k

    //                                        L1  L2  L3  L4  L5  L6  L7  L8
    private static final int[] DEPTH = {1, 1, 2, 3, 3, 4, 4, 5};
    private static final int[] NOISE = {500, 150, 70, 30, 10, 0, 0, 0}; // random score noise at the root (centipawns)
    private static final long[] MILLIS = {50, 100, 300, 500, 800, 1500, 2500, 3500};

    private static final int[][] PST = new int[7][];

    static {
        PST[1] = new int[]{
            0, 0, 0, 0, 0, 0, 0, 0,
            50, 50, 50, 50, 50, 50, 50, 50,
            10, 10, 20, 30, 30, 20, 10, 10,
            5, 5, 10, 25, 25, 10, 5, 5,
            0, 0, 0, 20, 20, 0, 0, 0,
            5, -5, -10, 0, 0, -10, -5, 5,
            5, 10, 10, -20, -20, 10, 10, 5,
            0, 0, 0, 0, 0, 0, 0, 0};
        PST[2] = new int[]{
            -50, -40, -30, -30, -30, -30, -40, -50,
            -40, -20, 0, 0, 0, 0, -20, -40,
            -30, 0, 10, 15, 15, 10, 0, -30,
            -30, 5, 15, 20, 20, 15, 5, -30,
            -30, 0, 15, 20, 20, 15, 0, -30,
            -30, 5, 10, 15, 15, 10, 5, -30,
            -40, -20, 0, 5, 5, 0, -20, -40,
            -50, -40, -30, -30, -30, -30, -40, -50};
        PST[3] = new int[]{
            -20, -10, -10, -10, -10, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 10, 10, 5, 0, -10,
            -10, 5, 5, 10, 10, 5, 5, -10,
            -10, 0, 10, 10, 10, 10, 0, -10,
            -10, 10, 10, 10, 10, 10, 10, -10,
            -10, 5, 0, 0, 0, 0, 5, -10,
            -20, -10, -10, -10, -10, -10, -10, -20};
        PST[4] = new int[]{
            0, 0, 0, 0, 0, 0, 0, 0,
            5, 10, 10, 10, 10, 10, 10, 5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            0, 0, 0, 5, 5, 0, 0, 0};
        PST[5] = new int[]{
            -20, -10, -10, -5, -5, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 5, 5, 5, 0, -10,
            -5, 0, 5, 5, 5, 5, 0, -5,
            0, 0, 5, 5, 5, 5, 0, -5,
            -10, 5, 5, 5, 5, 5, 0, -10,
            -10, 0, 5, 0, 0, 0, 0, -10,
            -20, -10, -10, -5, -5, -10, -10, -20};
        PST[6] = new int[]{
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -20, -30, -30, -40, -40, -30, -30, -20,
            -10, -20, -20, -20, -20, -20, -20, -10,
            20, 20, 0, 0, 0, 0, 20, 20,
            20, 30, 10, 0, 0, 10, 30, 20};
    }

    private final Random random = new Random();
    private long deadline;
    private boolean timeUp;

    @Override
    public String name() {
        return "Built-in bot";
    }

    @Override
    public void close() {
    }

    /** Static evaluation in centipawns from the point of view of the side to move. */
    public static int evaluate(ChessGame pos) {
        int score = 0;
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                char c = pos.pieceAt(f, r);
                if (c == ' ') continue;
                int type = "pnbrqk".indexOf(Character.toLowerCase(c)) + 1;
                boolean white = Character.isUpperCase(c);
                int pst = PST[type][white ? (7 - r) * 8 + f : r * 8 + f];
                int v = VALUE[type] + pst;
                score += white ? v : -v;
            }
        }
        return pos.whiteToMove() ? score : -score;
    }

    @Override
    public synchronized String bestMove(ChessGame pos, int level) {
        List<ChessGame.Move> moves = pos.legalMoves();
        if (moves.isEmpty()) return null;
        level = Math.max(1, Math.min(8, level));
        if (level == 1) return moves.get(random.nextInt(moves.size())).uci(); // weakest: plays at random

        int maxDepth = DEPTH[level - 1];
        int noise = NOISE[level - 1];
        deadline = System.currentTimeMillis() + MILLIS[level - 1];
        order(pos, moves);
        ChessGame.Move best = moves.get(0);

        for (int depth = 1; depth <= maxDepth; depth++) {
            timeUp = false;
            ChessGame.Move iterBest = null;
            int iterScore = -INF;
            int alpha = -INF;
            for (ChessGame.Move m : moves) {
                ChessGame next = pos.after(m);
                int score;
                if (noise > 0) {
                    score = -negamax(next, depth - 1, -INF, INF, 1) + random.nextInt(noise * 2 + 1) - noise;
                } else {
                    score = -negamax(next, depth - 1, -INF, -alpha, 1);
                }
                if (timeUp) break;
                if (score > iterScore) {
                    iterScore = score;
                    iterBest = m;
                }
                if (noise == 0 && score > alpha) alpha = score;
            }
            if (timeUp || iterBest == null) break; // keep the result of the last finished depth
            best = iterBest;
            moves.remove(best);
            moves.add(0, best); // search the best move first next time
            if (iterScore > MATE - 100) break;      // found a forced mate
        }
        return best.uci();
    }

    private int negamax(ChessGame pos, int depth, int alpha, int beta, int ply) {
        if (System.currentTimeMillis() > deadline) {
            timeUp = true;
            return 0;
        }
        if (depth <= 0) return quiesce(pos, alpha, beta, 0, ply);
        List<ChessGame.Move> moves = pos.legalMoves();
        if (moves.isEmpty()) return pos.inCheck() ? -MATE + ply : 0;
        order(pos, moves);
        int best = -INF;
        for (ChessGame.Move m : moves) {
            int score = -negamax(pos.after(m), depth - 1, -beta, -alpha, ply + 1);
            if (timeUp) return 0;
            if (score > best) best = score;
            if (score > alpha) alpha = score;
            if (alpha >= beta) break;
        }
        return best;
    }

    /** Looks at captures only, so the search doesn't stop in the middle of an exchange. */
    private int quiesce(ChessGame pos, int alpha, int beta, int qdepth, int ply) {
        int stand = evaluate(pos);
        if (stand >= beta) return stand;
        if (stand > alpha) alpha = stand;
        if (qdepth >= 3) return stand;
        List<ChessGame.Move> moves = pos.legalMoves();
        if (moves.isEmpty()) return pos.inCheck() ? -MATE + ply : 0;
        List<ChessGame.Move> tactical = new ArrayList<>();
        for (ChessGame.Move m : moves) if (isTactical(pos, m)) tactical.add(m);
        order(pos, tactical);
        for (ChessGame.Move m : tactical) {
            int score = -quiesce(pos.after(m), -beta, -alpha, qdepth + 1, ply + 1);
            if (timeUp) return 0;
            if (score >= beta) return score;
            if (score > alpha) alpha = score;
        }
        return alpha;
    }

    private static boolean isTactical(ChessGame pos, ChessGame.Move m) {
        if (m.promo() != 0) return true;
        if (pos.pieceAt(m.tf(), m.tr()) != ' ') return true;
        char p = pos.pieceAt(m.ff(), m.fr());
        return Character.toLowerCase(p) == 'p' && m.ff() != m.tf(); // en passant
    }

    private static void order(ChessGame pos, List<ChessGame.Move> moves) {
        moves.sort((a, b) -> Integer.compare(orderScore(pos, b), orderScore(pos, a)));
    }

    private static int orderScore(ChessGame pos, ChessGame.Move m) {
        int score = 0;
        char victim = pos.pieceAt(m.tf(), m.tr());
        char mover = pos.pieceAt(m.ff(), m.fr());
        if (victim != ' ') {
            int v = VALUE["pnbrqk".indexOf(Character.toLowerCase(victim)) + 1];
            int a = VALUE["pnbrqk".indexOf(Character.toLowerCase(mover)) + 1];
            score += 10 * v - a + 1000; // most valuable victim, least valuable attacker
        }
        if (m.promo() != 0) score += 800;
        return score;
    }
}
