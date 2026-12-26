package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import vi.modid.fishing.FishingChat;
import vi.modid.fishing.FishingFeature;
import vi.modid.fishing.FishingTracker;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.skyblock.ItemFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Minecraft-facing glue for the Fishing Tracker: casts, bobber medium, bait, chat, items, HUD panels. */
public final class FishingClient {
    private static final Pattern BAIT_LEFT = Pattern.compile("^Bait Remaining: ([\\d,]+)");
    private static final Pattern TROPHY_ARMOR = Pattern.compile("^(?:(?:BRONZE|SILVER|GOLD|DIAMOND)_HUNTER|EMBER)_(?:HELMET|CHESTPLATE|LEGGINGS|BOOTS)$");
    private static final long TROPHY_MEMORY_MS = 10 * 60_000;
    private static final long CAST_BAIT_LINK_MS = 4_000;
    private static final int LAND_WAIT_TICKS = 60; // a bobber that isn't in water or lava by now won't be

    private static FishingFeature feature;
    private static int ticks, lastHookId = -1, hookTicks;
    private static boolean lava;
    private static boolean castWaiting; // thrown but not counted yet: what it lands in decides the fishing type
    private static long lastCast, lastTrophyFish, lastTrophyFrog, lastRodHeld;
    private static Map<String, Long> lastBait;
    private static final Map<String, Long> lastBaitUse = new HashMap<>();
    private static boolean trophyArmor;
    private static String lastIsland = "";                        // the last island we were sure about
    private static boolean tabShowsArea;
    private static String pileArea = "Unknown", autoType = "Water"; // where and what you last fished

    private FishingClient() {}

