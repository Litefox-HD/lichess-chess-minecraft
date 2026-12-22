package dev.lichesschess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalEloTest {
    @TempDir
    Path dir;

    private final UUID alice = UUID.randomUUID(), bob = UUID.randomUUID(), cara = UUID.randomUUID();

    @Test
    void winnerGainsAndLoserLoses() {
        LocalElo elo = new LocalElo();
        elo.load(dir.resolve("r.txt"), null);
        assertEquals(1200, elo.get(alice));
        int[] r = elo.update(alice, "Alice", bob, "Bob", 1.0);
        assertEquals(1216, r[0]);
        assertEquals(1184, r[1]);
        assertEquals(1, elo.entry(alice).wins);
        assertEquals(1, elo.entry(bob).losses);
    }

    @Test
    void drawMovesTheRatingsTowardsEachOther() {
        LocalElo elo = new LocalElo();
        elo.load(dir.resolve("r.txt"), null);
        elo.update(alice, "Alice", bob, "Bob", 1.0);
        int[] r = elo.update(alice, "Alice", bob, "Bob", 0.5);
        assertTrue(r[0] < 1216 && r[1] > 1184);
        assertEquals(1, elo.entry(alice).draws);
    }

    @Test
    void beatingAStrongerPlayerPaysMore() {
        LocalElo elo = new LocalElo();
        elo.load(dir.resolve("r.txt"), null);
        elo.update(alice, "Alice", bob, "Bob", 1.0);
        int before = elo.get(cara);
        elo.update(cara, "Cara", alice, "Alice", 1.0);
        assertTrue(elo.get(cara) - before > 16);
    }

    @Test
    void ratingsSurviveARestart() {
        Path file = dir.resolve("r.txt");
        LocalElo elo = new LocalElo();
        elo.load(file, null);
        elo.update(alice, "Alice", bob, "Bob", 1.0);
        LocalElo again = new LocalElo();
        again.load(file, null);
        assertEquals(elo.get(alice), again.get(alice));
        assertEquals("Bob", again.entry(bob).name);
        assertEquals(2, again.top(10).size());
        assertEquals("Alice", again.top(10).get(0).name);
    }

    @Test
    void ratingNeverDropsBelowTheFloor() {
        LocalElo elo = new LocalElo();
        elo.load(dir.resolve("r.txt"), null);
        for (int i = 0; i < 400; i++) elo.update(alice, "A", bob, "B", 1.0);
        assertTrue(elo.get(bob) >= LocalElo.FLOOR);
    }

    @Test
    void importsTheOldJsonFile() throws Exception {
        Path legacy = dir.resolve("old.json");
        Files.writeString(legacy, "{\"" + alice + "\":1337,\"" + bob + "\":1100}");
        LocalElo elo = new LocalElo();
        elo.load(dir.resolve("new.txt"), legacy);
        assertEquals(1337, elo.get(alice));
        assertEquals(1100, elo.get(bob));
    }
}
