package vi.modid.crystalhollows;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Features;
import vi.modid.core.Setting;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;
import vi.modid.tracker.PeriodLog;
import vi.modid.tracker.ResetArm;
import vi.modid.tracker.TrackerFiles;
import vi.modid.tracker.TrackerUi;
import vi.modid.tracker.Views;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static vi.modid.hud.Panel.*;

/**
 * What the Crystal Hollows treasure chests gave you: chests, powder and items, with their worth. Only the reward list
 * Hypixel prints in chat is counted, never the inventory, so moving items around can't add anything.
 */
public class ChestLootFeature extends Feature {
    private static final long SHOW_MS = 300_000;

    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Bool showCoins = add(new Setting.Bool("show_coins", "Show Coin Values", true));
    public final Setting.Slider rows = add(new Setting.Slider("rows", "Items Shown", 8, 3, 25, 1));
    public final Setting.Slider idle = add(TrackerUi.idleSlider());
    public final Setting.Choice view = add(TrackerUi.view("view", Views.SESSION));
    private final ResetArm resetArm = new ResetArm();
    public final Setting.Action reset = add(new Setting.Action("reset", "Session Loot", "Reset", this::resetSession));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 60, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Chest Rewards (debug)", false));

    public static final class Pile extends PeriodLog.Pile {
        public Map<String, Long> items = new LinkedHashMap<>();
        public long chests;

        @Override public void fixNulls() {
            if (items == null) items = new LinkedHashMap<>();
            items.values().removeIf(java.util.Objects::isNull);
        }
    }

    private final ItemPricer pricer = new ItemPricer();
    private final PeriodLog<Pile> log = new PeriodLog<>(Pile::new);
    private final LootBlock reader = new LootBlock();
    private long lastLoot;
    private ItemStack icon;

    public ChestLootFeature() {
        super("chest_loot", "Powder Chest Loot Tracker",
                "Chests, powder and items from Crystal Hollows treasure chests, with their worth per hour.", Category.MINING);
        setEnabled(true);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    void install(Path configDir) {
        pricer.init(configDir, "skyhub_chest_loot_prices.json", new LinkedHashMap<>());
        TrackerFiles.bind(log, configDir.resolve("skyhub_chest_loot_periods.json"), Pile.class);
        HudManager.register(new HudWidget("Powder Chest Loot", x, y, scale,
                () -> isEnabled() && showPanel.get() && Features.CH_STATE.inCrystalHollows()
                        && System.currentTimeMillis() - lastLoot < SHOW_MS,
                this::panel).interactive().where(HudWidget.Where.MINING).when(HudWidget.When.MINING));
    }

    void tick() {
        if (!isEnabled()) return;
        if (Features.CH_STATE.inCrystalHollows()) HollowsPrices.tick();
        log.tick(System.currentTimeMillis(), TrackerUi.ms(idle), true);
    }

    /** One chat line with colour codes removed but its leading spaces kept. */
    void onChatLine(String raw) {
        if (!isEnabled() || !Features.CH_STATE.inCrystalHollows()) return;
        long now = System.currentTimeMillis();
        LootBlock.Result r = reader.feed(raw, now);
        if (r == LootBlock.NOTHING) return;
        if (debug.get()) SkyHubClient.LOGGER.info("[chest loot] '{}' -> {}", raw, r);
        if (r.started() == LootBlock.Kind.CHEST) {
            lastLoot = now;
            log.activity(now);
            log.add(p -> p.chests++);
        } else if (r.item() != null && r.item().kind() == LootBlock.Kind.CHEST) {
            log.add(p -> p.items.merge(r.item().name(), r.item().count(), Long::sum));
        }
    }

    public void resetSession() { log.resetSession(); }

    private record Row(String name, long count, double value) {}

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.CHEST);
        Panel p = new Panel("Powder Chests", LIME, icon);
        long now = System.currentTimeMillis();
        Pile pile = log.get(view.get());
        long active = log.activeMs(view.get(), now);
        if (preview && pile.chests == 0) {
            p.line("Chests", LABEL, "24", WHITE, "96/h", AQUA);
            p.line("Gemstone Powder", PURPLE, "31,400", WHITE, "125,600/h", AQUA);
            p.divider();
            p.line("Flawed Jade Gemstone", WHITE, "x8", AQUA, "4.2K", GOLD);
            p.line("Blue Goblin Egg", WHITE, "x1", AQUA, "310K", GOLD);
            return TrackerUi.footer(p, view, resetArm, this::resetSession).build();
        }
        p.line("Chests", LABEL, Text.count(pile.chests), WHITE, Text.rate(pile.chests, active, false), AQUA);
        List<Row> items = new ArrayList<>();
        double total = 0;
        for (var e : pile.items.entrySet()) {
            if (LootBlock.isPowder(e.getKey())) {
                p.line(e.getKey(), PURPLE, Text.count(e.getValue()), WHITE, Text.rate(e.getValue(), active, false), AQUA);
                continue;
            }
            double v = HollowsPrices.sell(pricer, e.getKey()) * e.getValue();
            total += v;
            items.add(new Row(e.getKey(), e.getValue(), v));
        }
        items.sort((a, b) -> Double.compare(b.value(), a.value()));
        if (!items.isEmpty()) p.divider();
        int max = (int) Math.round(rows.get());
        for (Row r : items.subList(0, Math.min(max, items.size())))
            p.line(r.name(), WHITE, "x" + Text.count(r.count()), AQUA, showCoins.get() && r.value() > 0 ? Text.coins(r.value()) : "", GOLD);
        if (items.size() > max) p.note("and " + (items.size() - max) + " more", GRAY);
        p.divider();
        if (showCoins.get() && total > 0) p.line("Total", LABEL, Text.coins(total), GREEN, Text.rate(total, active, true), AQUA);
        p.line("Time", LABEL, Text.duration(active), WHITE, log.paused(now) ? "Paused" : "", GRAY);
        return TrackerUi.footer(p, view, resetArm, this::resetSession).build();
    }
}
