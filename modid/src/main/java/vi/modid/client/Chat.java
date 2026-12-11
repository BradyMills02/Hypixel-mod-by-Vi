package vi.modid.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class Chat {
    private Chat() {}

    /** Prints a client-side-only line to the player's chat. */
    public static void say(String msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal("§b[Mod by Vi]§r " + msg));
    }
}
