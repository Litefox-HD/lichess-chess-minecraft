package dev.lichesschess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Which players want status messages about their games in the chat. Off by default, saved in the world folder. */
public class LogSettings {
    private final Set<UUID> enabled = new HashSet<>();
    private Path file;

    public void load(Path file) {
        this.file = file;
        enabled.clear();
        try {
            if (Files.exists(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    try {
                        enabled.add(UUID.fromString(line.trim()));
                    } catch (IllegalArgumentException ignored) {
                        // skip a broken line
                    }
                }
            }
        } catch (IOException ignored) {
            // unreadable: everything stays off
        }
    }

    public boolean isEnabled(UUID id) {
        return enabled.contains(id);
    }

    public void set(UUID id, boolean on) {
        boolean changed = on ? enabled.add(id) : enabled.remove(id);
        if (changed) save();
    }

    private void save() {
        if (file == null) return;
        List<String> lines = new ArrayList<>();
        for (UUID id : enabled) lines.add(id.toString());
        try {
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // not fatal: the setting just won't survive a restart
        }
    }
}
