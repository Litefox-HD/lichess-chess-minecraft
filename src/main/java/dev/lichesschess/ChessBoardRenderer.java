package dev.lichesschess;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Draws the current position on top of the board block using the 3D piece models. */
public class ChessBoardRenderer implements BlockEntityRenderer<ChessBoardBlockEntity> {
    private static final float SCALE = 0.16f;        // pieces fit into a square of 1.75/16 blocks
    private static final double FRAME = 1.0 / 16.0;  // width of the wooden frame
    private static final double CELL = 1.75 / 16.0;  // width of one square
    private static final double TOP = 3.0 / 16.0;    // height of the board surface
    private static final ItemStack[] STACKS = new ItemStack[13];

    public ChessBoardRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static ItemStack stack(int code) {
        if (STACKS[code] == null) {
            STACKS[code] = new ItemStack(LichessChessMod.PIECE_ITEMS.get(ChessBoard.pieceKey(code)).get());
        }
        return STACKS[code];
    }

    @Override
    public void render(ChessBoardBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buffer,
                       int light, int overlay) {
        int[] squares = ClientBoardState.squares;
        ItemRenderer items = Minecraft.getInstance().getItemRenderer();
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                int code = squares[f + 8 * r];
                if (code <= 0) continue;
                ps.pushPose();
                // white is on the south side of the block, files run west -> east
                ps.translate(FRAME + (f + 0.5) * CELL, TOP + 0.5 * SCALE, 1.0 - (FRAME + (r + 0.5) * CELL));
                if (code > 6) ps.mulPose(Axis.YP.rotationDegrees(180)); // black faces white
                ps.scale(SCALE, SCALE, SCALE);
                items.renderStatic(stack(code), ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY,
                    ps, buffer, be.getLevel(), 0);
                ps.popPose();
            }
        }
    }
}
