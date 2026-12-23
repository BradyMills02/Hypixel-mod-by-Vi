package vi.modid.core;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import vi.modid.client.Chat;
import vi.modid.client.SkyHubClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Copying to the clipboard. Very large text crashes the game on Minecraft 26.3, so that goes to a file instead.
 */
public final class Clipboard {
    private static final int LIMIT = 60_000;

    private Clipboard() {}

    /** True if it is on the clipboard; false if it went to a file (or failed), which the player is told about. */
    public static boolean copy(String text) {
        if (text.getBytes(StandardCharsets.UTF_8).length <= LIMIT) {
            Minecraft.getInstance().keyboardHandler.setClipboard(text);
            return true;
        }
        Path file = FabricLoader.getInstance().getConfigDir().resolve("skyhub_copied.txt");
        try {
            SafeFiles.write(file, text);
            Chat.say("Too big for the clipboard, so it was saved to config/skyhub_copied.txt instead.");
        } catch (IOException e) {
            SkyHubClient.LOGGER.warn("Could not write {}", file, e);
            Chat.say("Too big for the clipboard, and saving it to a file failed.");
        }
        return false;
    }
}
