package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.dungeons.ChestValueFeature;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Dungeon reward chest value. A reward chest menu is titled "Wood Chest" ... "Bedrock Chest" (also when opened from
 * Croesus). Every item in it is priced (Bazaar first, then auction lowest BIN); essence shows as "Wither Essence x20"
 * and enchanted books are priced by the enchantment on their first lore line. The cost comes from the
 * "Open Reward Chest" button's lore ("Cost" then "FREE" or "250,000 Coins"). Wording from memory: the debug toggle logs
 * every item and the button lore.
 */
public final class ChestValueClient {
    private static final Pattern CHEST_TITLE = Pattern.compile("(Wood|Gold|Diamond|Emerald|Obsidian|Bedrock) Chest");
    private static final Pattern ESSENCE = Pattern.compile("^(\\w+) Essence x?(\\d+)$");
    private static final Pattern COINS = Pattern.compile("^([\\d,]+) Coins$");

    private static ChestValueFeature feature;
    private static ItemStack icon;
    private static String lastLogged = "";

    private record Priced(String name, int count, double value) {}

    private ChestValueClient() {}

    public static void register(ChestValueFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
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

    private static AbstractContainerScreen<?> chestMenu() {
        Screen s = Minecraft.getInstance().gui.screen();
        if (!(s instanceof AbstractContainerScreen<?> cs)) return null;
        return CHEST_TITLE.matcher(Text.strip(cs.getTitle().getString())).find() ? cs : null;
    }

    private static boolean isFiller(ItemStack st) {
        String n = Text.name(st);
        return st.isEmpty() || n.isEmpty() || n.isBlank()
                || st.is(Items.ARROW) || st.is(Items.BARRIER)
                || n.equalsIgnoreCase("Open Reward Chest") || n.equalsIgnoreCase("Close") || n.equalsIgnoreCase("Go Back");
    }

    /** Value of one stack (all of it), 0 if unknown. */
    private static double value(ItemStack st) {
        String name = Text.name(st);
        int count = Math.max(1, st.getCount());
        Matcher e = ESSENCE.matcher(name);
        if (e.matches()) {
            String id = "ESSENCE_" + e.group(1).toUpperCase(Locale.ROOT);
            return bazaar(id) * Integer.parseInt(e.group(2));
        }
        String id = Text.skyblockId(st);
        if (st.is(Items.ENCHANTED_BOOK) || name.equals("Enchanted Book")) {
            List<String> lore = Text.lore(st);
            if (!lore.isEmpty()) id = ItemPricer.idFor(lore.get(0));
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

    private static double cost(AbstractContainerScreen<?> cs) {
        for (Slot s : cs.getMenu().slots) {
            if (s.container instanceof Inventory) continue;
            List<String> lore = Text.lore(s.getItem());
            for (int i = 0; i < lore.size(); i++) {
                if (!lore.get(i).trim().equalsIgnoreCase("Cost")) continue;
                for (int j = i + 1; j < lore.size(); j++) {
                    String l = lore.get(j).trim();
                    if (l.isEmpty()) continue;
                    if (l.equalsIgnoreCase("FREE")) return 0;
                    Matcher m = COINS.matcher(l);
                    if (m.matches()) return Text.amount(m.group(1));
                }
            }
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
                    .append(" lore=").append(String.join(" / ", Text.lore(st)));
            if (isFiller(st)) continue;
            out.add(new Priced(Text.name(st), st.getCount(), value(st)));
        }
        if (log != null) {
            String l = log.toString();
            if (!l.equals(lastLogged)) { lastLogged = l; SkyHubClient.LOGGER.info("[dungeon] reward chest '{}':{}", Text.strip(cs.getTitle().getString()), l); }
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
            return p.build();
        }
        AbstractContainerScreen<?> cs = chestMenu();
        if (cs == null) return null;
        double total = 0;
        boolean unknown = false;
        for (Priced it : items(cs)) {
            total += it.value();
            if (it.value() <= 0) unknown = true;
            String label = it.count() > 1 && !ESSENCE.matcher(it.name()).matches() ? it.name() + " x" + it.count() : it.name();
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
        if (!ItemPricer.pricesLoaded()) p.note(ItemPricer.priceStatus(), GRAY);
        else if (feature.lowestBin.get() && !LowestBinPrices.SHARED.isLoaded()) p.note(LowestBinPrices.SHARED.status(), GRAY);
        return p.build();
    }
}
