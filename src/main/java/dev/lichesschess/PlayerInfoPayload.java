package dev.lichesschess;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Names and ratings shown in the GUI. oppUuid is the opponent's Minecraft UUID, or "" for Lichess opponents. */
public record PlayerInfoPayload(boolean present, String myName, String myRating,
                                String oppName, String oppRating, String oppUuid) implements CustomPacketPayload {
    public static final Type<PlayerInfoPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(LichessChessMod.MOD_ID, "player_info"));

    public static final StreamCodec<FriendlyByteBuf, PlayerInfoPayload> CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeBoolean(p.present());
            buf.writeUtf(p.myName());
            buf.writeUtf(p.myRating());
            buf.writeUtf(p.oppName());
            buf.writeUtf(p.oppRating());
            buf.writeUtf(p.oppUuid());
        },
        buf -> new PlayerInfoPayload(buf.readBoolean(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readUtf()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
