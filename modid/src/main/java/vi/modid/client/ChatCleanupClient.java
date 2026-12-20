package vi.modid.client;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import vi.modid.chat.ChatCleanupFeature;
import vi.modid.skyblock.Text;

/** Drops the chat lines Chat Cleanup matches before they reach your chat window. */
public final class ChatCleanupClient {
    private ChatCleanupClient() {}

    public static void register(ChatCleanupFeature f) {
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
            if (overlay || !f.isEnabled()) return true;
            String plain = Text.strip(message.getString());
            String why = f.hideReason(plain);
            if (why == null) return true;
            f.hiddenThisSession++;
            if (f.debug.get()) SkyHubClient.LOGGER.info("[chat cleanup] hid ({}) '{}'", why, plain);
            return false;
        });
    }
}
