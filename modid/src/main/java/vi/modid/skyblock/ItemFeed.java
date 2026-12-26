package vi.modid.skyblock;

import java.util.function.BooleanSupplier;
import java.util.IdentityHashMap;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import vi.modid.client.SkyHubClient;
import vi.modid.lodestone.sacks.SackLedger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One place that notices items you gain, for trackers that value what you collect.
 *
 * Sacks: [Sacks] chat messages. With Personal Compactors now compacting inside the sacks, a message can hold
 * "+1 Enchanted X" and "-160 X"; both are passed on so trackers end up with the compacted item, not both.
 * Items you sell, take out or supercraft are not passed on ({@link SackLedger}).
 *
 * Inventory: only items that are really new to you count. Things that are NOT a drop:
 *  - anything moved while a menu is open (chests, wardrobe, equipment, bazaar, crafting...) or just after;
 *  - moving gear between your armor/offhand and your inventory (taking off a Tiki Mask): armor and offhand are
 *    counted together with the inventory, so the total doesn't change;
 *  - any unique item (armor, tools, accessories - anything with a SkyBlock uuid) you've had this session;
 *  - stackable items you lost in the last minute coming back (dropping and picking up your own stuff);
 *  - items taken out of your Sacks or your item stash.
 * Gains wait a moment before being reported, so a "Moved ... from your Sacks" line arriving after the item still cancels it.
 */
public final class ItemFeed {
    public enum Source { SACK, INVENTORY }

    /** amount is negative only for sack items that turned into a compacted form. */
    public interface Listener { void gained(String name, long amount, Source source); }

    private record Entry(BooleanSupplier wanted, Listener listener) {}

    private static final List<Entry> LISTENERS = new ArrayList<>();
    /** uuid by the item's (immutable) custom data object, so the NBT is only copied once per item. */
    private static final Map<CustomData, String> UUIDS = new IdentityHashMap<>();
    private static final long SETTLE_MS = 800;   // ignore changes this long after a menu closes
    private static final long HOLD_MS = 600;     // inventory gains wait this long before being reported
    private static final long REGAIN_MS = 60_000; // stackables lost this recently aren't new when they come back

    private record Pending(String name, long amount, long at) {}
    private record Loss(long amount, long at) {}

    private static final List<Pending> PENDING = new ArrayList<>();
    private static final Set<String> SEEN_UUIDS = new HashSet<>();
    private static final Map<String, Loss> LOSSES = new HashMap<>();

    private static final SackLedger LEDGER = new SackLedger(false);
    private static final long SACK_MENU_MS = 10_000; // putting items into sacks from a sack menu isn't loot
    private static final long WORLD_SETTLE_MS = 3_500; // inventory loads in pieces after changing lobby

    private static Map<String, Integer> last;
    private static long ignoreUntil, lastSackMenu;
    private static Object lastLevel;
    private static boolean debug;

    private ItemFeed() {}

    /** wanted says whether this listener is switched on; with none on, nothing is read. */
    public static void listen(BooleanSupplier wanted, Listener l) { LISTENERS.add(new Entry(wanted, l)); }

    private static boolean anyWanted() {
        for (Entry e : LISTENERS) if (e.wanted().getAsBoolean()) return true;
        return false;
    }

    public static void setDebug(boolean d) { debug = d; }

    /** A sack menu was just open, so a [Sacks] message is probably items you put in, not loot. */
    public static boolean sackMenuRecently() { return System.currentTimeMillis() - lastSackMenu < SACK_MENU_MS; }

    // ------------------------------------------------------------------ chat

    public static void onChat(Component message, String plain) {
        LEDGER.onChat(plain);
        // items that came from storage, a shop, a trade or a craft - not from the world
        if (isNotADrop(plain)) {
            log("pause: " + plain);
            pause();
            return;
        }
        if (!plain.startsWith("[Sacks]") || !anyWanted()) return;
        if (sackMenuRecently()) { log("sack message ignored: sack menu was open"); return; }
        String hover = Text.allHoverText(message);
        if (hover == null) return;
        for (SackLedger.Change e : LEDGER.read(hover)) {
            log("sack " + (e.amount() > 0 ? "+" : "") + e.amount() + " " + e.name());
            emit(e.name(), e.amount(), Source.SACK);
        }
    }

    /** Chat lines meaning items just arrived from somewhere other than a drop. */
    static boolean isNotADrop(String p) {
        return (p.startsWith("Moved ") && p.contains("from your Sack"))
                || p.contains("from your item stash") || p.contains("from your material stash")
                || p.startsWith("You withdrew") || (p.startsWith("You picked up") && p.contains("stash"))
                || p.startsWith("[Bazaar] Bought") || p.startsWith("[Bazaar] Claimed") || p.startsWith("[Bazaar] Cancelled")
                || p.startsWith("You bought back") || p.startsWith("You bought ") || p.startsWith("You Supercrafted")
                || p.startsWith("Trade completed") || p.endsWith("cancelled the trade!") || p.startsWith("You canceled your auction")
                || p.startsWith("You collected") && p.contains("auction");
    }

    // ------------------------------------------------------------------ inventory

