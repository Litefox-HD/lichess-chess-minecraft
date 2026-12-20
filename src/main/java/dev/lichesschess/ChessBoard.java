package dev.lichesschess;

/** Simple board model for display only. Lichess validates all moves, so no legality checks here. */
public class ChessBoard {
    private final char[][] b = new char[8][8]; // [rank][file]; uppercase = white, lowercase = black, ' ' = empty

    public ChessBoard() {
        String back = "RNBQKBNR";
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) b[r][f] = ' ';
        for (int f = 0; f < 8; f++) {
            b[0][f] = back.charAt(f);
            b[1][f] = 'P';
            b[6][f] = 'p';
            b[7][f] = Character.toLowerCase(back.charAt(f));
        }
    }

    public boolean whiteToMove = true;
    public int lastFrom = -1, lastTo = -1; // squares (file + 8*rank) of the last move, -1 = none

    private static final String[] NAMES = {"pawn", "knight", "bishop", "rook", "queen", "king"};

    /** 0 = empty, 1..6 = white P N B R Q K, 7..12 = black p n b r q k. */
    public static int code(char c) {
        if (c == ' ') return 0;
        int i = "PNBRQK".indexOf(Character.toUpperCase(c)) + 1;
        return Character.isUpperCase(c) ? i : i + 6;
    }

    /** e.g. 5 -> "white_queen", 7 -> "black_pawn" */
    public static String pieceKey(int code) {
        return (code <= 6 ? "white_" : "black_") + NAMES[(code - 1) % 6];
    }

    /** All 64 squares as codes, index = file + 8 * rank. */
    public int[] toCodes() {
        int[] a = new int[64];
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) a[f + 8 * r] = code(b[r][f]);
        return a;
    }

    public static String square(int file, int rank) {
        return "" + (char) ('a' + file) + (char) ('1' + rank);
    }

    public void set(int file, int rank, char piece) {
        b[rank][file] = piece;
    }

    public char get(int file, int rank) {
        return b[rank][file];
    }

    /** Applies a UCI move such as e2e4, e1g1 (castling) or e7e8q (promotion). */
    public void applyUci(String m) {
        int ff = m.charAt(0) - 'a', fr = m.charAt(1) - '1';
        int tf = m.charAt(2) - 'a', tr = m.charAt(3) - '1';
        char p = b[fr][ff];
        char lower = Character.toLowerCase(p);

        // en passant: pawn moves diagonally onto an empty square
        if (lower == 'p' && ff != tf && b[tr][tf] == ' ') b[fr][tf] = ' ';

        // castling: king moves two files, move the rook too
        if (lower == 'k' && Math.abs(tf - ff) == 2) {
            int rookFrom = tf > ff ? 7 : 0;
            int rookTo = tf > ff ? 5 : 3;
            b[fr][rookTo] = b[fr][rookFrom];
            b[fr][rookFrom] = ' ';
        }

        b[tr][tf] = p;
        b[fr][ff] = ' ';

        if (m.length() > 4) {
            char promo = m.charAt(4);
            b[tr][tf] = Character.isUpperCase(p) ? Character.toUpperCase(promo) : Character.toLowerCase(promo);
        }
    }
}
