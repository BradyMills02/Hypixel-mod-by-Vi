package vi.modid.mining;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.lodestone.sacks.SackLedger;
import vi.modid.tracker.ResetArm;
import vi.modid.tracker.TrackerFiles;
import vi.modid.tracker.TrackerUi;
import vi.modid.tracker.Views;

import java.nio.file.Path;
import java.util.List;

public class MiningProfitFeature extends Feature {
    private final ItemDatabase db = new ItemDatabase();
    private final MiningSession session = new MiningSession(db);
    private final BazaarPrices prices = new BazaarPrices();

    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Choice priceMode = add(new Setting.Choice("price_mode", "Price Mode",
            List.of("Instant Sell", "Sell Offer"), "Sell Offer"));
    public final Setting.Slider tax = add(new Setting.Slider("tax", "Bazaar Tax (%)", 1.25, 0, 5, 0.25));
    public final Setting.Slider idle = add(TrackerUi.idleSlider());
    public final Setting.Choice view = add(TrackerUi.view("view", Views.SESSION));
    public final ResetArm resetArm = new ResetArm();
    public final Setting.Slider maxLines = add(new Setting.Slider("max_lines", "Max Item Lines", 10, 3, 25, 1));
    public final Setting.Slider hudX = add(new Setting.Slider("hud_x", "Panel X (%)", 1, 0, 100, 1));
    public final Setting.Slider hudY = add(new Setting.Slider("hud_y", "Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider hudScale = add(new Setting.Slider("hud_scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Action refreshPrices = add(new Setting.Action("refresh_prices", "Bazaar Prices", "Refresh Now", this::refreshPrices));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Sack Messages (debug)", false));
    public final Setting.Action reset = add(new Setting.Action("reset", "Session", "Reset", this::resetSession));

    public MiningProfitFeature() {
        super("mining_profit", "Mining Profit Tracker",
                "Tracks sack pickups on the mining islands, compacts them, shows profit per hour.", Category.MINING);
    }

    public void init(Path configDir) {
        db.loadDefaults(configDir);
        TrackerFiles.bind(session.log, configDir.resolve("skyhub_mining_periods.json"), MiningSession.Pile.class);
    }

    public void resetSession() { session.reset(); }

    public void onSackItems(List<SackLedger.Change> items) {
        long now = System.currentTimeMillis();
        for (SackLedger.Change e : items) session.addItem(e.name(), e.amount(), now);
    }

    public void tick(boolean onMiningIsland) {
        if (!isEnabled()) return;
        prices.tick();
        session.tick(System.currentTimeMillis(), TrackerUi.ms(idle), onMiningIsland);
    }

    public MiningSession.Snapshot snapshot() { return snapshot(view.get()); }

    public MiningSession.Snapshot snapshot(String view) {
        prices.tick();
        return session.snapshot(view, prices, "Sell Offer".equals(priceMode.get()), tax.get() / 100.0,
                System.currentTimeMillis());
    }

    public boolean pricesLoaded() { return prices.isLoaded(); }
    public String priceStatus() { return prices.status(); }
    public void refreshPrices() { prices.refreshNow(); }
    public boolean sellOffer() { return "Sell Offer".equals(priceMode.get()); }
}
