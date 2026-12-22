package dev.lichesschess;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BotManagerTest {
    @TempDir
    Path dir;

    @Test
    void fallsBackToTheBuiltInEngineAndSaysSo() throws Exception {
        Path config = dir.resolve("lichesschess.properties");
        Files.writeString(config, "stockfish_path=" + dir.resolve("does-not-exist").toString().replace('\\', '/') + "\n");
        BotManager manager = new BotManager();
        List<String> log = new ArrayList<>();
        manager.setLogger(log::add);

        ChessBot bot = manager.get(config);

        assertInstanceOf(SimpleBot.class, bot);
        assertTrue(log.stream().anyMatch(m -> m.contains("Could not start the configured Stockfish")), log.toString());
        assertTrue(log.stream().anyMatch(m -> m.contains("built-in engine")), log.toString());
        manager.close();
    }

    @Test
    void createsAnExampleConfigFile() {
        Path config = dir.resolve("config").resolve("lichesschess.properties");
        BotManager manager = new BotManager();
        manager.setLogger(m -> { });
        manager.get(config);
        assertTrue(Files.exists(config));
        manager.close();
    }
}
