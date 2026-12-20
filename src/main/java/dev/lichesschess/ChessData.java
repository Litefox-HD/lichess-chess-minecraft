package dev.lichesschess;

import net.minecraft.world.inventory.ContainerData;

/** Backing store for the values that are synced from the server to the open chess GUI. */
public class ChessData implements ContainerData {
    private final int[] values = new int[ChessMenu.DATA_SIZE];

    @Override
    public int get(int index) {
        return values[index];
    }

    @Override
    public void set(int index, int value) {
        values[index] = value;
    }

    @Override
    public int getCount() {
        return values.length;
    }
}
