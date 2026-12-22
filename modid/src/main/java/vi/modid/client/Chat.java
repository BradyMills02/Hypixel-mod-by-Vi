package vi.modid.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class Chat {
    private Chat() {}

    /** Prints a client-side-only line to the player's chat. */
    public static void say(String msg) {
        say(Component.literal(msg));
    }

    /** Same, for a line with clickable parts. */
    public static void say(Component msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("§b[Lodestone]§r ").append(msg));
        }
    }
}
