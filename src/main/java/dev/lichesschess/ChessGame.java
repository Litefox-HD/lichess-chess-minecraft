package dev.lichesschess;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Complete chess rules for games between two Minecraft players: legal moves, castling, en passant,
 * promotion, check, checkmate, stalemate and the usual draws. Pure Java, no Minecraft classes.
 */
public final class ChessGame {
    public static final String START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

    public record Move(int ff, int fr, int tf, int tr, char promo) {
        public String uci() {
            String s = ChessBoard.square(ff, fr) + ChessBoard.square(tf, tr);
            return promo == 0 ? s : s + promo;
        }
    }

    private static final int[][] KNIGHT = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
    private static final int[][] KING = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
    private static final int[][] ORTHO = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] DIAG = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private final char[][] b = new char[8][8]; // [rank][file], uppercase = white
    private boolean white = true;
    private boolean cwK, cwQ, cbK, cbQ;        // castling rights
    private int ep = -1;                       // file of a pawn that just moved two squares, or -1
    private int half = 0;                      // halfmove clock for the fifty-move rule
    private int fullmove = 1;                  // move number, only needed for FEN output
    private final Map<String, Integer> seen = new HashMap<>();
    private Move last;                         // the move that was played last
    private String result;                     // null while the game is running

    public ChessGame() {
        loadFen(START_FEN);
    }

    public static ChessGame fromFen(String fen) {
        ChessGame g = new ChessGame();
        g.seen.clear();
        g.loadFen(fen);
        return g;
    }

    private ChessGame(ChessGame o) {
        for (int r = 0; r < 8; r++) b[r] = o.b[r].clone();
        white = o.white;
        cwK = o.cwK;
        cwQ = o.cwQ;
        cbK = o.cbK;
        cbQ = o.cbQ;
        ep = o.ep;
        half = o.half;
        fullmove = o.fullmove;
    }

    private ChessGame copy() {
        return new ChessGame(this);
    }

    private void loadFen(String fen) {
        String[] parts = fen.trim().split("\\s+");
        String[] rows = parts[0].split("/");
        for (int i = 0; i < 8; i++) {
            int r = 7 - i, f = 0;
            for (char c : rows[i].toCharArray()) {
                if (Character.isDigit(c)) {
                    for (int k = 0; k < c - '0'; k++) b[r][f++] = ' ';
                } else {
                    b[r][f++] = c;
                }
            }
        }
        white = parts[1].equals("w");
        String cas = parts.length > 2 ? parts[2] : "-";
        cwK = cas.contains("K");
        cwQ = cas.contains("Q");
        cbK = cas.contains("k");
        cbQ = cas.contains("q");
        ep = (parts.length > 3 && !parts[3].equals("-")) ? parts[3].charAt(0) - 'a' : -1;
        half = parts.length > 4 ? Integer.parseInt(parts[4]) : 0;
        fullmove = parts.length > 5 ? Integer.parseInt(parts[5]) : 1;
        result = null;
        seen.put(key(), 1);
    }

    // ---- queries ----

    public boolean whiteToMove() {
        return white;
    }

    public boolean isOver() {
        return result != null;
    }

    public String result() {
        return result;
    }

    public boolean inCheck() {
        return kingAttacked(white);
    }

    public ChessBoard toBoard() {
        ChessBoard cb = new ChessBoard();
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) cb.set(f, r, b[r][f]);
        cb.whiteToMove = white;
        if (last != null) {
            cb.lastFrom = last.ff() + 8 * last.fr();
            cb.lastTo = last.tf() + 8 * last.tr();
        }
        return cb;
    }

    public void resign(boolean whiteResigns) {
        result = (whiteResigns ? "White" : "Black") + " resigned - " + (whiteResigns ? "Black" : "White") + " wins.";
    }

    /** Plays a move such as e2e4 or e7e8q. Returns null on success, otherwise an error message. */
    public String play(String uci) {
        if (result != null) return "The game is over.";
        for (Move m : legalMoves()) {
            if (m.uci().equals(uci)) {
                applyUnchecked(m);
                evaluate();
                return null;
            }
        }
        return "Illegal move.";
    }

    /** Applies a move that Lichess already validated (no legality check, no game-end evaluation). */
    public void applyTrusted(String uci) {
        int ff = uci.charAt(0) - 'a', fr = uci.charAt(1) - '1';
        int tf = uci.charAt(2) - 'a', tr = uci.charAt(3) - '1';
        char promo = uci.length() > 4 ? Character.toLowerCase(uci.charAt(4)) : 0;
        applyUnchecked(new Move(ff, fr, tf, tr, promo));
    }

    /** A copy of the current position (without game history), e.g. to search on another thread. */
    public ChessGame snapshot() {
        return copy();
    }

    /** The position after playing a legal move, without touching this one. */
    public ChessGame after(Move m) {
        ChessGame c = copy();
        c.applyUnchecked(m);
        return c;
    }

    public char pieceAt(int file, int rank) {
        return b[rank][file];
    }

    /** Ends the game as a draw by agreement. */
    public void agreeDraw() {
        if (result == null) result = "Draw - agreed by both players.";
    }

    public String toFen() {
        StringBuilder sb = new StringBuilder();
        for (int r = 7; r >= 0; r--) {
            int empty = 0;
            for (int f = 0; f < 8; f++) {
                char c = b[r][f];
                if (c == ' ') {
                    empty++;
                } else {
                    if (empty > 0) {
                        sb.append(empty);
                        empty = 0;
                    }
                    sb.append(c);
                }
            }
            if (empty > 0) sb.append(empty);
            if (r > 0) sb.append('/');
        }
        sb.append(white ? " w " : " b ");
        String cas = (cwK ? "K" : "") + (cwQ ? "Q" : "") + (cbK ? "k" : "") + (cbQ ? "q" : "");
        sb.append(cas.isEmpty() ? "-" : cas).append(' ');
        sb.append(ep < 0 ? "-" : "" + (char) ('a' + ep) + (white ? '6' : '3'));
        sb.append(' ').append(half).append(' ').append(fullmove);
        return sb.toString();
    }

    /** 1 = white won, -1 = black won, 0 = draw or still running. */
    public int winner() {
        if (result == null) return 0;
        if (result.startsWith("Checkmate - White") || result.startsWith("Black resigned")) return 1;
        if (result.startsWith("Checkmate - Black") || result.startsWith("White resigned")) return -1;
        return 0;
    }

    public long perft(int depth) {
        if (depth == 0) return 1;
        List<Move> moves = legalMoves();
        if (depth == 1) return moves.size();
        long total = 0;
        for (Move m : moves) {
            ChessGame c = copy();
            c.applyUnchecked(m);
            total += c.perft(depth - 1);
        }
        return total;
    }

    // ---- move generation ----

    public List<Move> legalMoves() {
        List<Move> pseudo = new ArrayList<>();
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                char p = b[r][f];
                if (p == ' ' || Character.isUpperCase(p) != white) continue;
                gen(f, r, p, pseudo);
            }
        }
        List<Move> legal = new ArrayList<>();
        for (Move m : pseudo) {
            ChessGame c = copy();
            c.applyUnchecked(m);
            if (!c.kingAttacked(!c.white)) legal.add(m); // c.white is now the opponent
        }
        return legal;
    }

    private static boolean in(int f, int r) {
        return f >= 0 && f < 8 && r >= 0 && r < 8;
    }

    private boolean enemy(char t) {
        return t != ' ' && Character.isUpperCase(t) != white;
    }

    private void gen(int f, int r, char p, List<Move> out) {
        switch (Character.toLowerCase(p)) {
            case 'p' -> genPawn(f, r, out);
            case 'n' -> jumps(f, r, KNIGHT, out);
            case 'k' -> {
                jumps(f, r, KING, out);
                genCastling(f, r, out);
            }
            case 'b' -> slide(f, r, DIAG, out);
            case 'r' -> slide(f, r, ORTHO, out);
            case 'q' -> {
                slide(f, r, DIAG, out);
                slide(f, r, ORTHO, out);
            }
            default -> {
            }
        }
    }

    private void jumps(int f, int r, int[][] deltas, List<Move> out) {
        for (int[] d : deltas) {
            int nf = f + d[0], nr = r + d[1];
            if (!in(nf, nr)) continue;
            char t = b[nr][nf];
            if (t == ' ' || enemy(t)) out.add(new Move(f, r, nf, nr, (char) 0));
        }
    }

    private void slide(int f, int r, int[][] dirs, List<Move> out) {
        for (int[] d : dirs) {
            int nf = f + d[0], nr = r + d[1];
            while (in(nf, nr)) {
                char t = b[nr][nf];
                if (t == ' ') {
                    out.add(new Move(f, r, nf, nr, (char) 0));
                } else {
                    if (enemy(t)) out.add(new Move(f, r, nf, nr, (char) 0));
                    break;
                }
                nf += d[0];
                nr += d[1];
            }
        }
    }

    private void genPawn(int f, int r, List<Move> out) {
        int dir = white ? 1 : -1;
        int start = white ? 1 : 6;
        int last = white ? 7 : 0;
        int nr = r + dir;
        if (!in(f, nr)) return;
        if (b[nr][f] == ' ') {
            addPawn(f, r, f, nr, last, out);
            if (r == start && b[r + 2 * dir][f] == ' ') out.add(new Move(f, r, f, r + 2 * dir, (char) 0));
        }
        for (int df = -1; df <= 1; df += 2) {
            int nf = f + df;
            if (!in(nf, nr)) continue;
            char t = b[nr][nf];
            if (t != ' ' && enemy(t)) {
                addPawn(f, r, nf, nr, last, out);
            } else if (t == ' ' && ep == nf && r == (white ? 4 : 3)) {
                out.add(new Move(f, r, nf, nr, (char) 0)); // en passant
            }
        }
    }

    private void addPawn(int f, int r, int nf, int nr, int last, List<Move> out) {
        if (nr == last) {
            for (char promo : new char[]{'q', 'r', 'b', 'n'}) out.add(new Move(f, r, nf, nr, promo));
        } else {
            out.add(new Move(f, r, nf, nr, (char) 0));
        }
    }

    private void genCastling(int f, int r, List<Move> out) {
        if (f != 4) return;
        if (white && r == 0) {
            if (cwK && b[0][7] == 'R' && b[0][5] == ' ' && b[0][6] == ' '
                && !attackedBy(4, 0, false) && !attackedBy(5, 0, false)) out.add(new Move(4, 0, 6, 0, (char) 0));
            if (cwQ && b[0][0] == 'R' && b[0][1] == ' ' && b[0][2] == ' ' && b[0][3] == ' '
                && !attackedBy(4, 0, false) && !attackedBy(3, 0, false)) out.add(new Move(4, 0, 2, 0, (char) 0));
        } else if (!white && r == 7) {
            if (cbK && b[7][7] == 'r' && b[7][5] == ' ' && b[7][6] == ' '
                && !attackedBy(4, 7, true) && !attackedBy(5, 7, true)) out.add(new Move(4, 7, 6, 7, (char) 0));
            if (cbQ && b[7][0] == 'r' && b[7][1] == ' ' && b[7][2] == ' ' && b[7][3] == ' '
                && !attackedBy(4, 7, true) && !attackedBy(3, 7, true)) out.add(new Move(4, 7, 2, 7, (char) 0));
        }
    }

    // ---- attacks ----

    private boolean kingAttacked(boolean kingIsWhite) {
        char king = kingIsWhite ? 'K' : 'k';
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                if (b[r][f] == king) return attackedBy(f, r, !kingIsWhite);
            }
        }
        return false;
    }

    private boolean attackedBy(int f, int r, boolean byWhite) {
        int pr = byWhite ? r - 1 : r + 1;
        char pawn = byWhite ? 'P' : 'p';
        for (int df = -1; df <= 1; df += 2) {
            int pf = f + df;
            if (in(pf, pr) && b[pr][pf] == pawn) return true;
        }
        char knight = byWhite ? 'N' : 'n';
        for (int[] d : KNIGHT) {
            int nf = f + d[0], nr = r + d[1];
            if (in(nf, nr) && b[nr][nf] == knight) return true;
        }
        char king = byWhite ? 'K' : 'k';
        for (int[] d : KING) {
            int nf = f + d[0], nr = r + d[1];
            if (in(nf, nr) && b[nr][nf] == king) return true;
        }
        char rook = byWhite ? 'R' : 'r', bishop = byWhite ? 'B' : 'b', queen = byWhite ? 'Q' : 'q';
        for (int[] d : ORTHO) {
            int nf = f + d[0], nr = r + d[1];
            while (in(nf, nr)) {
                char t = b[nr][nf];
                if (t != ' ') {
                    if (t == rook || t == queen) return true;
                    break;
                }
                nf += d[0];
                nr += d[1];
            }
        }
        for (int[] d : DIAG) {
            int nf = f + d[0], nr = r + d[1];
            while (in(nf, nr)) {
                char t = b[nr][nf];
                if (t != ' ') {
                    if (t == bishop || t == queen) return true;
                    break;
                }
                nf += d[0];
                nr += d[1];
            }
        }
        return false;
    }

    // ---- applying moves ----

    private void applyUnchecked(Move m) {
        last = m;
        char p = b[m.fr()][m.ff()];
        char target = b[m.tr()][m.tf()];
        boolean pawn = Character.toLowerCase(p) == 'p';

        half = (pawn || target != ' ') ? 0 : half + 1;
        if (!white) fullmove++;

        if (pawn && m.ff() != m.tf() && target == ' ') b[m.fr()][m.tf()] = ' '; // en passant capture

        if (Character.toLowerCase(p) == 'k' && Math.abs(m.tf() - m.ff()) == 2) { // castling: move the rook too
            int rookFrom = m.tf() > m.ff() ? 7 : 0;
            int rookTo = m.tf() > m.ff() ? 5 : 3;
            b[m.fr()][rookTo] = b[m.fr()][rookFrom];
            b[m.fr()][rookFrom] = ' ';
        }

        b[m.tr()][m.tf()] = p;
        b[m.fr()][m.ff()] = ' ';
        if (m.promo() != 0) {
            b[m.tr()][m.tf()] = Character.isUpperCase(p) ? Character.toUpperCase(m.promo()) : Character.toLowerCase(m.promo());
        }

        ep = (pawn && Math.abs(m.tr() - m.fr()) == 2) ? m.ff() : -1;

        if (p == 'K') { cwK = false; cwQ = false; }
        if (p == 'k') { cbK = false; cbQ = false; }
        if ((m.ff() == 0 && m.fr() == 0) || (m.tf() == 0 && m.tr() == 0)) cwQ = false;
        if ((m.ff() == 7 && m.fr() == 0) || (m.tf() == 7 && m.tr() == 0)) cwK = false;
        if ((m.ff() == 0 && m.fr() == 7) || (m.tf() == 0 && m.tr() == 7)) cbQ = false;
        if ((m.ff() == 7 && m.fr() == 7) || (m.tf() == 7 && m.tr() == 7)) cbK = false;

        white = !white;
    }

    // ---- game end ----

    private String key() {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) sb.append(b[r][f]);
        sb.append(white ? 'w' : 'b').append(cwK).append(cwQ).append(cbK).append(cbQ).append(ep);
        return sb.toString();
    }

    private void evaluate() {
        int n = seen.merge(key(), 1, Integer::sum);
        boolean noMoves = legalMoves().isEmpty();
        if (noMoves) {
            result = inCheck() ? "Checkmate - " + (white ? "Black" : "White") + " wins." : "Stalemate - draw.";
        } else if (insufficientMaterial()) {
            result = "Draw - insufficient material.";
        } else if (half >= 100) {
            result = "Draw - fifty-move rule.";
        } else if (n >= 3) {
            result = "Draw - threefold repetition.";
        }
    }

    private boolean insufficientMaterial() {
        int knights = 0;
        int lightBishops = 0, darkBishops = 0;
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                char p = Character.toLowerCase(b[r][f]);
                if (p == ' ' || p == 'k') continue;
                if (p == 'n') knights++;
                else if (p == 'b') {
                    if ((f + r) % 2 == 0) darkBishops++;
                    else lightBishops++;
                } else {
                    return false; // pawn, rook or queen
                }
            }
        }
        int bishops = lightBishops + darkBishops;
        if (knights == 0 && (lightBishops == 0 || darkBishops == 0)) return true; // K, K+B(s) on one colour
        return knights == 1 && bishops == 0;
    }
}
