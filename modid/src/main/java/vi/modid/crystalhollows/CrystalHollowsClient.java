package vi.modid.crystalhollows;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Features;

import java.util.Locale;

/** Wires the Crystal Hollows state to the game's tick and chat events. */
public final class CrystalHollowsClient {
    private CrystalHollowsClient() {}

    public static void register() {
        CrystalHollowsState state = Features.CH_STATE;
        ClientTickEvents.END_CLIENT_TICK.register(state::tick);

        // Debug aid: log the guardian's lines and anything crystal-related so the exact wording can be checked.
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            boolean wantGuard = Features.JUNGLE_CHEESE.debug.get() || Features.MOD_SETTINGS.debug.get();
            boolean wantCrystal = Features.CRYSTAL_PATH.debug.get() || Features.MOD_SETTINGS.debug.get();
            if (!wantGuard && !wantCrystal) return;
            String s = message.getString();
            String lower = s.toLowerCase(Locale.ROOT);
            if (wantGuard && (lower.contains("kalhuiki") || lower.contains("jungle key"))) {
                SkyHubClient.LOGGER.info("[guardian chat] {}", s);
            }
            if (wantCrystal && lower.contains("crystal")) {
                SkyHubClient.LOGGER.info("[crystal chat] {}", s);
            }
        });
    }
}
