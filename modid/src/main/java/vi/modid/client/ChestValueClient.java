package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import vi.modid.dungeons.ChestValueFeature;
import vi.modid.dungeons.DungeonProfitLogic;
import vi.modid.dungeons.DungeonRun;
import vi.modid.dungeons.KismetLog;
import vi.modid.hunting.ShardData;
import vi.modid.items.ItemBreakdown;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.LowestBinPrices;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Dungeon reward chest value. A reward chest menu is titled "Wood" or "Wood Chest" ... "Bedrock" (also when opened from
 * Croesus). Every item in it is priced (Bazaar first, then auction lowest BIN). Essence shows as "Wither Essence x20"
 * (no number means one), shards as "Scarf Shard x2", and enchanted books are priced by the enchantment stored on the
 * item. The cost comes from the "Open Reward Chest" button's lore ("FREE" or "250,000 Coins"). Titles and names as
 * other open-source mods describe them; the debug toggle logs every item and its lore.
 */
public final class ChestValueClient {
    private static final Pattern CHEST_TITLE = Pattern.compile("^(?:Wood|Gold|Diamond|Emerald|Obsidian|Bedrock)( Chest)?$");
    private static final Pattern ESSENCE = Pattern.compile("^(\\w+) Essence(?: x(\\d+))?$");
    private static final Pattern SHARD = Pattern.compile("^(.+?) Shard(?: x(\\d+))?$");
    private static final Pattern COINS = Pattern.compile("^([\\d,]+) Coins$");

    private static ChestValueFeature feature;
    private static ItemStack icon;
    private static String lastLogged = "";
    /** Title of the open chest while it can still be rerolled, else null. */
    private static String freshChest;

    /** Told the Kismet Feather price (0 = unknown) each time a reward chest is rerolled. */
    private static final List<DoubleConsumer> rerollListeners = new ArrayList<>();

    public static void onReroll(DoubleConsumer l) { rerollListeners.add(l); }

    /** True for a reward chest's title, also while its buttons have not arrived yet. */
    public static boolean isChestTitle(String title) { return CHEST_TITLE.matcher(title).matches(); }

    /**
     * The open reward chest if it can still be bought, for Dungeon Profit; null otherwise. The cost includes the
     * Dungeon Chest Key when the open button asks for one.
     */
    public static DungeonProfitLogic.Chest openChest() {
        AbstractContainerScreen<?> cs = chestMenu();
        if (cs == null) return null;
        double cost = cost(cs);
        if (cost < 0) return null;
        if (feature.debug.get()) items(cs); // logs the menu
        // copies, so it can be priced again after the menu is gone
        List<ItemStack> stacks = new ArrayList<>();
        for (Slot slot : cs.getMenu().slots)
            if (!(slot.container instanceof Inventory) && !isFiller(slot.getItem())) stacks.add(slot.getItem().copy());
        if (stacks.isEmpty()) return null;
        boolean needsKey = Text.lore(button(cs, "Open Reward Chest")).stream()
                .anyMatch(l -> DungeonRun.clean(l).equalsIgnoreCase("Dungeon Chest Key"));
        return chest(title(cs).replace(" Chest", ""), stacks, needsKey, cost, System.currentTimeMillis());
    }

    private static DungeonProfitLogic.Chest chest(String type, List<ItemStack> stacks, boolean needsKey, double coins, long seen) {
        double total = 0, cost = coins;
        int unpriced = 0;
        for (ItemStack st : stacks) {
            double v = value(st);
            total += v;
            if (v <= 0) unpriced++;
        }
        if (needsKey) {
            double key = ItemPricer.bazaar().price("DUNGEON_CHEST_KEY", false); // bought, so no Bazaar tax
            if (key > 0) cost += key; else unpriced++;
        }
        return new DungeonProfitLogic.Chest(type, total, unpriced, cost, seen,
                () -> chest(type, stacks, needsKey, coins, seen));
    }

    /** Kismet Feather price, 0 if not known. */
    public static double featherPrice() {
        double price = ItemPricer.bazaar().price("KISMET_FEATHER", false);
        return price > 0 ? price : LowestBinPrices.SHARED.price("KISMET_FEATHER");
    }

    private record Priced(String name, int count, double value) {}

    private ChestValueClient() {}

