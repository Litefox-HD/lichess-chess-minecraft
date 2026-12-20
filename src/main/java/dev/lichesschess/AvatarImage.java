package dev.lichesschess;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Turns any image file into a centered, square 64x64 PNG. */
public final class AvatarImage {
    private AvatarImage() {
    }

    public static byte[] fromFile(Path path) throws IOException {
        System.setProperty("java.awt.headless", "true");
        if (Files.size(path) > 10_000_000) throw new IOException("the file is larger than 10 MB");
        BufferedImage src = ImageIO.read(path.toFile());
        if (src == null) throw new IOException("not a supported image (use PNG, JPG, GIF or BMP)");
        return toAvatarPng(src);
    }

    public static byte[] toAvatarPng(BufferedImage src) throws IOException {
        int side = Math.min(src.getWidth(), src.getHeight());
        BufferedImage square = src.getSubimage((src.getWidth() - side) / 2, (src.getHeight() - side) / 2, side, side);
        BufferedImage cur = scale(square, side); // copies into an ARGB image
        while (cur.getWidth() >= 2 * AvatarStore.SIZE) cur = scale(cur, cur.getWidth() / 2); // halve step by step: smoother
        if (cur.getWidth() != AvatarStore.SIZE) cur = scale(cur, AvatarStore.SIZE);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(cur, "png", out)) throw new IOException("could not encode the picture");
        byte[] bytes = out.toByteArray();
        if (bytes.length > AvatarStore.MAX_BYTES) throw new IOException("the picture is too detailed");
        return bytes;
    }

    private static BufferedImage scale(BufferedImage in, int size) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(in, 0, 0, size, size, null);
        g.dispose();
        return out;
    }
}
