package dev.lichesschess;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Profile pictures (64x64 PNG) stored in the world folder, one file per player. */
public class AvatarStore {
    public static final int SIZE = 64;
    public static final int MAX_BYTES = 30_000; // keeps the upload packet below the 32 KB limit

    private Path dir;

    public void init(Path dir) {
        this.dir = dir;
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {
            // saving will fail later and tell the player
        }
    }

    public byte[] load(UUID id) {
        if (dir == null) return null;
        Path f = dir.resolve(id + ".png");
        try {
            return Files.exists(f) ? Files.readAllBytes(f) : null;
        } catch (IOException e) {
            return null;
        }
    }

    public boolean save(UUID id, byte[] png) {
        if (dir == null) return false;
        try {
            Files.write(dir.resolve(id + ".png"), png);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public void delete(UUID id) {
        if (dir == null) return;
        try {
            Files.deleteIfExists(dir.resolve(id + ".png"));
        } catch (IOException ignored) {
            // nothing to do
        }
    }

    /** True if the bytes look like a PNG of exactly 64x64 pixels (checked from the header, no image decoding). */
    public static boolean validPng64(byte[] b) {
        if (b == null || b.length < 33 || b.length > MAX_BYTES) return false;
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        for (int i = 0; i < 8; i++) if (b[i] != sig[i]) return false;
        if (b[12] != 'I' || b[13] != 'H' || b[14] != 'D' || b[15] != 'R') return false;
        return readInt(b, 16) == SIZE && readInt(b, 20) == SIZE;
    }

    private static int readInt(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16) | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }
}
