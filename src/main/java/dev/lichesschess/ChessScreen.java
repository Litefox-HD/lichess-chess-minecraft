package dev.lichesschess;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * The chess GUI. Left: board with both players above and below. Right: one compact panel that only shows
 * what is relevant right now (new game options, or draw/resign during a game).
 * Left mouse: select / drag pieces. Right mouse: draw arrows and mark squares (client side only).
 * All game logic lives on the server.
 */
public class ChessScreen extends AbstractContainerScreen<ChessMenu> {
    // ---- layout ----
    private static final int SQ = 22;                 // square size in px
    private static final int BOARD = 8 * SQ;
    private static final int BX = 8, BY = 46;         // board origin inside the window
    private static final int PX = BX + 8 * SQ + 10;   // side panel x
    private static final int PW = 104;                // side panel width
    private static final int TOP_STRIP_Y = BY - 26;
    private static final int BOTTOM_STRIP_Y = BY + 8 * SQ + 4;

    // ---- palette ----
    private static final int C_WINDOW = 0xFF1F2227;
    private static final int C_BORDER = 0xFF3B3F47;
    private static final int C_CARD = 0xFF2A2E35;
    private static final int C_CARD_HI = 0xFF3C414A;
    private static final int C_TEXT = 0xFFE8EAED;
    private static final int C_MUTED = 0xFF8D939C;
    private static final int C_ACCENT = 0xFF4C7BD9;
    private static final int C_ACCENT_HI = 0xFF6591EE;
    private static final int C_GREEN = 0xFF3E9B54;
    private static final int C_RED = 0xFFC0504D;
    private static final int C_AMBER = 0xFFD9A13B;
    private static final int C_NEUTRAL = 0xFF4A4F58;
    private static final int C_DISABLED = 0xFF343840;

    private static final ResourceLocation[] TEX = new ResourceLocation[13];

    private enum Look { PRIMARY, SECONDARY, SUCCESS, DANGER, CHIP }

    private record Widget(int x, int y, int w, int h, String text, Look look, boolean enabled, boolean selected,
                          String tooltip, Runnable action) {
    }

    private record Arrow(int from, int to) {
    }

    // drag state (left mouse)
    private int dragFrom = -1;
    private int dragCode;
    private boolean dragWasSelected;

    // annotations (right mouse)
    private final List<Arrow> arrows = new ArrayList<>();
    private final Set<Integer> marks = new HashSet<>();
    private int arrowFrom = -1;
    private int lastBoardHash;

    // new game options (client side, sent along when starting a game)
    private int tab;            // 0 = Lichess quick game, 1 = bot
    private boolean tabChosen;
    private int botLevel = 3;
    private int colorChoice;    // 0 any, 1 white, 2 black

    // per frame
    private int mouseX, mouseY;
    private Component tooltip;

    public ChessScreen(ChessMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = PX + PW + 8;
        this.imageHeight = BOTTOM_STRIP_Y + 22 + 8;
    }

    @Override
    protected void init() {
        super.init();
        if (!tabChosen) {
            tab = 0;
            tabChosen = true;
        }
    }

    // ---- helpers ----

