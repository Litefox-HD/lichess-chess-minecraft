package dev.lichesschess;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.function.Supplier;

@Mod(LichessChessMod.MOD_ID)
public class LichessChessMod {
    public static final String MOD_ID = "lichesschess";
    public static LichessChessMod INSTANCE;
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(BuiltInRegistries.MENU, MOD_ID);

    public static final Supplier<ChessBoardBlock> BOARD_BLOCK = BLOCKS.register("chess_board",
        () -> new ChessBoardBlock(BlockBehaviour.Properties.of().strength(1.0F).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<BlockItem> BOARD_ITEM = ITEMS.register("chess_board",
        () -> new BlockItem(BOARD_BLOCK.get(), new Item.Properties()));
    public static final Supplier<MenuType<ChessMenu>> CHESS_MENU = MENUS.register("chess",
        () -> IMenuTypeExtension.create((id, inv, buf) -> new ChessMenu(id, inv)));

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
        DeferredRegister.create(BuiltInRegistries.BLOCK_ENTITY_TYPE, MOD_ID);
    public static final Supplier<BlockEntityType<ChessBoardBlockEntity>> BOARD_BE = BLOCK_ENTITIES.register("chess_board",
        () -> BlockEntityType.Builder.of(ChessBoardBlockEntity::new, BOARD_BLOCK.get()).build(null));

    // One item per piece; they only exist so each piece has its own 3D model (used by the board block).
    public static final Map<String, DeferredItem<Item>> PIECE_ITEMS = new HashMap<>();

    static {
        for (String color : new String[]{"white", "black"}) {
            for (String piece : new String[]{"pawn", "knight", "bishop", "rook", "queen", "king"}) {
                PIECE_ITEMS.put(color + "_" + piece, ITEMS.registerSimpleItem(color + "_" + piece));
            }
        }
    }

    private final Map<UUID, PlayerSession> sessions = new HashMap<>();
    private final Random random = new Random();
    private final LocalElo elo = new LocalElo();
    private final AvatarStore avatars = new AvatarStore();
    private final LogSettings logSettings = new LogSettings();
    private final Map<UUID, Long> lastLogin = new HashMap<>();
    private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_\\-]{8,200}");
    private final BotManager bots = new BotManager();
    private final ExecutorService botExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "chess-bot");
        t.setDaemon(true);
        return t;
    });
    private final Map<UUID, Long> lastUpload = new HashMap<>();
    private static final PlayerInfoPayload NO_INFO = new PlayerInfoPayload(false, "", "", "", "", "");
    private MinecraftServer server;
    private int[] lastBoard = new ChessBoard().toCodes();

    public LichessChessMod(IEventBus modBus) {
        INSTANCE = this;
        bots.setLogger(LOGGER::info);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        MENUS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        modBus.addListener(this::addCreative);
        modBus.addListener(this::registerPayloads);
        NeoForge.EVENT_BUS.register(this);
    }

    private void addCreative(BuildCreativeModeTabContentsEvent e) {
        if (e.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) e.accept(BOARD_ITEM.get());
    }

    private void registerPayloads(RegisterPayloadHandlersEvent e) {
        PayloadRegistrar registrar = e.registrar("1");
        registrar.playToClient(BoardStatePayload.TYPE, BoardStatePayload.CODEC,
            (payload, ctx) -> ClientBoardState.squares = payload.squares());
        registrar.playToClient(PlayerInfoPayload.TYPE, PlayerInfoPayload.CODEC,
            (payload, ctx) -> ClientPlayerInfo.current = payload);
        registrar.playToServer(UploadAvatarPayload.TYPE, UploadAvatarPayload.CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) onAvatarUpload(sp, payload.png());
        });
        registrar.playToClient(AvatarPayload.TYPE, AvatarPayload.CODEC, (payload, ctx) -> {
            Consumer<AvatarPayload> handler = ClientHooks.avatarHandler;
            if (handler != null) handler.accept(payload);
        });
        registrar.playToServer(LichessTokenPayload.TYPE, LichessTokenPayload.CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) onTokenFromClient(sp, payload.token());
        });
    }

    // ---- server events ----

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent e) {
        server = e.getServer();
        Path root = server.getWorldPath(LevelResource.ROOT);
        elo.load(root.resolve("lichesschess_ratings.txt"), root.resolve("lichesschess_elo.json"));
        avatars.init(root.resolve("lichesschess_avatars"));
        logSettings.load(root.resolve("lichesschess_log.txt"));
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent e) {
        for (PlayerSession s : sessions.values()) {
            if (s.client != null) s.client.shutdown();
        }
        sessions.clear();
        bots.close();
        server = null;
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post e) {
        if (server != null && e.getServer().getTickCount() % 5 == 0) {
            for (PlayerSession s : sessions.values()) refresh(s);
        }
    }

    @SubscribeEvent
    public void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp) {
            PacketDistributor.sendToPlayer(sp, new BoardStatePayload(lastBoard));
            sendAvatar(sp, sp.getUUID());
        }
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        PlayerSession s = sessions.remove(p.getUUID());
        if (s == null) return;
        if (s.client != null) s.client.shutdown();
        if (s.local != null) {
            LocalGame g = s.local;
            g.rules.resign(g.isWhite(s.id)); // leaving counts as resigning
            finishLocal(g, s.name + " left the server and forfeited.");
        }
    }

    @SubscribeEvent
    public void onCommands(RegisterCommandsEvent e) {
        register(e.getDispatcher());
    }

    // ---- sessions ----

    private PlayerSession session(ServerPlayer p) {
        return sessions.computeIfAbsent(p.getUUID(), id -> new PlayerSession(id, p.getName().getString()));
    }

    private ServerPlayer player(UUID id) {
        return server == null ? null : server.getPlayerList().getPlayer(id);
    }

    /** An answer or something the player has to know: always shown. */
    private void say(ServerPlayer p, String msg) {
        p.sendSystemMessage(Component.literal("[Chess] " + msg));
    }

    /** Status messages about the game ("Your move", "Game started", ...): only for players who turned them on. */
    private void info(ServerPlayer p, String msg) {
        if (logSettings.isEnabled(p.getUUID())) say(p, msg);
    }

    /** Messages from Lichess that are always shown; everything else is only shown with /lichess log on. */
    private static boolean isImportant(String msg) {
        return msg.startsWith("Lichess:") || msg.startsWith("Login failed") || msg.startsWith("Logged in as")
            || msg.startsWith("Challenge from") || msg.startsWith("Your opponent offers a draw")
            || msg.startsWith("Game over") || msg.startsWith("The challenge was canceled")
            || msg.startsWith("Event stream error") || msg.startsWith("Network error")
            || msg.endsWith("declined your challenge.");
    }

    private void setLog(ServerPlayer p, boolean on) {
        logSettings.set(p.getUUID(), on);
        say(p, on ? "Game messages in the chat are now on." : "Game messages in the chat are now off.");
    }

    private void sendChallengePrompt(ServerPlayer to, String text) {
        MutableComponent msg = Component.literal("[Chess] " + text + " ");
        msg.append(Component.literal("[Accept]").withStyle(st -> st.withColor(ChatFormatting.GREEN)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/lichess accept"))));
        msg.append(Component.literal(" "));
        msg.append(Component.literal("[Decline]").withStyle(st -> st.withColor(ChatFormatting.RED)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/lichess decline"))));
        to.sendSystemMessage(msg);
    }

    /** Writes what the GUI needs into the player's synced data. */
    private void refresh(PlayerSession s) {
        if (s.inGame()) s.lastWhite = s.isWhite();
        int[] codes = s.shown.toCodes();
        for (int i = 0; i < 64; i++) s.data.set(i, codes[i]);
        int phase;
        if (s.inGame()) phase = (s.shown.whiteToMove == s.isWhite()) ? 2 : 3;
        else if (s.hasLocalChallenge() || s.hasLichessChallenge()) phase = 4;
        else if (s.client != null && s.client.isLoggedIn()) phase = 1;
        else phase = 0;
        s.data.set(ChessMenu.PHASE, phase);
        s.data.set(ChessMenu.WHITE, s.lastWhite ? 1 : 0);
        s.data.set(ChessMenu.SEL, s.selF < 0 ? -1 : s.selF + 8 * s.selR);
        s.data.set(ChessMenu.PROMO, s.pendingUci != null ? 1 : 0);
        s.data.set(ChessMenu.EVENT, s.eventCode);

        for (int k = 0; k < 4; k++) s.data.set(ChessMenu.LEGAL + k, (int) ((s.legalMask >>> (16 * k)) & 0xFFFFL));

        boolean clock = s.local == null && s.client != null && s.client.clockPresent();
        s.data.set(ChessMenu.CLOCK, clock ? 1 : 0);
        long w = clock ? s.client.whiteMs() : 0, b = clock ? s.client.blackMs() : 0;
        s.data.set(ChessMenu.WTIME, (int) (w >>> 16));
        s.data.set(ChessMenu.WTIME + 1, (int) (w & 0xFFFF));
        s.data.set(ChessMenu.BTIME, (int) (b >>> 16));
        s.data.set(ChessMenu.BTIME + 1, (int) (b & 0xFFFF));
        s.data.set(ChessMenu.RUNNING, (clock && s.client.hasGame() && s.client.clockRunning()) ? 1 : 0);

        int draw = 0;
        if (s.local != null) {
            if (s.local.drawOfferedBy != null) draw = s.local.drawOfferedBy.equals(s.id) ? 2 : 1;
        } else if (s.client != null && s.client.hasGame()) {
            draw = s.client.oppDrawOffer() ? 1 : (s.client.myDrawOffer() ? 2 : 0);
        }
        s.data.set(ChessMenu.DRAW, draw);
        s.data.set(ChessMenu.LAST_FROM, s.shown.lastFrom);
        s.data.set(ChessMenu.LAST_TO, s.shown.lastTo);
    }

    /** The board blocks in the world show the position of the game that moved last. */
    private void broadcast(ChessBoard snap) {
        lastBoard = snap.toCodes();
        if (server != null) PacketDistributor.sendToAllPlayers(new BoardStatePayload(lastBoard));
    }

    // ---- GUI ----

    public static void openBoard(ServerPlayer p) {
        if (INSTANCE != null) INSTANCE.open(p);
    }

    private void open(ServerPlayer p) {
        PlayerSession s = session(p);
        refresh(s);
        sendInfo(p, s);
        p.openMenu(new SimpleMenuProvider(
            (id, inv, player) -> new ChessMenu(id, inv, s.data),
            Component.translatable("container.lichesschess.chess")));
    }

    /** Called on the server when the player clicks in the GUI. */
    public static void onMenuButton(ServerPlayer p, int id) {
        if (INSTANCE != null) INSTANCE.handleButton(p, id);
    }

    private void handleButton(ServerPlayer p, int id) {
        PlayerSession s = session(p);
        s.eventCode = 0;
        if (id >= 0 && id < 64) {
            squareClicked(p, s, id % 8, id / 8);
        } else if (id >= 100 && id <= 103 && s.pendingUci != null) {
            String uci = s.pendingUci + "qrbn".charAt(id - 100);
            s.pendingUci = null;
            s.deselect();
            submitMove(p, s, uci);
        } else if (id == 104) {
            s.pendingUci = null;
            s.deselect();
        } else if (id >= 201 && id <= 203) {
            int[][] tc = {{3, 0}, {10, 0}, {15, 10}};
            seek(p, tc[id - 201][0], tc[id - 201][1]);
        } else if (id == 210) {
            resign(p);
        } else if (id == 220) {
            accept(p);
        } else if (id == 221) {
            decline(p);
        } else if (id == 230) {
            offerDraw(p);
        } else if (id == 231) {
            acceptDraw(p);
        } else if (id == 232) {
            declineDraw(p);
        } else if (id >= 303 && id <= 326) {
            startBotGame(p, (id - 300) / 3, (id - 300) % 3);
        } else if (id >= 403 && id <= 426) {
            startLichessAi(p, (id - 400) / 3, (id - 400) % 3);
        }
        refresh(s);
    }

    private void squareClicked(ServerPlayer p, PlayerSession s, int f, int r) {
        if (!s.inGame() || s.pendingUci != null) return;
        boolean white = s.isWhite();
        if (s.shown.whiteToMove != white) return; // not our turn

        char piece = s.shown.get(f, r);
        boolean mine = piece != ' ' && Character.isUpperCase(piece) == white;

        if (s.selF < 0) {
            if (mine) selectSquare(s, f, r);
            return;
        }
        if (s.selF == f && s.selR == r) {
            s.deselect();
            return;
        }
        if (mine) { // switch to another of your pieces
            selectSquare(s, f, r);
            return;
        }

        char sel = s.shown.get(s.selF, s.selR);
        String uci = ChessBoard.square(s.selF, s.selR) + ChessBoard.square(f, r);
        boolean promotion = Character.toLowerCase(sel) == 'p' && (white ? r == 7 : r == 0);
        if (promotion) {
            s.pendingUci = uci; // GUI shows the choice; selection stays highlighted
        } else {
            s.deselect();
            submitMove(p, s, uci);
        }
    }

    /** Selects a piece and works out where it can legally go (shown as dots in the GUI). */
    private void selectSquare(PlayerSession s, int f, int r) {
        s.select(f, r);
        ChessGame pos = s.local != null ? s.local.rules : s.position;
        long mask = 0;
        if (pos != null) {
            for (ChessGame.Move m : pos.legalMoves()) {
                if (m.ff() == f && m.fr() == r) mask |= 1L << (m.tf() + 8 * m.tr());
            }
        }
        s.legalMask = mask;
    }

    // ---- moves ----

    private void submitMove(ServerPlayer p, PlayerSession s, String uci) {
        if (s.local != null) {
            localMove(p, s, uci);
        } else if (s.client != null && s.client.hasGame()) {
            s.client.move(uci);
        } else {
            say(p, "No active game.");
        }
    }

    private void localMove(ServerPlayer p, PlayerSession s, String uci) {
        LocalGame g = s.local;
        if (g.rules.whiteToMove() != g.isWhite(s.id)) {
            say(p, "It's not your turn.");
            return;
        }
        String error = g.rules.play(uci);
        if (error != null) {
            s.eventCode = 1;
            say(p, error + " (promotions need a piece, e.g. e7e8q)");
            return;
        }
        afterLocalMove(g);
    }

    /** Shared by human and bot moves: updates everyone's view, ends the game or starts the bot thinking. */
    private void afterLocalMove(LocalGame g) {
        g.drawOfferedBy = null; // a move declines any open draw offer
        ChessBoard snap = g.rules.toBoard();
        boolean over = g.rules.isOver();
        boolean check = !over && g.rules.inCheck();
        for (UUID pid : List.of(g.whiteId, g.blackId)) {
            PlayerSession ps = sessions.get(pid);
            if (ps == null) continue;
            ps.shown = snap;
            ps.deselect();
            ps.pendingUci = null;
            ps.eventCode = check ? 3 : 0;
        }
        broadcast(snap);
        if (over) finishLocal(g, g.rules.result());
        else scheduleBotMove(g);
        for (UUID pid : List.of(g.whiteId, g.blackId)) {
            PlayerSession ps = sessions.get(pid);
            if (ps != null) refresh(ps);
        }
    }

    // ---- bot games ----

    private void startBotGame(ServerPlayer p, int level, int colorChoice) {
        PlayerSession s = session(p);
        if (s.inGame()) {
            say(p, "You're already in a game.");
            return;
        }
        boolean white = colorChoice == 1 || (colorChoice == 0 && random.nextBoolean());
        LocalGame g = LocalGame.vsBot(p.getUUID(), s.name, white, level);
        ChessBoard snap = g.rules.toBoard();
        s.local = g;
        s.shown = snap;
        s.deselect();
        s.pendingUci = null;
        s.eventCode = 0;
        s.challengerId = null;
        s.lastWhite = white;
        if (s.client != null) s.client.clearClock();
        s.info = localInfo(g, s.id);
        sendInfo(p, s);
        sendAvatar(p, s.id);
        broadcast(snap);
        info(p, "Game started against the bot (level " + level + ", unrated). You play "
            + (white ? "white" : "black") + ". Right-click a chess board to play.");
        scheduleBotMove(g);
        refresh(s);
    }

    private void startLichessAi(ServerPlayer p, int level, int colorChoice) {
        PlayerSession s = session(p);
        if (s.inGame()) {
            say(p, "You're already in a game.");
        } else if (s.client == null || !s.client.isLoggedIn()) {
            say(p, "Log in to Lichess first with the button in the chess GUI.");
        } else {
            s.client.challengeAi(level, colorChoice == 1 ? "white" : (colorChoice == 2 ? "black" : "random"));
        }
    }

    /** If it is the bot's turn, lets the engine think on its own thread and plays the move afterwards. */
    private void scheduleBotMove(LocalGame g) {
        MinecraftServer srv = server;
        if (srv == null || !g.botToMove()) return;
        ChessGame snapshot = g.rules.snapshot();
        int level = g.botLevel;
        Path config = FMLPaths.CONFIGDIR.get().resolve("lichesschess.properties");
        botExec.submit(() -> {
            String move = null;
            try {
                move = bots.get(config).bestMove(snapshot, level);
            } catch (Exception e) {
                LOGGER.warn("The chess bot engine failed, a random legal move is played instead", e);
            }
            String chosen = move;
            srv.execute(() -> applyBotMove(g, chosen, srv));
        });
    }

    private void applyBotMove(LocalGame g, String uci, MinecraftServer srv) {
        if (server != srv || !g.botToMove()) return; // game ended or the server restarted while the bot was thinking
        if (uci == null || g.rules.play(uci) != null) {
            List<ChessGame.Move> legal = g.rules.legalMoves();
            if (legal.isEmpty()) return;
            g.rules.play(legal.get(random.nextInt(legal.size())).uci());
        }
        afterLocalMove(g);
    }

    // ---- draw offers ----

    private void sendDrawPrompt(ServerPlayer to, String text) {
        MutableComponent msg = Component.literal("[Chess] " + text + " ");
        msg.append(Component.literal("[Accept]").withStyle(st -> st.withColor(ChatFormatting.GREEN)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/lichess draw accept"))));
        msg.append(Component.literal(" "));
        msg.append(Component.literal("[Decline]").withStyle(st -> st.withColor(ChatFormatting.RED)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/lichess draw decline"))));
        to.sendSystemMessage(msg);
    }

    private void offerDraw(ServerPlayer p) {
        PlayerSession s = session(p);
        if (s.local != null) {
            LocalGame g = s.local;
            if (g.drawOfferedBy != null) {
                say(p, "A draw offer is already open.");
                return;
            }
            if (g.hasBot()) {
                // the bot accepts when it thinks it is clearly worse
                boolean botWhite = LocalGame.BOT_ID.equals(g.whiteId);
                int eval = SimpleBot.evaluate(g.rules); // from the side to move
                int botEval = (g.rules.whiteToMove() == botWhite) ? eval : -eval;
                if (botEval <= -150) {
                    g.rules.agreeDraw();
                    finishLocal(g, g.rules.result());
                } else {
                    say(p, "The bot declines your draw offer.");
                }
                return;
            }
            g.drawOfferedBy = s.id;
            info(p, "Draw offer sent.");
            ServerPlayer opp = player(g.isWhite(s.id) ? g.blackId : g.whiteId);
            if (opp != null) sendDrawPrompt(opp, s.name + " offers a draw.");
        } else if (s.client != null && s.client.hasGame()) {
            s.client.offerDraw();
            info(p, "Draw offer sent.");
        } else {
            say(p, "No active game.");
        }
    }

    private void acceptDraw(ServerPlayer p) {
        PlayerSession s = session(p);
        if (s.local != null) {
            LocalGame g = s.local;
            if (g.drawOfferedBy == null || g.drawOfferedBy.equals(s.id)) {
                say(p, "There is no draw offer to accept.");
                return;
            }
            g.rules.agreeDraw();
            finishLocal(g, g.rules.result());
        } else if (s.client != null && s.client.hasGame() && s.client.oppDrawOffer()) {
            s.client.offerDraw(); // "yes" accepts the open offer
            info(p, "Draw accepted.");
        } else {
            say(p, "There is no draw offer to accept.");
        }
    }

    private void declineDraw(ServerPlayer p) {
        PlayerSession s = session(p);
        if (s.local != null) {
            LocalGame g = s.local;
            if (g.drawOfferedBy == null || g.drawOfferedBy.equals(s.id)) {
                say(p, "There is no draw offer to decline.");
                return;
            }
            g.drawOfferedBy = null;
            info(p, "Draw offer declined.");
            ServerPlayer other = player(g.isWhite(s.id) ? g.blackId : g.whiteId);
            if (other != null) say(other, s.name + " declined your draw offer.");
        } else if (s.client != null && s.client.hasGame() && s.client.oppDrawOffer()) {
            s.client.declineDraw();
            info(p, "Draw offer declined.");
        } else {
            say(p, "There is no draw offer to decline.");
        }
        refresh(s);
    }

    private void finishLocal(LocalGame g, String text) {
        boolean rated = !g.hasBot(); // games against the bot don't change the Elo
        int oldWhite = elo.get(g.whiteId), oldBlack = elo.get(g.blackId);
        int[] now = null;
        if (rated) {
            int winner = g.rules.winner();
            double score = winner == 1 ? 1.0 : (winner == -1 ? 0.0 : 0.5);
            now = elo.update(g.whiteId, g.whiteName, g.blackId, g.blackName, score);
        }
        g.drawOfferedBy = null;
        for (UUID pid : List.of(g.whiteId, g.blackId)) {
            PlayerSession ps = sessions.get(pid);
            if (ps == null) continue;
            ps.local = null;
            ps.eventCode = 2;
            ps.pendingUci = null;
            ps.deselect();
            ps.info = localInfo(g, pid);
            ServerPlayer sp = player(pid);
            if (sp != null) {
                String eloText = " (unrated bot game)";
                if (rated) {
                    boolean white = g.isWhite(pid);
                    int rating = white ? now[0] : now[1];
                    int diff = rating - (white ? oldWhite : oldBlack);
                    eloText = " Elo: " + rating + " (" + (diff >= 0 ? "+" : "") + diff + ")";
                }
                say(sp, "Game over. " + text + eloText);
                sendInfo(sp, ps);
            }
            refresh(ps);
        }
    }

    // ---- player info shown in the GUI ----

    private void sendInfo(ServerPlayer p, PlayerSession s) {
        PacketDistributor.sendToPlayer(p, s.info != null ? s.info : NO_INFO);
    }

    private PlayerInfoPayload localInfo(LocalGame g, UUID me) {
        boolean white = g.isWhite(me);
        UUID opp = white ? g.blackId : g.whiteId;
        String myName = white ? g.whiteName : g.blackName;
        String oppName = white ? g.blackName : g.whiteName;
        if (g.isBot(opp)) {
            return new PlayerInfoPayload(true, myName, "Elo " + elo.get(me), oppName, "Level " + g.botLevel, "");
        }
        return new PlayerInfoPayload(true, myName, "Elo " + elo.get(me), oppName, "Elo " + elo.get(opp), opp.toString());
    }

    private void lichessInfo(PlayerSession s, LichessClient.GameInfo gi) {
        MinecraftServer srv = server;
        if (srv == null) return;
        srv.execute(() -> {
            boolean white = s.client != null && s.client.isWhite();
            s.info = new PlayerInfoPayload(true,
                white ? gi.whiteName() : gi.blackName(), white ? gi.whiteRating() : gi.blackRating(),
                white ? gi.blackName() : gi.whiteName(), white ? gi.blackRating() : gi.whiteRating(),
                ""); // Lichess has no profile pictures, the GUI shows the opponent's king instead
            ServerPlayer p = srv.getPlayerList().getPlayer(s.id);
            if (p != null) sendInfo(p, s);
        });
    }

    private void resign(ServerPlayer p) {
        PlayerSession s = session(p);
        if (s.local != null) {
            LocalGame g = s.local;
            g.rules.resign(g.isWhite(s.id));
            finishLocal(g, g.rules.result());
        } else if (s.client != null && s.client.hasGame()) {
            s.client.resign();
        } else {
            say(p, "No active game.");
        }
    }

    // ---- lichess ----

    private void login(ServerPlayer p, String token) {
        PlayerSession s = session(p);
        if (s.client != null) s.client.shutdown();
        s.client = new LichessClient(msg -> tellSession(s, msg), board -> lichessBoard(s, board));
        s.client.setInfoListener(gi -> lichessInfo(s, gi));
        s.client.login(token);
    }

    private void seek(ServerPlayer p, int minutes, int inc) {
        PlayerSession s = session(p);
        if (s.inGame()) {
            say(p, "You're already in a game.");
        } else if (s.client == null || !s.client.isLoggedIn()) {
            say(p, "Log in to Lichess first with the button in the chess GUI. You can also challenge a player here: /lichess challenge player <name>");
        } else {
            s.client.seek(minutes, inc);
        }
    }

    private void challengeLichess(ServerPlayer p, String user, int minutes, int inc) {
        PlayerSession s = session(p);
        if (s.inGame()) {
            say(p, "You're already in a game.");
        } else if (s.client == null || !s.client.isLoggedIn()) {
            say(p, "Log in to Lichess first with the button in the chess GUI.");
        } else {
            s.client.challenge(user, minutes, inc);
        }
    }

    /** Messages from the Lichess network threads. */
    private void tellSession(PlayerSession s, String msg) {
        MinecraftServer srv = server;
        if (srv == null) return;
        srv.execute(() -> {
            if (msg.startsWith("Lichess:")) s.eventCode = 1;
            else if (msg.startsWith("Game over")) s.eventCode = 2;
            else if (msg.startsWith("Game started")) s.eventCode = 0;
            refresh(s);
            ServerPlayer p = srv.getPlayerList().getPlayer(s.id);
            if (p == null) return;
            if (msg.startsWith("Challenge from")) sendChallengePrompt(p, msg);
            else if (msg.startsWith("Your opponent offers a draw")) sendDrawPrompt(p, msg);
            else if (isImportant(msg)) say(p, msg);
            else info(p, msg);
        });
    }

    private void lichessBoard(PlayerSession s, ChessGame pos) {
        MinecraftServer srv = server;
        if (srv == null) return;
        srv.execute(() -> {
            ChessBoard snapshot = pos.toBoard();
            s.position = pos;
            s.shown = snapshot;
            s.deselect();
            s.pendingUci = null;
            broadcast(snapshot);
            refresh(s);
        });
    }

    // ---- challenges between players on this server ----

    private void challengePlayer(ServerPlayer from, ServerPlayer to) {
        if (from.getUUID().equals(to.getUUID())) {
            say(from, "You can't challenge yourself.");
            return;
        }
        PlayerSession a = session(from), b = session(to);
        if (a.inGame()) {
            say(from, "You're already in a game.");
            return;
        }
        if (b.inGame()) {
            say(from, b.name + " is already in a game.");
            return;
        }
        b.challengerId = from.getUUID();
        b.challengerName = a.name;
        b.challengeTime = System.currentTimeMillis();
        sendChallengePrompt(to, a.name + " challenges you to a game of chess (no clock).");
        say(from, "Challenge sent to " + b.name + ". It expires after 2 minutes.");
        refresh(b);
    }

    private void accept(ServerPlayer p) {
        PlayerSession s = session(p);
        if (s.inGame()) {
            say(p, "You're already in a game.");
            return;
        }
        if (s.hasLocalChallenge()) {
            UUID challengerId = s.challengerId;
            s.challengerId = null;
            ServerPlayer ch = player(challengerId);
            if (ch == null) {
                say(p, "The challenger is no longer online.");
                return;
            }
            PlayerSession c = session(ch);
            if (c.inGame()) {
                say(p, c.name + " is already in another game.");
                return;
            }
            boolean challengerWhite = random.nextBoolean();
            LocalGame g = challengerWhite
                ? new LocalGame(ch.getUUID(), c.name, p.getUUID(), s.name)
                : new LocalGame(p.getUUID(), s.name, ch.getUUID(), c.name);
            ChessBoard snap = g.rules.toBoard();
            for (PlayerSession ps : List.of(s, c)) {
                if (ps.client != null) ps.client.clearClock();
                ps.local = g;
                ps.shown = snap;
                ps.deselect();
                ps.pendingUci = null;
                ps.eventCode = 0;
                ps.challengerId = null;
            }
            broadcast(snap);
            s.info = localInfo(g, s.id);
            c.info = localInfo(g, c.id);
            sendInfo(p, s);
            sendInfo(ch, c);
            sendAvatar(p, s.id);
            sendAvatar(p, c.id);
            sendAvatar(ch, s.id);
            sendAvatar(ch, c.id);
            String msg = "Game started: " + g.whiteName + " (white) vs " + g.blackName + " (black). Right-click a chess board to play.";
            say(p, msg);
            say(ch, msg);
            refresh(s);
            refresh(c);
        } else if (s.hasLichessChallenge()) {
            s.client.acceptIncoming();
        } else {
            say(p, "There is no challenge to accept.");
        }
    }

    private void decline(ServerPlayer p) {
        PlayerSession s = session(p);
        if (s.hasLocalChallenge()) {
            ServerPlayer ch = player(s.challengerId);
            s.challengerId = null;
            info(p, "Challenge declined.");
            if (ch != null) say(ch, s.name + " declined your challenge.");
        } else if (s.hasLichessChallenge()) {
            s.client.declineIncoming();
        } else {
            say(p, "There is no challenge to decline.");
        }
        refresh(s);
    }

    /** The token arrives from the "Log in with Lichess" button; it never goes through the chat. */
    private void onTokenFromClient(ServerPlayer p, String token) {
        long now = System.currentTimeMillis();
        Long last = lastLogin.get(p.getUUID());
        if (last != null && now - last < 3000) return;
        lastLogin.put(p.getUUID(), now);
        if (!TOKEN_FORMAT.matcher(token).matches()) {
            say(p, "The login did not return a valid token.");
            return;
        }
        login(p, token);
    }

    // ---- profile pictures and ratings ----

    private void onAvatarUpload(ServerPlayer p, byte[] png) {
        long now = System.currentTimeMillis();
        Long last = lastUpload.get(p.getUUID());
        if (last != null && now - last < 5000) {
            say(p, "Please wait a few seconds before uploading again.");
            return;
        }
        lastUpload.put(p.getUUID(), now);
        if (!AvatarStore.validPng64(png)) {
            say(p, "That picture was rejected (it has to be a 64x64 PNG).");
            return;
        }
        if (!avatars.save(p.getUUID(), png)) {
            say(p, "The picture could not be saved on the server.");
            return;
        }
        say(p, "Profile picture saved. Your opponents on this server will see it in the chess GUI.");
        shareAvatar(p);
    }

    private void removeAvatar(ServerPlayer p) {
        avatars.delete(p.getUUID());
        say(p, "Profile picture removed.");
        shareAvatar(p);
    }

    /** Sends a player's current picture (or its removal) to themselves and to their opponent on this server. */
    private void shareAvatar(ServerPlayer p) {
        sendAvatar(p, p.getUUID());
        PlayerSession s = sessions.get(p.getUUID());
        if (s != null && s.local != null) {
            UUID oppId = s.local.isWhite(p.getUUID()) ? s.local.blackId : s.local.whiteId;
            ServerPlayer opp = player(oppId);
            if (opp != null) sendAvatar(opp, p.getUUID());
        }
    }

    private void sendAvatar(ServerPlayer to, UUID owner) {
        byte[] png = avatars.load(owner);
        PacketDistributor.sendToPlayer(to, new AvatarPayload(owner, png != null ? png : new byte[0]));
    }

    private static String record(LocalElo.Entry e) {
        return e == null ? "no games yet" : "W " + e.wins + " / L " + e.losses + " / D " + e.draws;
    }

    private void showElo(ServerPlayer asker, ServerPlayer target) {
        say(asker, target.getName().getString() + ": Elo " + elo.get(target.getUUID())
            + " (" + record(elo.entry(target.getUUID())) + ")");
    }

    private void showLeaderboard(ServerPlayer p) {
        List<LocalElo.Entry> top = elo.top(10);
        if (top.isEmpty()) {
            say(p, "Nobody has played a game against another player on this server yet.");
            return;
        }
        say(p, "Top players on this server:");
        int place = 1;
        for (LocalElo.Entry e : top) {
            say(p, place + ". " + e.name + " - Elo " + e.rating + " (" + record(e) + ")");
            place++;
        }
    }

    // ---- commands ----

    private void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("lichess")
            .then(Commands.literal("token")
                .then(Commands.argument("token", StringArgumentType.word()).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    login(p, StringArgumentType.getString(c, "token"));
                    say(p, "Tip: next time use the 'Log in with Lichess' button in the chess GUI. "
                        + "A token typed into the chat stays in the chat history and the server log.");
                    return 1;
                })))
            .then(Commands.literal("seek")
                .executes(c -> {
                    seek(c.getSource().getPlayerOrException(), 10, 0);
                    return 1;
                })
                .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 180))
                    .executes(c -> {
                        seek(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "minutes"), 0);
                        return 1;
                    })
                    .then(Commands.argument("increment", IntegerArgumentType.integer(0, 60))
                        .executes(c -> {
                            seek(c.getSource().getPlayerOrException(),
                                IntegerArgumentType.getInteger(c, "minutes"),
                                IntegerArgumentType.getInteger(c, "increment"));
                            return 1;
                        }))))
            .then(Commands.literal("challenge")
                .then(Commands.literal("player")
                    .then(Commands.argument("player", EntityArgument.player()).executes(c -> {
                        challengePlayer(c.getSource().getPlayerOrException(), EntityArgument.getPlayer(c, "player"));
                        return 1;
                    })))
                .then(Commands.literal("lichess")
                    .then(Commands.argument("username", StringArgumentType.word())
                        .executes(c -> {
                            challengeLichess(c.getSource().getPlayerOrException(),
                                StringArgumentType.getString(c, "username"), 10, 0);
                            return 1;
                        })
                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 180))
                            .executes(c -> {
                                challengeLichess(c.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(c, "username"),
                                    IntegerArgumentType.getInteger(c, "minutes"), 0);
                                return 1;
                            })
                            .then(Commands.argument("increment", IntegerArgumentType.integer(0, 60))
                                .executes(c -> {
                                    challengeLichess(c.getSource().getPlayerOrException(),
                                        StringArgumentType.getString(c, "username"),
                                        IntegerArgumentType.getInteger(c, "minutes"),
                                        IntegerArgumentType.getInteger(c, "increment"));
                                    return 1;
                                }))))))
            .then(Commands.literal("accept").executes(c -> {
                accept(c.getSource().getPlayerOrException());
                return 1;
            }))
            .then(Commands.literal("decline").executes(c -> {
                decline(c.getSource().getPlayerOrException());
                return 1;
            }))
            .then(Commands.literal("move")
                .then(Commands.argument("uci", StringArgumentType.word()).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    String uci = StringArgumentType.getString(c, "uci").toLowerCase(Locale.ROOT);
                    if (!uci.matches("[a-h][1-8][a-h][1-8][qrbn]?")) {
                        c.getSource().sendFailure(Component.literal("Use coordinates like e2e4 (promotion: e7e8q)."));
                        return 0;
                    }
                    submitMove(p, session(p), uci);
                    return 1;
                })))
            .then(Commands.literal("log")
                .executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    say(p, "Game messages in the chat are " + (logSettings.isEnabled(p.getUUID()) ? "on" : "off")
                        + ". Use /lichess log on or /lichess log off.");
                    return 1;
                })
                .then(Commands.literal("on").executes(c -> {
                    setLog(c.getSource().getPlayerOrException(), true);
                    return 1;
                }))
                .then(Commands.literal("off").executes(c -> {
                    setLog(c.getSource().getPlayerOrException(), false);
                    return 1;
                })))
            .then(Commands.literal("draw")
                .executes(c -> {
                    offerDraw(c.getSource().getPlayerOrException());
                    return 1;
                })
                .then(Commands.literal("accept").executes(c -> {
                    acceptDraw(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("decline").executes(c -> {
                    declineDraw(c.getSource().getPlayerOrException());
                    return 1;
                })))
            .then(Commands.literal("bot")
                .then(Commands.argument("level", IntegerArgumentType.integer(1, 8)).executes(c -> {
                    startBotGame(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "level"), 0);
                    return 1;
                })))
            .then(Commands.literal("elo")
                .executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    showElo(p, p);
                    return 1;
                })
                .then(Commands.argument("player", EntityArgument.player()).executes(c -> {
                    showElo(c.getSource().getPlayerOrException(), EntityArgument.getPlayer(c, "player"));
                    return 1;
                })))
            .then(Commands.literal("leaderboard").executes(c -> {
                showLeaderboard(c.getSource().getPlayerOrException());
                return 1;
            }))
            .then(Commands.literal("avatar")
                .then(Commands.literal("remove").executes(c -> {
                    removeAvatar(c.getSource().getPlayerOrException());
                    return 1;
                })))
            .then(Commands.literal("resign").executes(c -> {
                resign(c.getSource().getPlayerOrException());
                return 1;
            })));
    }
}
