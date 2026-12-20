package dev.lichesschess;

/** The position the board blocks currently display (client side). Starts as the initial position. */
public class ClientBoardState {
    public static volatile int[] squares = new ChessBoard().toCodes();
}