    private static ResourceLocation tex(int code) {
        if (TEX[code] == null) {
            TEX[code] = ResourceLocation.fromNamespaceAndPath(LichessChessMod.MOD_ID,
                "textures/gui/piece/" + ChessBoard.pieceKey(code) + ".png");
        }
        return TEX[code];
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** A rectangle with the four corner pixels cut off. */
    private static void box(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    private void drawSmall(GuiGraphics g, String text, float x, float y, int color, float scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1f);
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    private boolean whiteAtBottom() {
        return menu.get(ChessMenu.WHITE) == 1;
    }

    private int colOf(int idx) {
        int f = idx % 8;
        return whiteAtBottom() ? f : 7 - f;
    }

    private int rowOf(int idx) {
        int r = idx / 8;
        return whiteAtBottom() ? 7 - r : r;
    }

    private int sqX(int idx) {
        return leftPos + BX + colOf(idx) * SQ;
    }

    private int sqY(int idx) {
        return topPos + BY + rowOf(idx) * SQ;
    }

    /** Board square index (file + 8*rank) under the mouse, or -1. */
    private int squareIndexAt(double mx, double my) {
        double bx = mx - (leftPos + BX), by = my - (topPos + BY);
        if (bx < 0 || by < 0 || bx >= 8 * SQ || by >= 8 * SQ) return -1;
        int c = (int) (bx / SQ), w = (int) (by / SQ);
        boolean white = whiteAtBottom();
        int f = white ? c : 7 - c;
        int r = white ? 7 - w : w;
        return f + 8 * r;
    }

    private boolean isLegalTarget(int idx) {
        int word = menu.get(ChessMenu.LEGAL + idx / 16) & 0xFFFF;
        return ((word >> (idx % 16)) & 1) != 0;
    }

    // ---- drawing helpers ----

    private void drawPiece(GuiGraphics g, int code, int x, int y, int size) {
        RenderSystem.enableBlend();
        g.blit(tex(code), x, y, size, size, 0, 0, 128, 128, 128, 128);
    }

    private void drawArrow(GuiGraphics g, int from, int to, int color) {
        float sx = sqX(from) + SQ / 2f, sy = sqY(from) + SQ / 2f;
        float dx = sqX(to) + SQ / 2f - sx, dy = sqY(to) + SQ / 2f - sy;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1f) return;
        float angle = (float) Math.atan2(dy, dx);
        int headLen = 10;
        int shaftLen = Math.max(0, (int) len - headLen);
        g.pose().pushPose();
        g.pose().translate(sx, sy, 0);
        g.pose().mulPose(Axis.ZP.rotation(angle));
        g.fill(0, -2, shaftLen, 3, color); // shaft
        for (int k = 0; k < headLen; k++) { // triangular head, one pixel column at a time
            int half = Math.round(7f * (1f - k / (float) headLen));
            g.fill(shaftLen + k, -half, shaftLen + k + 1, half + 1, color);
        }
        g.pose().popPose();
    }

    private static void corners(GuiGraphics g, int x, int y, int color) {
        int s = SQ;
        g.fill(x, y, x + 5, y + 2, color);
        g.fill(x, y, x + 2, y + 5, color);
        g.fill(x + s - 5, y, x + s, y + 2, color);
        g.fill(x + s - 2, y, x + s, y + 5, color);
        g.fill(x, y + s - 2, x + 5, y + s, color);
        g.fill(x, y + s - 5, x + 2, y + s, color);
        g.fill(x + s - 5, y + s - 2, x + s, y + s, color);
        g.fill(x + s - 2, y + s - 5, x + s, y + s, color);
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms) / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec)
                     : String.format(Locale.ROOT, "%d:%02d", m, sec);
    }

    private long clockMs(boolean white) {
        int base = white ? ChessMenu.WTIME : ChessMenu.BTIME;
        return ((long) (menu.get(base) & 0xFFFF) << 16) | (menu.get(base + 1) & 0xFFFF);
    }

    private void drawAvatar(GuiGraphics g, boolean me, boolean stripWhite, int x, int y, int size) {
        PlayerInfoPayload info = ClientPlayerInfo.current;
        UUID id = null;
        if (me) {
            if (minecraft != null && minecraft.player != null) id = minecraft.player.getUUID();
        } else if (info != null && !info.oppUuid().isEmpty()) {
            try {
                id = UUID.fromString(info.oppUuid());
            } catch (IllegalArgumentException ignored) {
                // malformed uuid: no picture
            }
        }

        // 1. an uploaded profile picture
        ResourceLocation custom = id != null ? ClientAvatars.get(id) : null;
        if (custom != null) {
            RenderSystem.enableBlend();
            g.blit(custom, x, y, size, size, 0, 0, 64, 64, 64, 64);
            return;
        }

        // 2. the Minecraft skin face
        PlayerSkin skin = null;
        if (me) {
            if (minecraft != null && minecraft.player != null) skin = minecraft.player.getSkin();
        } else if (id != null && minecraft != null && minecraft.getConnection() != null) {
            PlayerInfo pi = minecraft.getConnection().getPlayerInfo(id);
            if (pi != null) skin = pi.getSkin();
        }
        if (skin != null) {
            PlayerFaceRenderer.draw(g, skin, x, y, size);
            return;
        }

        // 3. Lichess has no profile pictures: show the king of that side
        box(g, x, y, size, size, C_NEUTRAL);
        drawPiece(g, stripWhite ? 6 : 12, x, y, size);
    }

    /** One player's strip: avatar, name, rating and (Lichess games) the clock. */
    private void drawStrip(GuiGraphics g, boolean stripWhite, boolean me, int y) {
        PlayerInfoPayload info = ClientPlayerInfo.current;
        boolean hasInfo = info != null && info.present();
        boolean hasClock = menu.get(ChessMenu.CLOCK) == 1;
        if (!hasInfo && !hasClock) return;

        int x = leftPos + BX, w = 8 * SQ;
        box(g, x, y, w, 22, C_CARD);

        int ax = x + 3, ay = y + 3;
        if (hasInfo) {
            drawAvatar(g, me, stripWhite, ax, ay, 16);
            if (me && inside(mouseX, mouseY, ax, ay, 16, 16)) {
                tooltip = Component.literal("Drop an image file onto this window to change your profile picture");
            }
        } else {
            box(g, ax, ay, 16, 16, stripWhite ? 0xFFF0F0F0 : 0xFF101010);
        }

        String name = hasInfo ? (me ? info.myName() : info.oppName()) : (stripWhite ? "White" : "Black");
        String rating = hasInfo ? (me ? info.myRating() : info.oppRating()) : "";
        g.drawString(font, font.plainSubstrByWidth(name, w - 78), x + 24, y + 4, C_TEXT, false);
        if (!rating.isEmpty()) drawSmall(g, rating, x + 24, y + 14, C_MUTED, 0.8f);

        if (hasClock) {
            int phase = menu.get(ChessMenu.PHASE);
            boolean iAmWhite = whiteAtBottom();
            boolean whiteToMove = (phase == 2) == iAmWhite; // my turn <=> the side I play is to move
            boolean active = menu.get(ChessMenu.RUNNING) == 1 && (phase == 2 || phase == 3) && whiteToMove == stripWhite;
            long ms = clockMs(stripWhite);
            int bg = active ? (ms < 20_000 ? C_RED : C_GREEN) : C_WINDOW;
            int cx = x + w - 50;
            box(g, cx, y + 3, 46, 16, bg);
            String t = fmt(ms);
            g.drawString(font, t, cx + (46 - font.width(t)) / 2, y + 7, C_TEXT, false);
        }
    }

    // ---- side panel widgets ----

    private List<Widget> widgets() {
        List<Widget> ws = new ArrayList<>();
        int phase = menu.get(ChessMenu.PHASE);
        int draw = menu.get(ChessMenu.DRAW);
        int x = leftPos + PX;
        int top = topPos + BY;

        if (phase == 4) { // challenged
            ws.add(new Widget(x, top + 50, PW, 20, "Accept", Look.SUCCESS, true, false, null, () -> press(220)));
            ws.add(new Widget(x, top + 74, PW, 20, "Decline", Look.DANGER, true, false, null, () -> press(221)));
        } else if (phase == 2 || phase == 3) { // in a game
            if (draw == 1) {
                ws.add(new Widget(x, top + 86, 50, 20, "Accept", Look.SUCCESS, true, false,
                    "Accept the draw offer", () -> press(231)));
                ws.add(new Widget(x + 54, top + 86, 50, 20, "Decline", Look.DANGER, true, false,
                    "Decline the draw offer", () -> press(232)));
                ws.add(new Widget(x, top + BOARD - 20, PW, 20, "Resign", Look.DANGER, true, false,
                    "Resign the game", () -> press(210)));
            } else {
                ws.add(new Widget(x, top + BOARD - 20, 50, 20, draw == 2 ? "Offered" : "Draw", Look.SECONDARY, draw == 0, false,
                    "Offer a draw", () -> press(230)));
                ws.add(new Widget(x + 54, top + BOARD - 20, 50, 20, "Resign", Look.DANGER, true, false,
                    "Resign the game", () -> press(210)));
            }
        } else { // new game
            ws.add(new Widget(x, top + 46, 50, 16, "Lichess", Look.CHIP, true, tab == 0, null, () -> tab = 0));
            ws.add(new Widget(x + 54, top + 46, 50, 16, "Bot", Look.CHIP, true, tab == 1, null, () -> tab = 1));
            String login = "Log in with Lichess first (Lichess tab)";
            if (tab == 0 && phase == 0) {
                boolean busy = ClientLogin.running();
                ws.add(new Widget(x, top + 82, PW, 20, busy ? "Waiting for browser..." : "Log in with Lichess",
                    Look.PRIMARY, !busy, false,
                    "Opens lichess.org in your browser. You approve there, no token is typed into the chat.",
                    ClientLogin::start));
            } else if (tab == 0) {
                String[] labels = {"3+0", "10+0", "15+10"};
                String[] tips = {"3 minutes", "10 minutes", "15 minutes + 10 seconds per move"};
                for (int i = 0; i < 3; i++) {
                    int id = 201 + i;
                    ws.add(new Widget(x + i * 36, top + 82, 32, 16, labels[i], Look.SECONDARY, true, false,
                        "Casual game, " + tips[i], () -> press(id)));
                }
            } else {
                for (int l = 1; l <= 8; l++) {
                    int level = l;
                    ws.add(new Widget(x + (l - 1) * 13, top + 82, 11, 16, String.valueOf(l), Look.CHIP, true,
                        botLevel == l, "Bot level " + l, () -> botLevel = level));
                }
                String[] colors = {"Any", "White", "Black"};
                for (int i = 0; i < 3; i++) {
                    int c = i;
                    ws.add(new Widget(x + i * 35, top + 116, 34, 16, colors[i], Look.CHIP, true,
                        colorChoice == i, "Your color", () -> colorChoice = c));
                }
                int base = botLevel * 3 + colorChoice;
                ws.add(new Widget(x, top + BOARD - 20, 50, 20, "Server", Look.PRIMARY, true, false,
                    "Play the bot on this server (unrated)", () -> press(300 + base)));
                ws.add(new Widget(x + 54, top + BOARD - 20, 50, 20, "Lichess", Look.SECONDARY, phase == 1, false,
                    phase == 1 ? "Play Lichess's Stockfish (casual, no clock)" : login, () -> press(400 + base)));
            }
        }
        return ws;
    }

    private void drawWidget(GuiGraphics g, Widget w, int mx, int my) {
        boolean over = inside(mx, my, w.x(), w.y(), w.w(), w.h());
        boolean hover = over && w.enabled();
        int bg;
        int fg = C_TEXT;
        if (!w.enabled()) {
            bg = C_DISABLED;
            fg = C_MUTED;
        } else {
            bg = switch (w.look()) {
                case PRIMARY -> hover ? C_ACCENT_HI : C_ACCENT;
                case SUCCESS -> hover ? 0xFF4FB067 : C_GREEN;
                case DANGER -> hover ? 0xFFD46A67 : C_RED;
                case SECONDARY -> hover ? C_CARD_HI : C_CARD;
                case CHIP -> w.selected() ? C_ACCENT : (hover ? C_CARD_HI : C_CARD);
            };
        }
        box(g, w.x(), w.y(), w.w(), w.h(), bg);
        g.drawCenteredString(font, w.text(), w.x() + w.w() / 2, w.y() + (w.h() - 8) / 2 + 1, fg);
        if (over && w.tooltip() != null) tooltip = Component.literal(w.tooltip());
    }

    // ---- promotion overlay geometry ----
    private static final int PROMO_W = 140, PROMO_H = 56;

    private int promoX() {
        return leftPos + BX + (8 * SQ - PROMO_W) / 2;
    }

    private int promoY() {
        return topPos + BY + 52;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        mouseX = mx;
        mouseY = my;
        tooltip = null;
        renderBackground(g, mx, my, pt);

        // window
        box(g, leftPos - 1, topPos - 1, imageWidth + 2, imageHeight + 2, C_BORDER);
        box(g, leftPos, topPos, imageWidth, imageHeight, C_WINDOW);
        g.drawString(font, "Chess", leftPos + BX, topPos + 7, C_TEXT, false);
        g.fill(leftPos + BX, topPos + 18, leftPos + imageWidth - BX, topPos + 19, C_BORDER);

        // annotations are cleared whenever the position changes
        int hash = 17;
        for (int i = 0; i < 64; i++) hash = hash * 31 + menu.get(i);
        if (hash != lastBoardHash) {
            lastBoardHash = hash;
            arrows.clear();
            marks.clear();
        }

        boolean white = whiteAtBottom();
        int phase = menu.get(ChessMenu.PHASE);

        // players: opponent above the board, you below
        drawStrip(g, !white, false, topPos + TOP_STRIP_Y);
        drawStrip(g, white, true, topPos + BOTTOM_STRIP_Y);

        // board
        int sel = menu.get(ChessMenu.SEL);
        int hoverIdx = dragFrom >= 0 ? squareIndexAt(mx, my) : -1;
        int lastFrom = menu.get(ChessMenu.LAST_FROM), lastTo = menu.get(ChessMenu.LAST_TO);
        for (int idx = 0; idx < 64; idx++) {
            int f = idx % 8, r = idx / 8;
            int x = sqX(idx), y = sqY(idx);
            boolean dark = (f + r) % 2 == 0;
            g.fill(x, y, x + SQ, y + SQ, dark ? 0xFFB58863 : 0xFFF0D9B5);
            if (idx == lastFrom || idx == lastTo) g.fill(x, y, x + SQ, y + SQ, 0x779BC700); // last move
            if (idx == sel) g.fill(x, y, x + SQ, y + SQ, 0x99F6F669);
            if (marks.contains(idx)) g.fill(x, y, x + SQ, y + SQ, 0x99E04040);

            // coordinates in the corners of the outer squares
            int coord = dark ? 0xFFF0D9B5 : 0xFFB58863;
            if (colOf(idx) == 0) drawSmall(g, String.valueOf(r + 1), x + 1, y + 1, coord, 0.6f);
            if (rowOf(idx) == 7) drawSmall(g, String.valueOf((char) ('a' + f)), x + SQ - 4, y + SQ - 6, coord, 0.6f);

            int code = menu.get(idx);
            if (code > 0 && idx != dragFrom) drawPiece(g, code, x, y, SQ);

            if (sel >= 0 && isLegalTarget(idx)) {
                if (idx == hoverIdx) g.fill(x, y, x + SQ, y + SQ, 0x55FFFFFF);
                if (code == 0) { // empty square: a round dot
                    int cx = x + SQ / 2, cy = y + SQ / 2, c = 0x66000000;
                    g.fill(cx - 1, cy - 3, cx + 1, cy + 3, c);
                    g.fill(cx - 2, cy - 2, cx + 2, cy + 2, c);
                    g.fill(cx - 3, cy - 1, cx + 3, cy + 1, c);
                } else {          // capture: marks in the corners
                    corners(g, x, y, 0x99000000);
                }
            }
        }

        // arrows (right mouse)
        for (Arrow a : arrows) drawArrow(g, a.from(), a.to(), 0xCC4E9F3D);
        if (arrowFrom >= 0) {
            int hover = squareIndexAt(mx, my);
            if (hover >= 0 && hover != arrowFrom) drawArrow(g, arrowFrom, hover, 0x884E9F3D);
        }

        // side panel: status
        int event = menu.get(ChessMenu.EVENT);
        int draw = menu.get(ChessMenu.DRAW);
        boolean inGame = phase == 2 || phase == 3;
        int px = leftPos + PX, top = topPos + BY;

        String main;
        int pill;
        if (event == 3 && inGame) {
            main = "Check!";
            pill = C_RED;
        } else if (event == 1) {
            main = "Move rejected";
            pill = C_RED;
        } else if (event == 2 && phase < 2) {
            main = "Game over";
            pill = C_ACCENT;
        } else {
            switch (phase) {
                case 0 -> { main = "Offline"; pill = C_NEUTRAL; }
                case 1 -> { main = "Ready"; pill = C_ACCENT; }
                case 2 -> { main = "Your move"; pill = C_GREEN; }
                case 3 -> { main = "Opponent's move"; pill = C_NEUTRAL; }
                default -> { main = "Challenge!"; pill = C_AMBER; }
            }
        }
        box(g, px, top, PW, 18, pill);
        g.drawCenteredString(font, main, px + PW / 2, top + 5, C_TEXT);

        String sub;
        int subColor = C_MUTED;
        if (inGame) {
            sub = "You play " + (white ? "white" : "black");
            if (draw == 1) {
                sub = "Opponent offers a draw";
                subColor = C_AMBER;
            } else if (draw == 2) {
                sub = "Draw offer sent";
            }
        } else if (phase == 4) {
            sub = "Accept or decline";
        } else {
            sub = phase == 0 ? "Lichess not connected" : "Connected to Lichess";
        }
        g.drawWordWrap(font, Component.literal(sub), px, top + 23, PW, subColor);

        // side panel: labels of the new game form
        if (phase < 2) {
            if (tab == 0) {
                g.drawString(font, phase == 0 ? "Lichess account" : "Quick game", px, top + 70, C_MUTED, false);
                g.drawWordWrap(font, Component.literal(phase == 0
                        ? "A browser window opens where you approve the login. No token to type."
                        : "Challenge a friend with /lichess challenge."),
                    px, top + 108, PW, C_MUTED);
            } else {
                g.drawString(font, "Level", px, top + 70, C_MUTED, false);
                g.drawString(font, "Play as", px, top + 104, C_MUTED, false);
            }
        }

        // side panel: buttons
        for (Widget w : widgets()) drawWidget(g, w, mx, my);

        // promotion overlay
        if (menu.get(ChessMenu.PROMO) == 1) {
            g.fill(leftPos + BX, topPos + BY, leftPos + BX + BOARD, topPos + BY + BOARD, 0x99000000);
            int ox = promoX(), oy = promoY();
            box(g, ox - 1, oy - 1, PROMO_W + 2, PROMO_H + 2, C_BORDER);
            box(g, ox, oy, PROMO_W, PROMO_H, C_CARD);
            g.drawString(font, "Promote to", ox + 8, oy + 6, C_MUTED, false);
            int base = white ? 0 : 6; // white codes 1..6, black 7..12
            int[] codes = {base + 5, base + 4, base + 3, base + 2}; // queen, rook, bishop, knight
            String[] names = {"Queen", "Rook", "Bishop", "Knight"};
            for (int i = 0; i < 4; i++) {
                int cx = ox + 8 + i * 32, cy = oy + 22;
                boolean hover = inside(mx, my, cx, cy, 28, 28);
                box(g, cx, cy, 28, 28, hover ? C_ACCENT : C_WINDOW);
                drawPiece(g, codes[i], cx + 3, cy + 3, SQ);
                if (hover) tooltip = Component.literal(names[i]);
            }
        }

        // the piece being dragged follows the mouse
        if (dragFrom >= 0) {
            drawPiece(g, dragCode, mx - SQ / 2, my - SQ / 2, SQ);
        }

        if (tooltip != null) g.renderTooltip(font, tooltip, mx, my);
    }

    @Override
    protected void renderBg(GuiGraphics g, float pt, int mx, int my) {
        // everything is drawn in render()
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        boolean promoOpen = menu.get(ChessMenu.PROMO) == 1;

        // right mouse: start an arrow / mark (client side only)
        if (button == 1 && !promoOpen) {
            arrowFrom = squareIndexAt(mx, my);
            return true;
        }

        if (button == 0) {
            if (promoOpen) {
                int ox = promoX(), oy = promoY();
                for (int i = 0; i < 4; i++) {
                    if (inside(mx, my, ox + 8 + i * 32, oy + 22, 28, 28)) {
                        press(100 + i);
                        return true;
                    }
                }
                if (!inside(mx, my, ox, oy, PROMO_W, PROMO_H)) press(104); // click outside = cancel
                return true;
            }

            // a left click wipes the annotations, like on chess.com
            arrows.clear();
            marks.clear();

            // board
            int idx = squareIndexAt(mx, my);
            if (idx >= 0) {
                int code = menu.get(idx);
                boolean white = whiteAtBottom();
                boolean myPiece = code > 0 && (code <= 6) == white;
                boolean myTurn = menu.get(ChessMenu.PHASE) == 2;
                if (myTurn && myPiece) {
                    // click or hold: select it on the server (shows the legal moves) and start dragging
                    dragFrom = idx;
                    dragCode = code;
                    dragWasSelected = menu.get(ChessMenu.SEL) == idx;
                    if (!dragWasSelected) press(idx);
                } else {
                    press(idx); // click on a target square (click-click still works)
                }
                return true;
            }

            // side panel
            for (Widget w : widgets()) {
                if (inside(mx, my, w.x(), w.y(), w.w(), w.h())) {
                    if (w.enabled()) w.action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button == 1 && arrowFrom >= 0) {
            int from = arrowFrom;
            arrowFrom = -1;
            int to = squareIndexAt(mx, my);
            if (to >= 0) {
                if (to == from) {
                    if (!marks.remove(from)) marks.add(from);          // right click: toggle a red square
                } else {
                    Arrow a = new Arrow(from, to);
                    if (!arrows.remove(a)) arrows.add(a);              // drag: toggle an arrow
                }
            }
            return true;
        }
        if (button == 0 && dragFrom >= 0) {
            int from = dragFrom;
            dragFrom = -1;
            int idx = squareIndexAt(mx, my);
            if (idx >= 0 && idx != from) {
                press(idx);              // dropped on another square: make the move
            } else if (idx == from && dragWasSelected) {
                press(idx);              // plain click on an already selected piece: deselect
            }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    /** Dropping an image file onto the window sets it as the profile picture. */
    @Override
    public void onFilesDrop(List<Path> paths) {
        if (paths.isEmpty() || minecraft == null || minecraft.player == null) return;
        try {
            byte[] png = AvatarImage.fromFile(paths.get(0));
            PacketDistributor.sendToServer(new UploadAvatarPayload(png));
            minecraft.player.displayClientMessage(Component.literal("[Chess] Uploading your profile picture..."), false);
        } catch (IOException | RuntimeException e) {
            minecraft.player.displayClientMessage(Component.literal("[Chess] Could not use that file: " + e.getMessage()), false);
        }
    }

    private void press(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }
}
