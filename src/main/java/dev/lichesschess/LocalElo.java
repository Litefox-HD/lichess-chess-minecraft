package dev.lichesschess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Elo ratings for games between players on this server (start 1200, K = 32, never below 100).
 * A win raises the rating, a loss lowers it. Stored as plain text in the world folder.
 */
public class LocalElo {
    public static final int START = 1200;
    public static final int FLOOR = 100;
    private static final double K = 32;

    public static class Entry {
        public String name = "";
        public int rating = START;
        public int wins, losses, draws;

        public int games() {
            return wins + losses + draws;
        }
    }

    private final Map<UUID, Entry> entries = new HashMap<>();
    private Path file;

    /** Loads the ratings. If the file doesn't exist yet, ratings from the older JSON file are imported. */
    public void load(Path file, Path legacyJson) {
        this.file = file;
        entries.clear();
        try {
            if (Files.exists(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String[] p = line.split(";", 6);
                    if (p.length < 5) continue;
                    try {
                        Entry e = new Entry();
                        e.rating = Integer.parseInt(p[1].trim());
                        e.wins = Integer.parseInt(p[2].trim());
                        e.losses = Integer.parseInt(p[3].trim());
                        e.draws = Integer.parseInt(p[4].trim());
                        e.name = p.length > 5 ? p[5] : "";
                        entries.put(UUID.fromString(p[0].trim()), e);
                    } catch (IllegalArgumentException ignored) {
                        // skip a broken line
                    }
                }
            } else if (legacyJson != null && Files.exists(legacyJson)) {
                Matcher m = Pattern.compile("\"([0-9a-fA-F-]{36})\"\\s*:\\s*(\\d+)")
                    .matcher(Files.readString(legacyJson, StandardCharsets.UTF_8));
                while (m.find()) {
                    Entry e = new Entry();
                    e.rating = Integer.parseInt(m.group(2));
                    entries.put(UUID.fromString(m.group(1)), e);
                }
                save();
            }
        } catch (IOException ignored) {
            // unreadable: start fresh
        }
    }

    public int get(UUID id) {
        Entry e = entries.get(id);
        return e == null ? START : e.rating;
    }

    /** The record of a player, or null if they never played a ranked game. */
    public Entry entry(UUID id) {
        return entries.get(id);
    }

    /** Best players first. */
    public List<Entry> top(int n) {
        List<Entry> all = new ArrayList<>(entries.values());
        all.removeIf(e -> e.games() == 0);
        all.sort(Comparator.comparingInt((Entry e) -> e.rating).reversed().thenComparingInt(e -> -e.games()));
        return all.subList(0, Math.min(n, all.size()));
    }

    /** whiteScore: 1 = white won, 0 = black won, 0.5 = draw. Returns {new white rating, new black rating}. */
    public int[] update(UUID white, String whiteName, UUID black, String blackName, double whiteScore) {
        Entry w = entries.computeIfAbsent(white, k -> new Entry());
        Entry b = entries.computeIfAbsent(black, k -> new Entry());
        w.name = whiteName;
        b.name = blackName;

        double expectedWhite = 1.0 / (1.0 + Math.pow(10, (b.rating - w.rating) / 400.0));
        int nw = (int) Math.round(w.rating + K * (whiteScore - expectedWhite));
        int nb = (int) Math.round(b.rating + K * ((1 - whiteScore) - (1 - expectedWhite)));
        w.rating = Math.max(FLOOR, nw);
        b.rating = Math.max(FLOOR, nb);

        if (whiteScore >= 1.0) {
            w.wins++;
            b.losses++;
        } else if (whiteScore <= 0.0) {
            w.losses++;
            b.wins++;
        } else {
            w.draws++;
            b.draws++;
        }
        save();
        return new int[]{w.rating, b.rating};
    }

    private void save() {
        if (file == null) return;
        List<String> lines = new ArrayList<>();
        for (Map.Entry<UUID, Entry> e : entries.entrySet()) {
            Entry v = e.getValue();
            String name = v.name.replace(';', ' ').replace('\n', ' ').replace('\r', ' ');
            lines.add(e.getKey() + ";" + v.rating + ";" + v.wins + ";" + v.losses + ";" + v.draws + ";" + name);
        }
        try {
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // not fatal
        }
    }
}
