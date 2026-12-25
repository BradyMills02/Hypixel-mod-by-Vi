package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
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
import vi.modid.skyblock.LowestBinPrices;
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
 * What Crystal Nucleus runs earn: the loot bundle's items as printed in chat, minus the Jungle Key and the robot parts
 * a run uses up. Those two costs are worked out per run, they are not read from your inventory.
 */
public class NucleusProfitFeature extends Feature {
    private static final long SHOW_MS = 600_000;
    private static final String PARTS = "Robot Parts", APPARATUS = "Precursor Apparatus", NONE = "Nothing";
    private static final List<String> ROBOT_PARTS = List.of("Control Switch", "Electron Transmitter", "FTX 3070",
            "Robotron Reflector", "Superlite Motor", "Synthetic Heart");
    private static final String BAL = "Bal", BAL_EPIC = "Bal (Epic)", BAL_LEGENDARY = "Bal (Legendary)";
    private static final int LEGENDARY = 0xFFAA00;

    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Bool key = add(new Setting.Bool("jungle_key", "Take Off A Jungle Key Per Run", true));
    public final Setting.Choice city = add(new Setting.Choice("city_cost", "You Give Professor Robot", List.of(PARTS, APPARATUS, NONE), PARTS));
    public final Setting.Slider rows = add(new Setting.Slider("rows", "Items Shown", 8, 3, 25, 1));
    public final Setting.Slider idle = add(new Setting.Slider("afk_after", "Pause When Idle (min)", 20, 0, 60, 1));
    public final Setting.Choice view = add(TrackerUi.view("view", Views.SESSION));
    private final ResetArm resetArm = new ResetArm();
    public final Setting.Action reset = add(new Setting.Action("reset", "Session Runs", "Reset", this::resetSession));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 45, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Nucleus Loot (debug)", false));

    public static final class Pile extends PeriodLog.Pile {
        public Map<String, Long> items = new LinkedHashMap<>();
        public long runs;

        @Override public void fixNulls() {
            if (items == null) items = new LinkedHashMap<>();
            items.values().removeIf(java.util.Objects::isNull);
        }
    }

    private final ItemPricer pricer = new ItemPricer();
    private final PeriodLog<Pile> log = new PeriodLog<>(Pile::new);
    private final LootBlock reader = new LootBlock();
    private long lastRun;
    private ItemStack icon;

