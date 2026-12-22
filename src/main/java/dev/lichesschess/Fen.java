package dev.lichesschess;

/** Reads and writes FEN strings. Invalid input is reported with an IllegalArgumentException that says what is wrong. */
final class Fen {
    private Fen() {
    }

    record Parsed(char[][] board, boolean whiteToMove, boolean castleWK, boolean castleWQ,
                  boolean castleBK, boolean castleBQ, int epFile, int halfmove, int fullmove) {
    }

    private static IllegalArgumentException bad(String why) {
        return new IllegalArgumentException("Invalid FEN: " + why);
    }

    static Parsed parse(String fen) {
        if (fen == null || fen.isBlank()) throw bad("it is empty");
        String[] parts = fen.trim().split("\\s+");
        if (parts.length < 2) throw bad("it needs at least the piece placement and the side to move");

        String[] rows = parts[0].split("/", -1);
        if (rows.length != 8) throw bad("expected 8 ranks but found " + rows.length);

        char[][] board = new char[8][8];
        int whiteKings = 0, blackKings = 0;
        for (int i = 0; i < 8; i++) {
            int r = 7 - i, f = 0;
            for (char c : rows[i].toCharArray()) {
                if (c >= '1' && c <= '8') {
                    for (int k = 0; k < c - '0'; k++) {
                        if (f >= 8) throw bad("rank " + (r + 1) + " has more than 8 squares");
                        board[r][f++] = ' ';
                    }
                } else if ("PNBRQKpnbrqk".indexOf(c) >= 0) {
                    if (f >= 8) throw bad("rank " + (r + 1) + " has more than 8 squares");
                    if (c == 'K') whiteKings++;
                    if (c == 'k') blackKings++;
                    board[r][f++] = c;
                } else {
                    throw bad("unknown piece '" + c + "' in rank " + (r + 1));
                }
            }
            if (f != 8) throw bad("rank " + (r + 1) + " has " + f + " squares instead of 8");
        }
        if (whiteKings != 1 || blackKings != 1) throw bad("each side needs exactly one king");

        boolean white;
        if (parts[1].equals("w")) white = true;
        else if (parts[1].equals("b")) white = false;
        else throw bad("the side to move must be 'w' or 'b', not '" + parts[1] + "'");

        String castling = parts.length > 2 ? parts[2] : "-";
        if (!castling.equals("-")) {
            for (int i = 0; i < castling.length(); i++) {
                char c = castling.charAt(i);
                if ("KQkq".indexOf(c) < 0 || castling.indexOf(c) != i) {
                    throw bad("bad castling rights '" + castling + "'");
                }
            }
        }

        int ep = -1;
        if (parts.length > 3 && !parts[3].equals("-")) {
            String sq = parts[3];
            if (sq.length() != 2 || sq.charAt(0) < 'a' || sq.charAt(0) > 'h' || (sq.charAt(1) != '3' && sq.charAt(1) != '6')) {
                throw bad("bad en passant square '" + sq + "'");
            }
            ep = sq.charAt(0) - 'a';
        }

        int half = parts.length > 4 ? number(parts[4], "halfmove clock") : 0;
        int full = parts.length > 5 ? number(parts[5], "move number") : 1;

        return new Parsed(board, white, castling.contains("K"), castling.contains("Q"),
            castling.contains("k"), castling.contains("q"), ep, half, full);
    }

    private static int number(String text, String what) {
        try {
            int n = Integer.parseInt(text);
            if (n < 0) throw bad("the " + what + " must not be negative");
            return n;
        } catch (NumberFormatException e) {
            throw bad("the " + what + " '" + text + "' is not a number");
        }
    }

    static String format(char[][] b, boolean white, boolean wK, boolean wQ, boolean bK, boolean bQ,
                         int epFile, int halfmove, int fullmove) {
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
        String cas = (wK ? "K" : "") + (wQ ? "Q" : "") + (bK ? "k" : "") + (bQ ? "q" : "");
        sb.append(cas.isEmpty() ? "-" : cas).append(' ');
        sb.append(epFile < 0 ? "-" : "" + (char) ('a' + epFile) + (white ? '6' : '3'));
        sb.append(' ').append(halfmove).append(' ').append(fullmove);
        return sb.toString();
    }
}
