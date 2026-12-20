package dev.lichesschess;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> server: the player's new profile picture (64x64 PNG). */
public record UploadAvatarPayload(byte[] png) implements CustomPacketPayload {
    public static final Type<UploadAvatarPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(LichessChessMod.MOD_ID, "upload_avatar"));

    public static final StreamCodec<FriendlyByteBuf, UploadAvatarPayload> CODEC = StreamCodec.of(
        (buf, p) -> buf.writeByteArray(p.png()),
        buf -> new UploadAvatarPayload(buf.readByteArray(AvatarStore.MAX_BYTES)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
