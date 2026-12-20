package dev.lichesschess;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Sent from the server to all players whenever the position changes, so board blocks can show it. */
public record BoardStatePayload(int[] squares) implements CustomPacketPayload {
    public static final Type<BoardStatePayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(LichessChessMod.MOD_ID, "board_state"));

    public static final StreamCodec<FriendlyByteBuf, BoardStatePayload> CODEC = StreamCodec.of(
        (buf, payload) -> {
            for (int i = 0; i < 64; i++) buf.writeByte(payload.squares[i]);
        },
        buf -> {
            int[] s = new int[64];
            for (int i = 0; i < 64; i++) s[i] = buf.readByte();
            return new BoardStatePayload(s);
        });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
