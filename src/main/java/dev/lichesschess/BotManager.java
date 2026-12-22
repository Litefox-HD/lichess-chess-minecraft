package dev.lichesschess;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.Consumer;

/**
 * Chooses the engine for local bot games: Stockfish if one can be started (path from the config file,
 * or "stockfish" on the PATH), otherwise the built-in engine. Every fallback is logged.
 */
public class BotManager {
    private ChessBot bot;
    private Consumer<String> logger = message -> System.err.println("[lichesschess] " + message);

    public void setLogger(Consumer<String> logger) {
        this.logger = logger;
    }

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
        boolean configured = !path.isEmpty();
        String command = configured ? path : "stockfish";
        try {
            ChessBot stockfish = new StockfishBot(command);
            logger.accept("Using Stockfish (" + command + ") for the local bot.");
            return stockfish;
        } catch (IOException e) {
            logger.accept((configured ? "Could not start the configured Stockfish '" + command + "'" : "No Stockfish found on the PATH")
                + " (" + e.getMessage() + "). Using the built-in engine instead.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.accept("Interrupted while starting Stockfish. Using the built-in engine instead.");
        }
        return new SimpleBot();
    }

    private String readConfiguredPath(Path configFile) {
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
            logger.accept("Could not read " + configFile + " (" + e.getMessage() + "). Ignoring the Stockfish setting.");
            return "";
        }
    }
}