    public static void register(ChestValueFeature f) {
        feature = f;
        f.kismetLog.init();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            watchReroll(mc);
            if (feature.isEnabled() && chestMenu() != null) {
                ItemPricer.tickShared();
                if (feature.lowestBin.get()) LowestBinPrices.SHARED.tick();
            }
        });
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> onTooltip(stack, lines));
        HudManager.register(new HudWidget("Reward Chest Value", f.x, f.y, f.scale,
                () -> f.isEnabled() && chestMenu() != null, ChestValueClient::panel)
                .interactive().where(HudWidget.Where.DUNGEONS).when(HudWidget.When.DUNGEON));
    }

    /**
     * A reroll is seen when the "Reroll Chest" button of the chest you are looking at starts saying "You already
     * rerolled a chest!". The reading is dropped when the menu closes or changes, so opening a chest that was
     * rerolled earlier never counts.
     */
    private static void watchReroll(Minecraft mc) {
        AbstractContainerScreen<?> cs = chestMenu();
        if (cs == null) {
            // a menu whose items haven't arrived yet isn't "closed": the button may still be on its way
            Screen s = mc.gui.screen();
            if (!(s instanceof AbstractContainerScreen<?> other) || !title(other).equals(freshChest)) freshChest = null;
            return;
        }
        ItemStack button = button(cs, "Reroll Chest");
        if (button == null) return;
        boolean used = String.join(" ", Text.lore(button)).contains("You already rerolled a chest!");
        String title = title(cs);
        if (!used) {
            freshChest = title;
        } else {
            if (title.equals(freshChest)) {
                double price = featherPrice();
                if (feature.isEnabled() && feature.kismet.get()) feature.kismetLog.reroll(price);
                for (DoubleConsumer l : rerollListeners) l.accept(price);
            }
            freshChest = null;
        }
    }

    private static AbstractContainerScreen<?> chestMenu() {
        Screen s = Minecraft.getInstance().gui.screen();
        if (!(s instanceof AbstractContainerScreen<?> cs)) return null;
        Matcher m = CHEST_TITLE.matcher(title(cs));
        if (!m.matches()) return null;
        // a bare "Gold" or "Diamond" title could be some other menu, so it also needs the chest's own button
        return m.group(1) != null || button(cs, "Open Reward Chest") != null ? cs : null;
    }

    private static String title(AbstractContainerScreen<?> cs) { return DungeonRun.clean(Text.strip(cs.getTitle().getString())); }

    private static String name(ItemStack st) { return DungeonRun.clean(Text.name(st)); }

    private static ItemStack button(AbstractContainerScreen<?> cs, String name) {
        for (Slot s : cs.getMenu().slots)
            if (!(s.container instanceof Inventory) && name(s.getItem()).equalsIgnoreCase(name)) return s.getItem();
        return null;
    }

    private static boolean isFiller(ItemStack st) {
        String n = name(st);
        return st.isEmpty() || n.isEmpty() || n.isBlank()
                || st.is(Items.ARROW) || st.is(Items.BARRIER)
                || n.equalsIgnoreCase("Open Reward Chest") || n.startsWith("Reroll ") || n.equalsIgnoreCase("Close") || n.equalsIgnoreCase("Go Back");
    }

    /** Value of one stack (all of it), 0 if unknown. */
    private static double value(ItemStack st) {
        String name = name(st);
        int count = Math.max(1, st.getCount());
        Matcher e = ESSENCE.matcher(name);
        if (e.matches()) {
            String id = "ESSENCE_" + e.group(1).toUpperCase(Locale.ROOT);
            return bazaar(id) * (e.group(2) != null ? Double.parseDouble(e.group(2).replace(",", "")) : count);
        }
        Matcher sh = SHARD.matcher(name);
        if (sh.matches()) {
            ShardData.Shard shard = ShardData.get().byName(sh.group(1));
            String id = shard != null ? shard.bazaarId : "SHARD_" + sh.group(1).toUpperCase(Locale.ROOT).replace(' ', '_');
            double each = bazaar(id);
            if (each > 0) return each * (sh.group(2) != null ? Integer.parseInt(sh.group(2)) : count);
        }
        String id = Text.skyblockId(st);
        if (st.is(Items.ENCHANTED_BOOK) || id.equals("ENCHANTED_BOOK") || name.startsWith("Enchanted Book")) {
            CustomData data = st.get(DataComponents.CUSTOM_DATA);
            CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
            CompoundTag enchants = tag.getCompoundOrEmpty("enchantments");
            if (enchants.size() > 1) {
                double best = 0;
                for (String key : enchants.keySet()) {
                    String one = "ENCHANTMENT_" + key.toUpperCase(Locale.ROOT) + "_" + enchants.getIntOr(key, 0);
                    double p = bazaar(one);
                    if (p <= 0 && feature.lowestBin.get()) p = LowestBinPrices.SHARED.price(one);
                    best = Math.max(best, p);
                }
                return best * count;
            }
            id = data == null ? "" : ItemBreakdown.bazaarId(tag);
            if (id.isEmpty() || id.equals("ENCHANTED_BOOK")) {
                List<String> lore = Text.lore(st);
                id = lore.isEmpty() ? "" : ItemPricer.idFor(DungeonRun.clean(lore.get(0)));
            }
        }
        if (id.equals("PET")) { // every pet shares this id: its price is listed by type and rarity
            CustomData data = st.get(DataComponents.CUSTOM_DATA);
            id = data == null ? id : DungeonProfitLogic.petPriceId(data.copyTag().getStringOr("petInfo", ""));
        }
        if (id.isEmpty()) id = ItemPricer.idFor(name);
        double each = bazaar(id);
        if (each <= 0 && feature.lowestBin.get()) each = LowestBinPrices.SHARED.price(id);
        return each * count;
    }

    /** What selling one on the Bazaar brings in, after tax. */
    private static double bazaar(String id) {
        return ItemPricer.bazaar().price(id, feature.sellOffer.get()) * (1 - vi.modid.core.Features.MOD_SETTINGS.taxFraction());
    }

    /** Coins to open the chest, 0 if free, -1 if the button doesn't say. */
    private static double cost(AbstractContainerScreen<?> cs) {
        ItemStack open = button(cs, "Open Reward Chest");
        if (open == null) return -1;
        for (String raw : Text.lore(open)) {
            String l = DungeonRun.clean(raw);
            if (l.equalsIgnoreCase("FREE")) return 0;
            Matcher m = COINS.matcher(l);
            if (m.matches()) return Text.amount(m.group(1));
        }
        return -1;
    }

    private static List<Priced> items(AbstractContainerScreen<?> cs) {
        List<Priced> out = new ArrayList<>();
        StringBuilder log = feature.debug.get() ? new StringBuilder() : null;
        for (Slot s : cs.getMenu().slots) {
            if (s.container instanceof Inventory) continue;
            ItemStack st = s.getItem();
            if (log != null && !st.isEmpty()) log.append("\n  slot ").append(s.index).append(": '").append(Text.name(st))
                    .append("' x").append(st.getCount()).append(" id=").append(Text.skyblockId(st))
                    .append(" pet=").append(st.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getStringOr("petInfo", ""))
                    .append(" lore=").append(String.join(" / ", Text.lore(st)));
            if (isFiller(st)) continue;
            out.add(new Priced(name(st), st.getCount(), value(st)));
        }
        if (log != null) {
            String l = log.toString();
            if (!l.equals(lastLogged)) { lastLogged = l; SkyHubClient.LOGGER.info("[dungeon] reward chest '{}':{}", title(cs), l); }
        }
        out.sort(Comparator.comparingDouble(Priced::value).reversed());
        return out;
    }

    private static void onTooltip(ItemStack stack, List<Component> lines) {
        if (feature == null || !feature.isEnabled() || !feature.tooltip.get() || stack.isEmpty() || isFiller(stack)) return;
        if (chestMenu() == null) return;
        double v = value(stack);
        lines.add(Component.literal("Worth: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(v > 0 ? Text.coins(v) : "unknown").withStyle(v > 0 ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY)));
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.ENDER_CHEST);
        Panel p = new Panel("Chest Value", GOLD, icon);
        if (preview) {
            p.line("Necron's Handle", WHITE, "", WHITE, "520M", GOLD);
            p.line("Wither Essence x20", WHITE, "", WHITE, "60.0K", GOLD);
            p.divider();
            p.line("Total", LABEL, "", WHITE, "520.06M", GOLD);
            p.line("Cost", LABEL, "", WHITE, "4.00M", RED);
            p.line("Profit", LABEL, "", WHITE, "516.06M", GREEN);
            if (feature.kismet.get()) rerollLines(p);
            return p.build();
        }
        AbstractContainerScreen<?> cs = chestMenu();
        if (cs == null) return null;
        double total = 0;
        boolean unknown = false;
        for (Priced it : items(cs)) {
            total += it.value();
            if (it.value() <= 0) unknown = true;
            String label = it.count() > 1 && !it.name().matches(".* x\\d+") ? it.name() + " x" + it.count() : it.name();
            p.line(label, WHITE, "", WHITE, it.value() > 0 ? Text.coins(it.value()) : "?", it.value() > 0 ? GOLD : GRAY);
        }
        if (p.isEmpty()) return null;
        double cost = cost(cs);
        p.divider();
        p.line("Total", LABEL, "", WHITE, Text.coins(total) + (unknown ? "+" : ""), GOLD);
        if (cost >= 0) {
            p.line("Cost", LABEL, "", WHITE, cost == 0 ? "FREE" : Text.coins(cost), RED);
            double profit = total - cost;
            boolean ready = ItemPricer.pricesLoaded();
            p.line("Profit", LABEL, "", WHITE, ready ? Text.coins(profit) : "...", !ready ? GRAY : profit >= 0 ? GREEN : RED);
        }
        if (feature.kismet.get()) rerollLines(p);
        if (!ItemPricer.pricesLoaded()) p.note(ItemPricer.priceStatus(), GRAY);
        else if (feature.lowestBin.get() && !LowestBinPrices.SHARED.isLoaded()) p.note(LowestBinPrices.SHARED.status(), GRAY);
        return p.build();
    }

    private static void rerollLines(Panel p) {
        p.divider();
        rerollLine(p, "Rerolls (session)", feature.kismetLog.session);
        rerollLine(p, "Rerolls (total)", feature.kismetLog.total());
    }

    private static void rerollLine(Panel p, String label, KismetLog.Totals t) {
        String cost = t.rerolls == 0 ? "" : Text.coins(t.coins) + (t.unpriced > 0 ? "+" : "");
        p.line(label, LABEL, t.rerolls + (t.rerolls == 1 ? " feather" : " feathers"), WHITE, cost, RED);
    }
}