    /** Stop counting inventory changes for a moment and drop anything waiting to be reported. */
    public static void pause() {
        PENDING.clear();
        last = null;
        ignoreUntil = System.currentTimeMillis() + SETTLE_MS;
    }

    /** Another SkyBlock profile has another inventory, and none of it was just found. */
    public static void profileChanged() {
        PENDING.clear();
        LOSSES.clear();
        last = null;
        ignoreUntil = System.currentTimeMillis() + WORLD_SETTLE_MS;
    }

    public static void tick(Minecraft mc) {
        if (mc.player == null) { last = null; PENDING.clear(); SEEN_UUIDS.clear(); LOSSES.clear(); return; }
        long now = System.currentTimeMillis();
        while (!PENDING.isEmpty() && now - PENDING.get(0).at() >= HOLD_MS) {
            Pending p = PENDING.remove(0);
            emit(p.name(), p.amount(), Source.INVENTORY);
        }
        LOSSES.values().removeIf(l -> now - l.at() > REGAIN_MS);

        if (mc.level != lastLevel) { // new lobby / island
            lastLevel = mc.level;
            last = null;
            PENDING.clear();
            ignoreUntil = now + WORLD_SETTLE_MS;
        }
        if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> cs
                && cs.getTitle().getString().contains("Sack")) lastSackMenu = now;
        if (!anyWanted()) { // nothing is tracking: forget the baseline, so turning one on starts from a fresh one
            if (mc.gui.screen() != null) ignoreUntil = now + SETTLE_MS;
            last = null;
            PENDING.clear();
            LOSSES.clear();
            return;
        }
        boolean quiet = mc.gui.screen() != null || last == null || now < ignoreUntil;
        if (mc.gui.screen() != null) ignoreUntil = now + SETTLE_MS;
        Map<String, Integer> counts = count(mc.player, quiet, now);
        if (quiet) { last = counts; return; }

        for (var e : counts.entrySet()) {
            int before = last.getOrDefault(e.getKey(), 0), d = e.getValue() - before;
            if (d > 0) {
                Loss l = LOSSES.remove(e.getKey());
                if (l != null) {
                    long back = Math.min(d, l.amount());
                    d -= (int) back;
                    if (l.amount() > back) LOSSES.put(e.getKey(), new Loss(l.amount() - back, l.at()));
                    if (back > 0) log("inventory " + back + "x " + e.getKey() + " came back (not a drop)");
                }
                if (d > 0) PENDING.add(new Pending(e.getKey(), d, now));
            }
        }
        for (var e : last.entrySet()) {
            int d = e.getValue() - counts.getOrDefault(e.getKey(), 0);
            if (d > 0) LOSSES.merge(e.getKey(), new Loss(d, now), (a, b) -> new Loss(a.amount() + b.amount(), now));
        }
        last = counts;
    }

    /**
     * Stackable items by name across inventory + armor + offhand. Unique items (with a uuid) are counted only the
     * first time we ever see them; quiet=true just records them (a menu is open, nothing counts).
     */
    private static Map<String, Integer> count(Player player, boolean quiet, long now) {
        Map<String, Integer> m = new HashMap<>();
        Inventory inv = player.getInventory();
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < Inventory.INVENTORY_SIZE && i < inv.getContainerSize(); i++) stacks.add(inv.getItem(i));
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET, EquipmentSlot.OFFHAND}) stacks.add(player.getItemBySlot(slot));
        for (ItemStack s : stacks) {
            if (s.isEmpty()) continue;
            String name = Text.name(s);
            if (name.isEmpty() || name.startsWith("SkyBlock Menu")) continue;
            if (isBait(s)) continue; // refilling bait isn't loot
            String uuid = uuid(s);
            if (!uuid.isEmpty()) {
                boolean fresh = SEEN_UUIDS.add(uuid);
                if (fresh && !quiet) { log("inventory new unique item " + name); PENDING.add(new Pending(name, 1, now)); }
                continue; // unique items never count again (taking off armor, swapping tools...)
            }
            m.merge(name, s.getCount(), Integer::sum);
        }
        return m;
    }

    private static String uuid(ItemStack s) {
        CustomData data = s.get(DataComponents.CUSTOM_DATA);
        if (data == null) return "";
        if (UUIDS.size() > 500) UUIDS.clear(); // old objects are left behind every time the server resends an item
        return UUIDS.computeIfAbsent(data, d -> Text.skyblockUuid(s));
    }

    public static boolean isBait(ItemStack s) {
        if (Text.name(s).endsWith(" Bait")) return true;
        for (String l : Text.lore(s)) if (l.startsWith("Bait Remaining")) return true;
        return false;
    }

    private static void log(String s) { if (debug) SkyHubClient.LOGGER.info("[item feed] {}", s); }

    private static void emit(String name, long amount, Source source) {
        if (amount == 0 || name.isEmpty()) return;
        for (Entry e : LISTENERS) {
            try { e.listener().gained(name, amount, source); }
            catch (RuntimeException ex) { SkyHubClient.LOGGER.warn("item feed listener failed", ex); }
        }
    }
}
