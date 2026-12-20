package dev.lichesschess;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** No data of its own; exists so the board block can have a renderer for the pieces. */
public class ChessBoardBlockEntity extends BlockEntity {
    public ChessBoardBlockEntity(BlockPos pos, BlockState state) {
        super(LichessChessMod.BOARD_BE.get(), pos, state);
    }
}
