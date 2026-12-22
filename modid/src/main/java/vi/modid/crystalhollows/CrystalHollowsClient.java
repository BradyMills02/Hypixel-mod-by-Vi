package vi.modid.crystalhollows;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Features;
import vi.modid.skyblock.Text;

import java.util.Locale;

/** Wires the Crystal Hollows state to the game's tick and chat events. */
public final class CrystalHollowsClient {
    private CrystalHollowsClient() {}

    public static void register() {
        CrystalHollowsState state = Features.CH_STATE;

        // /lodestone jungle: switch the key requirement off and on for testing.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("lodestone").then(ClientCommands.literal("jungle").executes(ctx -> {
                    Features.JUNGLE_CHEESE.toggleRequireKey();
                    return 1;
                }))));
        ClientTickEvents.END_CLIENT_TICK.register(state::tick);

        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay) return;
            boolean wantGuard = Features.JUNGLE_CHEESE.debug.get() || Features.MOD_SETTINGS.debug.get();
            boolean wantCrystal = Features.CRYSTAL_PATH.debug.get() || Features.MOD_SETTINGS.debug.get();
            for (String raw : message.getString().split("\n")) {
                String line = Text.strip(raw);
                // Debug aid: log the guardian's lines and anything crystal-related so the wording can be checked.
                String lower = line.toLowerCase(Locale.ROOT);
                if (wantGuard && (lower.contains("kalhuiki") || lower.contains("jungle key"))) {
                    SkyHubClient.LOGGER.info("[guardian chat] {}", line);
                }
                if (wantCrystal && lower.contains("crystal")) {
                    SkyHubClient.LOGGER.info("[crystal chat] {}", line);
                }
                state.onChatLine(line);
            }
        });
    }
}
