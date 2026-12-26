package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import vi.modid.diana.DianaChat;
import vi.modid.diana.GriffinOnlyFeature;
import vi.modid.diana.GriffinWatch;
import vi.modid.pets.PetText;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.TabList;
import vi.modid.skyblock.Text;

import java.util.List;
import java.util.Locale;

/**
 * Tells {@link GriffinWatch} which pet is out: from the tab list's "Pet:" lines, the summon and Autopet chat lines, and
 * the Pets menu. A pet remembered from an earlier login isn't used, since it may have changed without the mod.
 */
public final class GriffinClient {
    private static final long LONGEST_FIGHT_MS = 5 * 60_000;
    private static final double FIGHT_RANGE = 40;

    private static GriffinOnlyFeature feature;
    private static final GriffinWatch watch = new GriffinWatch();
    private static int ticks;
    private static long mobAt; // when you last dug up a mob
    private static boolean shows = true;

    private GriffinClient() {}

    public static void register(GriffinOnlyFeature f) {
        feature = f;
        ChatFeed.register((message, overlay) -> { if (!overlay) onChat(Text.strip(message.getString()).trim()); });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> { watch.forget(); mobAt = 0; }));
        ClientTickEvents.END_CLIENT_TICK.register(GriffinClient::tick);
    }

    /** False while Diana panels, markers, hints and glow should stay hidden. */
    public static boolean shows() { return shows; }

    /** The pet the Pets menu shows as the one you have out. */
    static void seenInMenu(String pet) { watch.pet(pet, System.currentTimeMillis()); }

    private static void onChat(String line) {
        long now = System.currentTimeMillis();
        String pet = PetText.chat(line);
        if (pet != null) { watch.pet(pet, now); return; }
        if (line.startsWith("Your profile was changed to")) { watch.forget(); return; }
        DianaChat.Event e = DianaChat.parse(line);
        if (e == null || e.kind() == DianaChat.Kind.DROP && !e.dugOut()) return; // drops can come from someone else's mob
        watch.doingDiana(now);
        if (e.kind() == DianaChat.Kind.MOB) mobAt = now;
    }

    private static void tick(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (mc.player != null && mc.level != null && ++ticks % 20 == 0) {
            List<String> tab = TabList.section(TabList.lines(mc), "Pet", 1);
            if (!tab.isEmpty()) {
                String first = tab.get(0);
                if (PetText.item(first) != null) watch.pet(first, now);
                else if (first.equalsIgnoreCase("None") || first.toLowerCase(Locale.ROOT).startsWith("no pet")) watch.pet("", now);
            }
            if (mobAt != 0 && now - mobAt < LONGEST_FIGHT_MS && dianaMobNear(mc)) watch.doingDiana(now);
        }
        boolean before = shows;
        shows = feature == null || !feature.isEnabled() || watch.shows(now, Math.round(feature.keepSec.get() * 1000));
        if (before != shows && feature.debug.get())
            SkyHubClient.LOGGER.info("[griffin check] Diana {}, pet known: {}", shows ? "shown" : "hidden", watch.known());
    }

    private static boolean dianaMobNear(Minecraft mc) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getCustomName() == null || e.distanceToSqr(mc.player) > FIGHT_RANGE * FIGHT_RANGE) continue;
            String tag = Text.strip(e.getCustomName().getString());
            if (DianaChat.mobInTag(tag) != null && !DianaChat.isDeadTag(tag)) return true;
        }
        return false;
    }
}
