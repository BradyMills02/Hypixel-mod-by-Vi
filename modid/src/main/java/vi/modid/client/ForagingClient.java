package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.foraging.ForagingChat;
import vi.modid.foraging.ForagingFeature;
import vi.modid.foraging.ForagingStats;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ItemFeed;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;
import vi.modid.tracker.TrackerUi;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static vi.modid.hud.Panel.*;

/** Minecraft-facing glue for the Foraging Tracker: island, axe swings, Tree Gift chat, items, HUD panel. */
public final class ForagingClient {
    private static ForagingFeature feature;
    private static final ForagingChat CHAT = new ForagingChat();
    private static long lastAxe;
    private static ItemStack icon;

    private ForagingClient() {}

    public static void register(ForagingFeature f) {
        feature = f;

        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay || !feature.isEnabled()) return;
            String plain = Text.strip(message.getString());
            boolean wasInGift = CHAT.inGift();
            List<ForagingChat.Event> events = CHAT.feed(plain, Text.hoverText(message), System.currentTimeMillis());
            if (feature.debug.get() && (wasInGift || CHAT.inGift() || !events.isEmpty()))
                SkyHubClient.LOGGER.info("[foraging chat] '{}' -> {}", plain, events);
            for (ForagingChat.Event e : events) feature.tracker().onEvent(e, System.currentTimeMillis());
        });

        ItemFeed.listen(() -> feature.isEnabled(), (name, amount, source) -> {
            if (!feature.isEnabled()) return;
            var fish = vi.modid.core.Features.FISHING; // cast your rod since you last chopped: the Fishing Tracker counts it
            if (fish != null && fish.active() && fish.tracker().lastActivity() > feature.tracker().lastActivity()) return;
            long now = System.currentTimeMillis();
            if (amount > 0 && now - lastAxe < 60_000) feature.tracker().activity(now); // a gain while chopping keeps the clock going
            feature.tracker().onItem(name, amount, now, feature.lootWindowMs());
        });

        ClientTickEvents.END_CLIENT_TICK.register(ForagingClient::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> feature.saveOnExit());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> feature.saveOnExit());

        HudManager.register(new HudWidget("Foraging Tracker", f.hudX, f.hudY, f.hudScale,
                () -> f.isEnabled() && f.showPanel.get() && visibleNow(), ForagingClient::content).interactive()
                .where(HudWidget.Where.FORAGING).when(HudWidget.When.FORAGING));
    }

    private static boolean visibleNow() {
        long now = System.currentTimeMillis();
        return !feature.tracker().island().isEmpty()
                && (now - lastAxe < 60_000 || feature.tracker().recently(now, Math.max(feature.lootWindowMs(), 10 * 60_000)));
    }

    private static void tick(Minecraft mc) {
        feature.tick();
        if (!feature.isEnabled() || mc.player == null) return;
        feature.tracker().setIsland(feature.trackedIsland(SkyBlockLocation.isGalatea(), SkyBlockLocation.isTorrhus(), SkyBlockLocation.isPark()));
        ItemStack held = mc.player.getMainHandItem();
        if (isAxe(held)) {
            long now = System.currentTimeMillis();
            lastAxe = now;
            if (mc.options.keyAttack.isDown() && mc.gui.screen() == null) feature.tracker().activity(now); // chopping
        }
    }

    /**
     * A foraging axe: SkyBlock ends its lore with "... AXE". Farming tools and swords that look like an axe do not.
     * Huntaxes do too, but they are weapons for hitting mobs: their lore says "Hunting Tool".
     */
    static boolean isAxe(ItemStack s) { return Text.itemTypeIs(s, "AXE") && !Text.lore(s).contains("Hunting Tool"); }

    // ------------------------------------------------------------------ HUD

    private static HudWidget.Content content(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.IRON_AXE);
        ForagingFeature.Summary sum = feature.current();
        ForagingStats s = sum.stats();
        Panel p = new Panel("Foraging", LIME, icon);
        p.tag(sum.island(), null);
        long now = System.currentTimeMillis();
        long active = s.activeMs + feature.tracker().pendingMs(sum.island(), now);

        if (!s.started()) {
            if (preview) {
                p.line("Enchanted Fig Log", 0xFF55FF55, "x214", AQUA, "1.07M", ORANGE)
                 .line("Stretching Sticks", 0xFF55FF55, "x3", AQUA, "180K", ORANGE)
                 .divider()
                 .line("Tree Gifts", LABEL, "41", WHITE, "58/h", GRAY)
                 .line("Forest Whispers", LABEL, "8,200", AQUA, "11.6K/h", GRAY)
                 .line("Profit", LABEL, "1.25M", GREEN, "1.77M/h", GRAY)
                 .line("Time", LABEL, "42m 10s", WHITE, "", GRAY);
            } else {
                p.note("Start chopping to track.", GRAY);
            }
            return footer(p).build();
        }

        int max = (int) Math.round(feature.maxLines.get());
        List<ForagingFeature.ItemLine> items = sum.items();
        for (int i = 0; i < items.size() && i < max; i++) {
            ForagingFeature.ItemLine l = items.get(i);
            p.line(l.name(), Text.rarityColor(ItemPricer.tier(l.name())), "x" + Text.count(l.count()), AQUA,
                    l.priced() ? Text.coins(l.value()) + (l.npc() ? " npc" : "") : "n/a", l.priced() ? ORANGE : RED);
        }
        if (items.size() > max && max > 0) p.line("+" + (items.size() - max) + " more", GRAY, "", GRAY, "", GRAY);
        if (!items.isEmpty()) p.divider();
        if (!ItemPricer.pricesLoaded()) p.note(ItemPricer.priceStatus(), RED);

        long gifts = s.treeTotal();
        if (gifts > 0) {
            p.line("Tree Gifts", LABEL, Text.count(gifts), WHITE, Text.rate(gifts, active, false), GRAY);
            p.line("Whole Trees", LABEL, String.format(Locale.ROOT, "%.1f", s.wholeTreeTotal()), WHITE, Text.rate(s.wholeTreeTotal(), active, false), GRAY);
        }
        for (var e : s.whispers.entrySet())
            p.line(e.getKey(), LABEL, Text.count(e.getValue()), AQUA, Text.rate(e.getValue(), active, false), GRAY);
        if (s.hotfXp > 0) p.line("HOTF XP", LABEL, Text.count(s.hotfXp), WHITE, Text.rate(s.hotfXp, active, false), GRAY);
        if (!s.bonus.isEmpty()) {
            List<Map.Entry<String, Long>> b = new ArrayList<>(s.bonus.entrySet());
            b.sort(Map.Entry.<String, Long>comparingByValue().reversed());
            long n = b.stream().mapToLong(Map.Entry::getValue).sum();
            p.line("Bonus Gifts", LABEL, Text.count(n), PURPLE, "", GRAY);
            for (int i = 0; i < b.size() && i < 4; i++)
                p.line("  " + b.get(i).getKey(), Text.rarityColor(ItemPricer.tier(b.get(i).getKey())), Text.count(b.get(i).getValue()), WHITE, "", GRAY);
        }
        if (!s.mobs.isEmpty()) {
            long n = s.mobs.values().stream().mapToLong(Long::longValue).sum();
            p.line("Tree Mobs", LABEL, Text.count(n), RED, Text.rate(n, active, false), GRAY);
        }
        p.line("Profit", LABEL, Text.coins(sum.profit()), GREEN, Text.rate(sum.profit(), active, true), GRAY);
        p.line("Time", LABEL, Text.duration(active), WHITE, feature.tracker().isPaused(now) ? "Paused" : "", GRAY);
        return footer(p).build();
    }

    private static Panel footer(Panel p) {
        return TrackerUi.footer(p, feature.view, feature.resetArm, feature::resetSession);
    }
}
