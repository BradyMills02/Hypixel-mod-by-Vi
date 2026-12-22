package vi.modid.crystalhollows;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import vi.modid.client.Chat;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Features;
import vi.modid.core.Setting;
import vi.modid.skyblock.TabList;
import vi.modid.skyblock.Text;

import java.util.Locale;
import java.util.function.Supplier;

/** Wires the Crystal Hollows state to the game's tick and chat events. */
public final class CrystalHollowsClient {
    private CrystalHollowsClient() {}

    public static void register(KeyMapping.Category category) {
        CrystalHollowsState state = Features.CH_STATE;

        // /lodestone scan: record the blocks around you, so the same spot can be found in any lobby.
        BlockScans scans = Features.CRYSTAL_PATH.scans;
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("lodestone").then(ClientCommands.literal("scan")
                        .then(ClientCommands.literal("list").executes(ctx -> {
                            scans.list();
                            return 1;
                        }))
                        .then(ClientCommands.literal("remove")
                                .then(ClientCommands.argument("name", StringArgumentType.greedyString()).executes(ctx -> {
                                    scans.remove(StringArgumentType.getString(ctx, "name"));
                                    return 1;
                                })))
                        .then(ClientCommands.argument("name", StringArgumentType.greedyString()).executes(ctx -> {
                            scans.record(StringArgumentType.getString(ctx, "name"));
                            return 1;
                        })))));
        ClientTickEvents.END_CLIENT_TICK.register(scans::tick);

        // /lodestone jungle: switch the key requirement off and on for testing.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("lodestone").then(ClientCommands.literal("jungle").executes(ctx -> {
                    Features.JUNGLE_CHEESE.toggleRequireKey();
                    return 1;
                })).then(ClientCommands.literal("tab").executes(ctx -> {
                    copyTab(Minecraft.getInstance());
                    return 1;
                }))));
        ClientTickEvents.END_CLIENT_TICK.register(state::tick);

        // Route: update each tick, offer /warp cn on a key, and show the hint on screen.
        KeyMapping warpKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.modbyvi.warp_cn", InputConstants.Type.KEYBOARD, InputConstants.KEY_N, category));
        Features.CRYSTAL_PATH.warpKeybind.attach(warpKey);
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            Features.CRYSTAL_PATH.tick(mc);
            while (warpKey.consumeClick()) Features.CRYSTAL_PATH.warpKey(mc);
        });
        CrystalPathFeature route = Features.CRYSTAL_PATH;
        HudManager.register(new HudWidget("Warp Hint", route.hintX, route.hintY, route.hintScale,
                () -> route.warpText() != null, preview -> {
                    String text = preview ? "Warp now" : route.warpText();
                    if (text == null) return null;
                    Font font = Minecraft.getInstance().font;
                    int w = font.width(text) + 6;
                    return new HudWidget.Content() {
                        public int width() { return w; }
                        public int height() { return 12; }
                        public void draw(GuiGraphicsExtractor g) { g.text(font, text, 3, 2, 0xFF4FC3F7); }
                    };
                }).where(HudWidget.Where.MINING).when(HudWidget.When.MINING));
        line("Next Stop", route.nextX, route.nextY, route.nextScale, route::nextText,
                "Next: Mines of Divan (120m)", 0xFFFFFFFF);
        line("Mining Route", route.miningX, route.miningY, route.miningScale, route::miningText,
                "Mining route to Mines of Divan, dig the pink parts", CrystalPathFeature.DIG);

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
                Features.CRYSTAL_PATH.onChatLine(line);
            }
        });
    }

    /** A movable one line piece of screen text that shows while it has something to say. */
    private static void line(String name, Setting.Slider x, Setting.Slider y, Setting.Slider scale,
                             Supplier<String> live, String sample, int color) {
        HudManager.register(new HudWidget(name, x, y, scale, () -> live.get() != null, preview -> {
            String text = preview ? sample : live.get();
            if (text == null) return null;
            Font font = Minecraft.getInstance().font;
            int w = font.width(text) + 6;
            return new HudWidget.Content() {
                public int width() { return w; }
                public int height() { return 12; }
                public void draw(GuiGraphicsExtractor g) { g.text(font, text, 3, 2, color); }
            };
        }).where(HudWidget.Where.MINING).when(HudWidget.When.MINING));
    }

    /** /lodestone tab: the whole tab list to the clipboard and the log, so it can be pasted for checking. */
    private static void copyTab(Minecraft mc) {
        java.util.List<String> lines = TabList.all(mc);
        if (lines.isEmpty()) {
            Chat.say("The tab list is empty.");
            return;
        }
        for (String line : lines) SkyHubClient.LOGGER.info("[tab dump] {}", line);
        mc.keyboardHandler.setClipboard(String.join("\n", lines));
        Chat.say("Tab list copied, paste it into the chat");
    }
}