    public static void register(FishingFeature f) {
        feature = f;

        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay || !feature.isEnabled()) return;
            String plain = Text.strip(message.getString());
            FishingChat.Event e = FishingChat.parse(plain);
            if (e == null) return;
            long now = System.currentTimeMillis();
            if (feature.debug.get()) SkyHubClient.LOGGER.info("[fishing chat] '{}' -> {}", plain, e);
            if (e.kind() == FishingChat.Kind.TROPHY) { if (e.frog()) lastTrophyFrog = now; else lastTrophyFish = now; }
            feature.tracker().activity(now);
            updateBucket(); // so a trophy or a new island switches the bucket before it's counted
            feature.tracker().onChat(e, now);
        });

        ItemFeed.listen(() -> feature.isEnabled(), (name, amount, source) -> {
            if (!feature.isEnabled()) return;
            var wood = vi.modid.core.Features.FORAGING; // chopped since your last cast: the Foraging Tracker counts it
            if (wood != null && wood.active() && wood.tracker().lastActivity() > feature.tracker().lastActivity()) return;
            feature.tracker().onItem(name, amount, source == ItemFeed.Source.SACK, System.currentTimeMillis(), feature.lootWindowMs());
        });

        ClientTickEvents.END_CLIENT_TICK.register(FishingClient::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> feature.saveOnExit());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> feature.saveOnExit());

        HudManager.register(new HudWidget("Fishing Profit", f.profitX, f.profitY, f.profitScale,
                () -> f.isEnabled() && f.showProfit.get() && visibleNow(), preview -> FishingHud.profit(f, preview)).interactive()
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.FISHING));
        HudManager.register(new HudWidget("Sea Creatures & Bait", f.creatureX, f.creatureY, f.creatureScale,
                () -> f.isEnabled() && f.showCreatures.get() && visibleNow(), preview -> FishingHud.creatures(f, preview)).interactive()
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.FISHING));
    }

    /** Panels show while you're fishing, holding a rod, or for 10 minutes after. */
    static boolean visibleNow() {
        long now = System.currentTimeMillis();
        return feature.tracker().fishingRecently(now, Math.max(feature.lootWindowMs(), 10 * 60_000)) || now - lastRodHeld < 60_000;
    }

    private static void tick(Minecraft mc) {
        feature.tick();
        if (!feature.isEnabled() || mc.player == null) { lastHookId = -1; castWaiting = false; lastBait = null; return; }
        long now = System.currentTimeMillis();
        ticks++;

        boolean rod = isRod(mc.player.getMainHandItem());
        if (rod) lastRodHeld = now;

        watchBobber(mc.player.fishing, rod, now);

        if (ticks % 10 == 0) {
            trophyArmor = false;
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                if (TROPHY_ARMOR.matcher(Text.skyblockId(mc.player.getItemBySlot(slot))).matches()) { trophyArmor = true; break; }
            }
            watchIsland(now);
            updateBucket();
            if (!castWaiting || mc.gui.screen() != null) readBait(mc, now); // bait goes with the cast, into the same pile
        }
    }

    /**
     * A real fishing rod: SkyBlock ends its lore with "... FISHING ROD". A Grappling Hook (which throws a bobber too) and
     * the whips are also Minecraft fishing rods, but their last line says something else.
     */
    static boolean isRod(ItemStack s) { return Text.itemTypeIs(s, "FISHING ROD", "FISHING WEAPON"); }

    /** The island you're on, "" while it isn't known. A tab list that never shows it is replaced by Hypixel's own location. */
    static String island() {
        if (!SkyBlockLocation.island().isEmpty()) { tabShowsArea = true; return SkyBlockLocation.islandKey(); }
        String map = tabShowsArea ? null : vi.modid.lodestone.HypixelLocation.currentMap(); // empty for a moment after a warp
        return map == null ? "" : map;
    }

    /**
     * Casts: every new bobber entity is a cast, if a real rod threw it. It counts once it has settled in water or lava,
     * so the first cast after switching between the two goes into the right pile.
     */
    private static void watchBobber(FishingHook hook, boolean rod, long now) {
        if (hook == null) { countCast(now); lastHookId = -1; return; } // reeled in
        if (hook.getId() != lastHookId) {
            countCast(now); // reeled in and thrown again within one tick
            lastHookId = hook.getId();
            hookTicks = 0;
            castWaiting = rod;
            if (rod) lastCast = now;
        }
        if (!castWaiting || ++hookTicks < 10) return;
        boolean inLava = hook.isInLava();
        if (inLava || hook.isInWater()) { lava = inLava; countCast(now); }
        else if (hookTicks >= LAND_WAIT_TICKS) countCast(now);
    }

    /** Counts the cast that was waiting, if there is one. */
    private static void countCast(long now) {
        if (!castWaiting) return;
        castWaiting = false;
        feature.tracker().activity(now);
        updateBucket();
        feature.tracker().onCast(now);
    }

    /** Going to another island ends the fishing. */
    private static void watchIsland(long now) {
        String here = island();
        if (here.isEmpty()) return;
        if (!lastIsland.isEmpty() && !here.equals(lastIsland)) feature.tracker().left(now);
        lastIsland = here;
    }

    /** The pile follows where you fish, not where you are: warping to the Hub to sell keeps the pile you were filling. */
    private static void updateBucket() {
        long now = System.currentTimeMillis();
        String type = feature.type.get();
        boolean loading = SkyBlockLocation.island().isEmpty() && !pileArea.equals("Unknown"); // the tab list is empty just after a warp
        if (!loading && !feature.tracker().hasLeft()) {
            pileArea = SkyBlockLocation.islandKey();
            autoType = feature.autoType(lava, SkyBlockLocation.isCrimsonIsle(), SkyBlockLocation.isLotusAtoll(), trophyArmor,
                    now - lastTrophyFish < TROPHY_MEMORY_MS, now - lastTrophyFrog < TROPHY_MEMORY_MS);
        }
        feature.tracker().setBucket(FishingTracker.key(pileArea, FishingFeature.AUTO.equals(type) ? autoType : type));
    }

    /** "Auto: Water" / "Trophy Fish" for the panel's type button. */
    static String typeLabel() {
        String t = FishingTracker.typeOf(feature.tracker().bucket());
        return FishingFeature.AUTO.equals(feature.type.get()) ? "Auto: " + t : t;
    }

    /**
     * Bait: SkyBlock keeps your bait in the last hotbar slot with "Bait Remaining: N" in its lore (older bait items are
     * just stacks). When the amount of a bait drops shortly after a cast, that much bait was used.
     */
    private static void readBait(Minecraft mc, long now) {
        if (mc.gui.screen() != null) { lastBait = null; return; }
        Map<String, Long> cur = new HashMap<>();
        Inventory inv = mc.player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE && i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !ItemFeed.isBait(s)) continue;
            long left = s.getCount();
            for (String l : Text.lore(s)) {
                Matcher m = BAIT_LEFT.matcher(l);
                if (m.find()) { left = Text.amount(m.group(1)); break; }
            }
            cur.merge(Text.name(s), left, Long::sum);
        }
        // SkyBlock gives back 1 bait when a cast didn't use it: undo that one
        if (lastBait != null) {
            for (var e : cur.entrySet()) {
                Long before = lastBait.get(e.getKey());
                if (before != null && e.getValue() == before + 1 && now - lastBaitUse.getOrDefault(e.getKey(), 0L) < 10_000) {
                    if (feature.debug.get()) SkyHubClient.LOGGER.info("[fishing bait] 1x {} refunded", e.getKey());
                    feature.tracker().onBait(e.getKey(), -1, now);
                }
            }
        }
        if (lastBait != null && now - lastCast <= CAST_BAIT_LINK_MS) {
            for (var e : lastBait.entrySet()) {
                long before = e.getValue(), after = cur.getOrDefault(e.getKey(), 0L);
                long used = before - after;
                // ran out completely: only trust it when there was very little left
                if (after == 0 && !cur.containsKey(e.getKey()) && before > 3) continue;
                if (used > 0 && used <= 10) {
                    if (feature.debug.get()) SkyHubClient.LOGGER.info("[fishing bait] used {}x {} ({} -> {})", used, e.getKey(), before, after);
                    feature.tracker().onBait(e.getKey(), used, now);
                    lastBaitUse.put(e.getKey(), now);
                }
            }
        }
        lastBait = cur;
    }
}
