package dev.lichesschess;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogSettingsTest {
    @TempDir
    Path dir;

    @Test
    void isOffByDefaultAndRemembersTheChoice() {
        Path file = dir.resolve("log.txt");
        UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();
        LogSettings settings = new LogSettings();
        settings.load(file);
        assertFalse(settings.isEnabled(alice));

        settings.set(alice, true);
        assertTrue(settings.isEnabled(alice));
        assertFalse(settings.isEnabled(bob));

        LogSettings restarted = new LogSettings();
        restarted.load(file);
        assertTrue(restarted.isEnabled(alice));

        restarted.set(alice, false);
        LogSettings again = new LogSettings();
        again.load(file);
        assertFalse(again.isEnabled(alice));
    }

    @Test
    void ignoresBrokenLines() throws Exception {
        Path file = dir.resolve("log.txt");
        UUID alice = UUID.randomUUID();
        Files.writeString(file, "nonsense\n" + alice + "\n\n");
        LogSettings settings = new LogSettings();
        settings.load(file);
        assertTrue(settings.isEnabled(alice));
    }
}