    public NucleusProfitFeature() {
        super("nucleus_profit", "Nucleus Run Profit",
                "Profit per Crystal Nucleus run and per hour, with the Jungle Key and robot parts taken off.", Category.MINING);
        setEnabled(true);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    void install(Path configDir) {
        pricer.init(configDir, "skyhub_nucleus_prices.json", new LinkedHashMap<>());
        TrackerFiles.bind(log, configDir.resolve("skyhub_nucleus_periods.json"), Pile.class);
        HudManager.register(new HudWidget("Nucleus Profit", x, y, scale,
                () -> isEnabled() && showPanel.get() && Features.CH_STATE.inCrystalHollows()
                        && System.currentTimeMillis() - lastRun < SHOW_MS,
                this::panel).interactive().where(HudWidget.Where.MINING).when(HudWidget.When.MINING));
    }

    void tick() {
        if (!isEnabled()) return;
        if (Features.CH_STATE.inCrystalHollows()) HollowsPrices.tick();
        log.tick(System.currentTimeMillis(), TrackerUi.ms(idle), true);
    }

    /** Each crystal you pick up is a step of a run, so it keeps the clock going between two bundles. */
    void onStep() { if (isEnabled()) log.activity(System.currentTimeMillis()); }

    /** One chat line with colour codes removed but its leading spaces kept, and the message it came from. */
    void onChatLine(String raw, Component message) {
        if (!isEnabled() || !Features.CH_STATE.inCrystalHollows()) return;
        long now = System.currentTimeMillis();
        LootBlock.Result r = reader.feed(raw, now);
        if (r != LootBlock.NOTHING && debug.get()) SkyHubClient.LOGGER.info("[nucleus loot] '{}' -> {}", raw, r);
        if (r.started() == LootBlock.Kind.NUCLEUS) {
            lastRun = now;
            log.activity(now);
            log.add(p -> p.runs++);
        } else if (r.item() != null && r.item().kind() == LootBlock.Kind.NUCLEUS && !LootBlock.isPowder(r.item().name())) {
            log.add(p -> p.items.merge(r.item().name(), r.item().count(), Long::sum));
        }
        var player = Minecraft.getInstance().player;
        if (player != null && HollowsText.balDropped(raw.trim(), player.getName().getString())) {
            String bal = coloured(message, BAL, LEGENDARY) ? BAL_LEGENDARY : BAL_EPIC;
            log.add(p -> p.items.merge(bal, 1L, Long::sum));
            if (debug.get()) SkyHubClient.LOGGER.info("[nucleus loot] {} from '{}'", bal, raw);
        }
    }

    private static boolean coloured(Component c, String text, int rgb) {
        for (Component part : c.toFlatList()) {
            TextColor color = part.getStyle().getColor();
            if (color != null && color.getValue() == rgb && part.getString().trim().startsWith(text)) return true;
        }
        return false;
    }

    public void resetSession() { log.resetSession(); }

    /** Coins for one: loot is priced as sold (after tax), keys and robot parts as bought. */
    private double each(String name, boolean selling) {
        ItemPricer.Price own = pricer.price(name, true, 0, false);
        if (own.source() == ItemPricer.Source.MANUAL) return own.each();
        if (name.equals(BAL_EPIC)) return LowestBinPrices.SHARED.price("BAL;3");
        if (name.equals(BAL_LEGENDARY)) return LowestBinPrices.SHARED.price("BAL;4");
        return selling ? HollowsPrices.sell(pricer, name) : HollowsPrices.buy(pricer, name);
    }

    private double cityCost() {
        if (city.get().equals(APPARATUS)) return each(APPARATUS, false);
        if (city.get().equals(NONE)) return 0;
        double sum = 0;
        for (String part : ROBOT_PARTS) sum += each(part, false);
        return sum;
    }

    private record Row(String name, long count, double value) {}

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.AMETHYST_SHARD);
        Panel p = new Panel("Nucleus Runs", PURPLE, icon);
        long now = System.currentTimeMillis();
        Pile pile = log.get(view.get());
        long active = log.activeMs(view.get(), now);
        if (preview && pile.runs == 0) {
            p.line("Divan's Alloy", WHITE, "x1", AQUA, "900M", GOLD);
            p.line("Jungle Heart", WHITE, "x1", AQUA, "4.1M", GOLD);
            p.divider();
            p.line("Jungle Key", LABEL, "x6", WHITE, "-1.2M", RED);
            p.line("Robot Parts", LABEL, "x6", WHITE, "-3.4M", RED);
            p.line("Runs", LABEL, "6", WHITE, "4.0/h", AQUA);
            p.line("Profit", LABEL, "899M", GREEN, "599M/h", AQUA);
            return TrackerUi.footer(p, view, resetArm, this::resetSession).build();
        }
        List<Row> items = new ArrayList<>();
        double total = 0;
        for (var e : pile.items.entrySet()) {
            double v = each(e.getKey(), true) * e.getValue();
            total += v;
            items.add(new Row(e.getKey(), e.getValue(), v));
        }
        items.sort((a, b) -> Double.compare(b.value(), a.value()));
        int max = (int) Math.round(rows.get());
        for (Row r : items.subList(0, Math.min(max, items.size())))
            p.line(r.name(), WHITE, "x" + Text.count(r.count()), AQUA, r.value() > 0 ? Text.coins(r.value()) : "", GOLD);
        if (items.size() > max) p.note("and " + (items.size() - max) + " more", GRAY);
        p.divider();
        String runs = "x" + Text.count(pile.runs);
        if (key.get()) {
            double cost = each("Jungle Key", false) * pile.runs;
            total -= cost;
            p.line("Jungle Key", LABEL, runs, WHITE, cost > 0 ? "-" + Text.coins(cost) : "", RED);
        }
        if (!city.get().equals(NONE)) {
            double cost = cityCost() * pile.runs;
            total -= cost;
            p.line(city.get(), LABEL, runs, WHITE, cost > 0 ? "-" + Text.coins(cost) : "", RED);
        }
        p.line("Runs", LABEL, Text.count(pile.runs), WHITE, Text.rate(pile.runs, active, false), AQUA);
        p.line("Profit", LABEL, Text.coins(total), total < 0 ? RED : GREEN, Text.rate(total, active, true), AQUA);
        if (pile.runs > 0) p.line("Per Run", LABEL, Text.coins(total / pile.runs), WHITE, "", GRAY);
        p.line("Time", LABEL, Text.duration(active), WHITE, log.paused(now) ? "Paused" : "", GRAY);
        if (!ItemPricer.pricesLoaded()) p.note(ItemPricer.priceStatus(), GRAY);
        return TrackerUi.footer(p, view, resetArm, this::resetSession).build();
    }
}
