package dev.lichesschess;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> server: the Lichess token obtained by "Log in with Lichess". Never printed anywhere. */
public record LichessTokenPayload(String token) implements CustomPacketPayload {
    public static final Type<LichessTokenPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(LichessChessMod.MOD_ID, "lichess_token"));

    public static final StreamCodec<FriendlyByteBuf, LichessTokenPayload> CODEC = StreamCodec.of(
        (buf, p) -> buf.writeUtf(p.token(), 256),
        buf -> new LichessTokenPayload(buf.readUtf(256)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    @Override
    public String toString() {
        return "LichessTokenPayload[hidden]"; // keep the token out of logs
    }
}
