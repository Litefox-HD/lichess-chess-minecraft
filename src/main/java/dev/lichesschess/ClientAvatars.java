package dev.lichesschess;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Profile pictures received from the server, turned into textures the GUI can draw. Client only. */
public class ClientAvatars {
    private static final Map<UUID, ResourceLocation> TEXTURES = new HashMap<>();
    private static int counter;

    public static ResourceLocation get(UUID id) {
        return TEXTURES.get(id);
    }

    public static void accept(AvatarPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ResourceLocation old = TEXTURES.remove(payload.owner());
        if (old != null) mc.getTextureManager().release(old);
        if (payload.png().length == 0) return; // picture was removed
        try (ByteArrayInputStream in = new ByteArrayInputStream(payload.png())) {
            NativeImage image = NativeImage.read(in);
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(LichessChessMod.MOD_ID,
                "avatar/" + payload.owner() + "/" + (counter++));
            DynamicTexture texture = new DynamicTexture(image);
            texture.setFilter(true, false); // smooth when scaled down
            mc.getTextureManager().register(loc, texture);
            TEXTURES.put(payload.owner(), loc);
        } catch (IOException | RuntimeException e) {
            // unreadable picture: the GUI falls back to the skin
        }
    }
}
