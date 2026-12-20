package dev.lichesschess;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

/**
 * Slot-less menu: the server keeps the game state in a ContainerData which is synced to the client,
 * and the client sends clicks back as "menu button" ids (see LichessChessMod#onMenuButton).
 *
 * Data layout: 0..63 squares (file + 8*rank), 1..6 = white P N B R Q K, 7..12 = black p n b r q k, 0 = empty.
 */
public class ChessMenu extends AbstractContainerMenu {
    public static final int PHASE = 64;  // 0 not logged in, 1 idle (logged in), 2 my turn, 3 opponent's turn, 4 challenge waiting
    public static final int WHITE = 65;  // 1 = I am white (board orientation)
    public static final int SEL = 66;    // selected square index or -1
    public static final int PROMO = 67;  // 1 = promotion choice pending
    public static final int EVENT = 68;  // 0 none, 1 move rejected, 2 game over, 3 check
    public static final int LEGAL = 69;    // 69..72: bit mask (4 x 16 bit) of legal target squares of the selected piece
    public static final int CLOCK = 73;    // 1 = this game has a Lichess clock
    public static final int WTIME = 74;    // 74/75: white time in ms (high/low 16 bits)
    public static final int BTIME = 76;    // 76/77: black time in ms
    public static final int RUNNING = 78;  // 1 = clock is ticking
    public static final int DRAW = 79;     // 0 none, 1 opponent offers a draw, 2 I offered one
    public static final int LAST_FROM = 80; // square of the last move's start, or -1
    public static final int LAST_TO = 81;   // square of the last move's target, or -1
    public static final int DATA_SIZE = 82;

    private final ContainerData data;

    /** Client-side constructor. */
    public ChessMenu(int id, Inventory inv) {
        this(id, inv, new SimpleContainerData(DATA_SIZE));
    }

    public ChessMenu(int id, Inventory inv, ContainerData data) {
        super(LichessChessMod.CHESS_MENU.get(), id);
        checkContainerDataCount(data, DATA_SIZE);
        this.data = data;
        addDataSlots(data);
    }

    public int get(int index) {
        return data.get(index);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player instanceof ServerPlayer sp) {
            LichessChessMod.onMenuButton(sp, id);
        }
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }
}
