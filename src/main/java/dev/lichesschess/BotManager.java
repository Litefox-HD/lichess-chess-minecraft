package dev.lichesschess;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Chooses the engine for local bot games: Stockfish if one can be started (path from the config file,
 * or "stockfish" on the PATH), otherwise the built-in engine.
 */
public class BotManager {
    private ChessBot bot;

    public synchronized ChessBot get(Path configFile) {
        if (bot == null) bot = create(configFile);
        return bot;
    }

    public synchronized void close() {
        if (bot != null) {
            bot.close();
            bot = null;
        }
    }

    private ChessBot create(Path configFile) {
        String path = readConfiguredPath(configFile);
        try {
            return new StockfishBot(path.isEmpty() ? "stockfish" : path);
        } catch (Exception e) {
            return new SimpleBot(); // no Stockfish available
        }
    }

    private static String readConfiguredPath(Path configFile) {
        if (configFile == null) return "";
        try {
            if (!Files.exists(configFile)) {
                Files.createDirectories(configFile.getParent());
                Files.writeString(configFile, String.join("\n",
                    "# Chess bot settings",
                    "# Path to a Stockfish executable for the local bot (optional, much stronger than the built-in engine).",
                    "# Example: stockfish_path=C:/Tools/stockfish/stockfish.exe",
                    "# Leave it empty to use \"stockfish\" from the PATH if available, otherwise the built-in engine.",
                    "stockfish_path=",
                    ""), StandardCharsets.UTF_8);
                return "";
            }
            Properties props = new Properties();
            try (Reader r = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
                props.load(r);
            }
            return props.getProperty("stockfish_path", "").trim();
        } catch (IOException e) {
            return "";
        }
    }
}
