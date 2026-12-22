package dev.lichesschess;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.Random;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AvatarTest {
    @TempDir
    Path dir;

    private static BufferedImage noise(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Random rnd = new Random(1);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, rnd.nextInt(0xFFFFFF));
        return img;
    }

    @Test
    void photoIsCroppedAndScaledTo64() throws Exception {
        byte[] png = AvatarImage.toAvatarPng(noise(300, 200));
        BufferedImage back = ImageIO.read(new ByteArrayInputStream(png));
        assertEquals(64, back.getWidth());
        assertEquals(64, back.getHeight());
        assertTrue(AvatarStore.validPng64(png));
    }

    @Test
    void smallPicturesAreScaledUp() throws Exception {
        assertTrue(AvatarStore.validPng64(AvatarImage.toAvatarPng(noise(30, 50))));
    }

    @Test
    void serverCheckRejectsWrongSizesAndGarbage() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB), "png", out);
        assertFalse(AvatarStore.validPng64(out.toByteArray()));
        assertFalse(AvatarStore.validPng64(new byte[100]));
        assertFalse(AvatarStore.validPng64(null));
    }

    @Test
    void storeSavesLoadsAndDeletes() throws Exception {
        AvatarStore store = new AvatarStore();
        store.init(dir.resolve("avatars"));
        UUID id = UUID.randomUUID();
        byte[] png = AvatarImage.toAvatarPng(noise(80, 80));
        assertNull(store.load(id));
        assertTrue(store.save(id, png));
        assertArrayEquals(png, store.load(id));
        store.delete(id);
        assertNull(store.load(id));
    }
}
