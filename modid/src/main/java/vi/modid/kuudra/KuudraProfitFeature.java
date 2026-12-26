package vi.modid.kuudra;

import vi.modid.core.Profiles;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.LowestBinPrices;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.Text;
import vi.modid.tracker.PeriodLog;
import vi.modid.tracker.ResetArm;
import vi.modid.tracker.TrackerFiles;
import vi.modid.tracker.TrackerUi;
import vi.modid.tracker.Views;
import vi.modid.tracker.WhenPriced;

import java.util.List;

import static vi.modid.hud.Panel.*;

/**
 * Kuudra Profit: runs, reward chests, loot value, key and reroll costs, per Session, Daily and Total.
 * A chest is only counted when its "CHEST REWARDS" chat line follows a menu we read, never from your inventory,
 * and coin values are stored as they were when you opened it.
 */
public class KuudraProfitFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");

    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Bool showTiers = add(new Setting.Bool("show_tiers", "Show Profit Per Key Tier", true));
    public final Setting.Choice faction = add(new Setting.Choice("faction", "Your Faction (key cost)", List.of("Mage", "Barbarian"), "Mage"));
    // longer than other trackers: queueing and opening chests between runs is part of the job
    public final Setting.Slider discount = add(new Setting.Slider("key_discount", "Key Discount From Reputation (%)", 0, 0, 20, 1));
    public final Setting.Slider petBonus = add(new Setting.Slider("kuudra_pet_bonus", "Kuudra Pet Extra Crimson Essence (%)", 0, 0, 20, 1));
    public final Setting.Slider idle = add(new Setting.Slider("afk_after", "Pause When Idle (min)", 5, 0, 30, 1));
    public final Setting.Choice view = add(TrackerUi.view("view", Views.SESSION));
    private final ResetArm resetArm = new ResetArm();
    public final Setting.Action reset = add(new Setting.Action("reset", "Session Profit", "Reset", this::resetSession).askFirst());
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 55, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Kuudra Chests (debug)", false));

    private final PeriodLog<KuudraChestLogic.Pile> log = new PeriodLog<>(KuudraChestLogic.Pile::new);
    private final KuudraChestReader reader = new KuudraChestReader();
    private final WhenPriced pricing = new WhenPriced();
    private long lastEvent;
    private boolean inHollow;
    private int ticks;
    private ItemStack icon;

    public KuudraProfitFeature() {
        super("kuudra_profit", "Kuudra Profit",
                "Runs, chest loot value, key cost (estimate) and reroll cost, with coins/hour.",
                Category.COMBAT, "Kuudra");
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    public void install() {
        // before the save below, so loot still waiting for auction prices is not lost on quit or booked on another profile
        Runnable bookNow = () -> pricing.run(ItemPricer.pricesLoaded(), true, System.currentTimeMillis());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> bookNow.run());
        Profiles.store(bookNow, () -> {});
        TrackerFiles.bind(log, "skyhub_kuudra_profit.json", KuudraChestLogic.Pile.class);
        ChatFeed.register((message, overlay) -> {
            if (overlay || !isEnabled()) return;
            onChat(Text.strip(message.getString()));
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        HudManager.register(new HudWidget("Kuudra Profit", x, y, scale,
                () -> isEnabled() && showPanel.get() && (inHollow || System.currentTimeMillis() - lastEvent < 300_000),
                this::panel).interactive());
    }

    private void tick(Minecraft mc) {
        if (!isEnabled() || mc.player == null) return;
        long now = System.currentTimeMillis();
        if (reader.tick(mc, debug.get(), this::reroll)) { // Croesus chests are outside the Hollow: still fetch prices
            ItemPricer.tickShared();
            LowestBinPrices.SHARED.tick();
        }
        log.tick(now, TrackerUi.ms(idle), true);
        bookPriced(now);
        if (++ticks % 20 != 0) return;
        inHollow = Sidebar.lines(mc).stream().anyMatch(l -> l.replace('’', '\'').contains("Kuudra's Hollow"));
        if (inHollow) log.activity(now);
        if (inHollow || now - lastEvent < 300_000 || !pricing.isEmpty()) {
            ItemPricer.tickShared();
            LowestBinPrices.SHARED.tick();
        }
    }

    private void onChat(String line) {
        KuudraChestLogic.Type type = KuudraChestLogic.typeOfLine(line);
        if (type == null) return;
        long now = System.currentTimeMillis();
        KuudraChestLogic.Chest chest = reader.state.opened(type, now);
        if (debug.get()) LOGGER.info("[kuudra chest] line '{}' -> {}", line, chest == null ? "no chest seen, not counted" : "counted");
        if (chest == null) return;
        activity(now);
        pricing.add(now, () -> book(chest));
        bookPriced(now);
    }

    private void bookPriced(long now) {
        pricing.run(ItemPricer.pricesLoaded(), LowestBinPrices.SHARED.isLoaded() && ItemPricer.items().loaded(), now);
    }

    private void book(KuudraChestLogic.Chest chest) {
        KuudraChestLogic.Type type = chest.type();
        KuudraChestLogic.Value value = KuudraChestLogic.value(named(chest.items()), KuudraProfitFeature::sell, petBonus.get());
        KuudraChestLogic.Value key = type == KuudraChestLogic.Type.FREE ? null
                : KuudraChestLogic.keyCost(chest.tier(), faction.get().equals("Mage") ? "ENCHANTED_MYCELIUM" : "ENCHANTED_RED_SAND", discount.get(),
                        KuudraProfitFeature::price);
        log.add(p -> p.addChest(type, chest.tier(), value, key == null ? -1 : key.coins(), key == null ? 0 : key.unpriced()));
        if (debug.get()) {
            LOGGER.info("[kuudra chest] booked {} {}: value {} ({} not priced), key {}, items {}", type, chest.tier(),
                    value.coins(), value.unpriced(), key == null ? "none" : key.coins(), chest.items());
        }
    }

    private void reroll(KuudraChestLogic.Chest chest, boolean kismet) {
        if (!isEnabled()) return;
        long now = System.currentTimeMillis();
        activity(now);
        pricing.add(now, () -> {
            double cost = price(kismet ? "KISMET_FEATHER" : "WHEEL_OF_FATE");
            log.add(p -> p.addReroll(chest.type(), chest.tier(), cost));
            if (debug.get()) LOGGER.info("[kuudra chest] booked {} reroll: {}", kismet ? "chest" : "shard", cost);
        });
        bookPriced(now);
    }

    /** Coins one brings in when sold: like price, with the shared Bazaar tax taken off Bazaar sales. */
    private static double sell(String id) {
        double p = ItemPricer.bazaar().price(id, true);
        return p > 0 ? p * (1 - vi.modid.core.Features.MOD_SETTINGS.taxFraction()) : LowestBinPrices.SHARED.price(id);
    }

    /** Ids guessed from a name before the item list loaded are looked up again. */
    private static List<KuudraChestLogic.Item> named(List<KuudraChestLogic.Item> items) {
        return items.stream().map(i -> {
            if (i.id().contains("|") || price(i.id()) > 0) return i;
            String id = ItemPricer.idFor(i.name());
            return price(id) > 0 ? new KuudraChestLogic.Item(id, i.name(), i.count()) : i;
        }).toList();
    }

    /** Bazaar sell offer, else lowest BIN, else 0. */
    private static double price(String id) {
        double p = ItemPricer.bazaar().price(id, true);
        return p > 0 ? p : LowestBinPrices.SHARED.price(id);
    }

    private void activity(long now) {
        lastEvent = now;
        log.activity(now);
    }

    /** A finished Kuudra run, from the run reader. ms is 0 if its start was not seen. */
    public void runEnded(String tier, long ms, boolean completed) {
        if (!isEnabled()) return;
        activity(System.currentTimeMillis());
        log.add(p -> p.addRun(ms, completed));
    }

    /** Coin profit and time of one view, for the Profit Summary. */
    public double[] summary(String view) {
        return new double[]{log.get(view).profit(), log.activeMs(view, System.currentTimeMillis())};
    }

    public void resetSession() { log.resetSession(); lastEvent = 0; }

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.NETHER_STAR);
        Panel p = new Panel("Kuudra Profit", GOLD, icon);
        long now = System.currentTimeMillis();
        String v = view.get();
        KuudraChestLogic.Pile pile = log.get(v);
        long active = log.activeMs(v, now);
        if (preview && pile.empty()) {
            p.line("Runs", LABEL, "12", WHITE, "14.0/h", AQUA);
            p.line("Chests", LABEL, "12 paid, 12 free", WHITE, "", GRAY);
            p.line("Loot", LABEL, "48.2M", GOLD, "", GRAY);
            p.line("Key cost (est.)", LABEL, "-21.6M", RED, "", GRAY);
            p.line("Rerolls", LABEL, "-3.1M", RED, "", GRAY);
            p.divider();
            p.line("Profit", LABEL, "23.5M", GREEN, "27.4M/h", AQUA);
            p.line("Average run", LABEL, "3m 40s", WHITE, "", GRAY);
            if (showTiers.get()) {
                p.divider();
                p.line("Infernal x12", LABEL, "22.0M", GREEN, "1.83M each", AQUA);
            }
        } else if (pile.empty()) {
            p.note("No Kuudra runs or chests yet.", GRAY);
        } else {
            double profit = pile.profit();
            p.line("Runs", LABEL, Text.count(pile.runs), WHITE, Text.rate(pile.timedRuns, active, false), AQUA);
            if (pile.failed > 0) p.line("Failed", LABEL, Text.count(pile.failed), RED, "", GRAY);
            p.line("Chests", LABEL, Text.count(pile.paid) + " paid, " + Text.count(pile.free) + " free", WHITE, "", GRAY);
            p.line("Loot", LABEL, Text.coins(pile.value), GOLD, "", GRAY);
            p.line("Key cost (est.)", LABEL, Text.coins(-pile.keyCost), RED, "", GRAY);
            if (pile.rerollCost > 0) p.line("Rerolls", LABEL, Text.coins(-pile.rerollCost), RED, "", GRAY);
            p.divider();
            p.line("Profit", LABEL, Text.coins(profit), profit < 0 ? RED : GREEN, Text.rate(profit, active, true), AQUA);
            if (pile.timedRuns > 0) p.line("Average run", LABEL, Text.duration(pile.runMs / pile.timedRuns), WHITE, "", GRAY);
            p.line("Time", LABEL, Text.duration(active), WHITE, log.paused(now) ? "Paused" : "", GRAY);
            if (showTiers.get()) tiers(p, pile);
            if (pile.unpriced > 0) p.note(Text.count(pile.unpriced) + " not priced", GRAY);
            if (pile.unknownKeys > 0) p.note(Text.count(pile.unknownKeys) + " key costs not known", GRAY);
            if (!ItemPricer.pricesLoaded()) p.note(ItemPricer.priceStatus(), GRAY);
        }
        return TrackerUi.footer(p, view, resetArm, this::resetSession).build();
    }

    /** Paid chests only: how many, profit after key and rerolls, and profit per key. */
    private static void tiers(Panel p, KuudraChestLogic.Pile pile) {
        boolean first = true;
        for (String name : KuudraChestLogic.TIERS) {
            KuudraChestLogic.TierPile t = pile.tiers.get(name);
            if (t == null || t.paid == 0) continue;
            if (first) p.divider();
            first = false;
            double profit = t.value - t.cost;
            p.line((name.equals("?") ? "Unknown tier" : name) + " x" + t.paid, LABEL,
                    Text.coins(profit), profit < 0 ? RED : GREEN, Text.coins(profit / t.paid) + " each", AQUA);
        }
    }
}
