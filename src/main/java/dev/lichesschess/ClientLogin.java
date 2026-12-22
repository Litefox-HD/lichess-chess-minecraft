package dev.lichesschess;

import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Runs "Log in with Lichess" on the player's computer and hands the token to the server. Client only. */
public class ClientLogin {
    private static volatile boolean running;

    public static boolean running() {
        return running;
    }

    public static void start() {
        if (running) return;
        Minecraft mc = Minecraft.getInstance();
        running = true;
        message(Component.literal("[Chess] Opening your browser to log in on Lichess..."));
        new LichessOAuth().login(url -> {
            // a link in the chat for the case that no browser window opens
            MutableComponent link = Component.literal("[Chess] If nothing opened, click here: ");
            link.append(Component.literal("[Open the Lichess login page]").withStyle(st -> st.withColor(ChatFormatting.AQUA)
                .withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url))));
            message(link);
            Util.getPlatform().openUri(url);
        }, 5 * 60_000L).whenComplete((token, error) -> mc.execute(() -> {
            running = false;
            if (error != null) {
                message(Component.literal("[Chess] Lichess login failed: " + error.getMessage()));
            } else {
                PacketDistributor.sendToServer(new LichessTokenPayload(token));
                message(Component.literal("[Chess] Lichess approved the login, connecting..."));
            }
        }));
    }

    private static void message(Component text) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) mc.player.displayClientMessage(text, false);
        });
    }
}
