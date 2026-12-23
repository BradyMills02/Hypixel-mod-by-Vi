package vi.modid.skyblock;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

/**
 * One early hook that hands every chat and action-bar line to all of Mod by Vi's readers.
 *
 * Why: Fabric's GAME event only fires for lines nobody hid. Chat filters in other mods (and our own Chat Cleanup)
 * hide lines in ALLOW_GAME, so a reader on GAME never saw a hidden "RARE DROP!" or sack line. This hook runs in an
 * early ALLOW_GAME phase, before any default-phase listener can hide the line, reads it, and never hides anything itself.
 *
 * A mod that hides lines with its own mixin earlier than Fabric's event is out of our reach; the "Other Mods"
 * check lists the settings to turn off for that case.
 */
public final class ChatFeed {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final List<BiConsumer<Component, Boolean>> READERS = new CopyOnWriteArrayList<>();
    private static boolean hooked;
    /** Lines seen since the game started (chat, action bar). Shown in the Other Mods check. */
    public static long chatSeen, actionBarSeen;

    private ChatFeed() {}

    /** Same shape as GAME.register: (message, overlay) where overlay = action bar. */
    public static void register(BiConsumer<Component, Boolean> reader) {
        hook();
        READERS.add(reader);
    }

    private static synchronized void hook() {
        if (hooked) return;
        hooked = true;
        Identifier early = Identifier.fromNamespaceAndPath("modbyvi", "chat_feed");
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(early, Event.DEFAULT_PHASE);
        ClientReceiveMessageEvents.ALLOW_GAME.register(early, (message, overlay) -> {
            if (overlay) actionBarSeen++; else chatSeen++;
            // real lines are far shorter; a huge one could overflow the pattern matching in a reader
            if (message.getString().length() > 1000) return true;
            for (BiConsumer<Component, Boolean> r : READERS) {
                try { r.accept(message, overlay); }
                catch (RuntimeException e) { LOGGER.warn("[chat feed] a reader failed on '{}'", message.getString(), e); }
            }
            return true;
        });
    }
}
