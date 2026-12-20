package dev.lichesschess;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Server -> client: the profile picture of a player. An empty array means "no picture". */
public record AvatarPayload(UUID owner, byte[] png) implements CustomPacketPayload {
    public static final Type<AvatarPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(LichessChessMod.MOD_ID, "avatar"));

    public static final StreamCodec<FriendlyByteBuf, AvatarPayload> CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeUUID(p.owner());
            buf.writeByteArray(p.png());
        },
        buf -> new AvatarPayload(buf.readUUID(), buf.readByteArray(AvatarStore.MAX_BYTES)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
