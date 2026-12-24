package vi.modid.minions;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Minion Fuel Tracker: remembers each minion's fuel when you open its menu on your island and counts it down in
 * real time (fuel burns while you're offline too), so you can see from anywhere when each minion runs dry.
 * Stacked fuel (e.g. several Inferno Minion Fuels in one slot) is counted as one long total.
 * Display only: it reads the minion menu you opened yourself and never clicks anything.
 */
public class MinionFuelFeature extends Feature {
    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still tracks)", true));
    public final Setting.Bool onlyOnIsland = add(new Setting.Bool("only_island", "Only Show Panel On Private Island", true));
    public final Setting.Bool showEmpty = add(new Setting.Bool("show_empty", "List Minions With No Fuel", true));
    public final Setting.Bool showInfinite = add(new Setting.Bool("show_infinite", "List Minions With Permanent Fuel (buckets...)", false));
    public final Setting.Bool onlyLow = add(new Setting.Bool("only_low", "Only Show Minions Running Low", false));
    public final Setting.Slider warnHours = add(new Setting.Slider("warn_hours", "Running Low Below (hours)", 6, 1, 48, 1));
    public final Setting.Slider maxRows = add(new Setting.Slider("max_rows", "Most Minions Listed", 8, 1, 25, 1));
    public final Setting.Bool showCoords = add(new Setting.Bool("show_coords", "Show Minion Coordinates", false));
    public final Setting.Bool showFuelName = add(new Setting.Bool("show_fuel_name", "Show Fuel Name", true));
    public final Setting.Bool alert = add(new Setting.Bool("alert", "Chat Message When Fuel Runs Out", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound When Fuel Runs Out", true));
    public final Setting.Bool tooltip = add(new Setting.Bool("tooltip", "Run-Out Time On The Fuel Tooltip", true));
    public final Setting.Action forget = add(new Setting.Action("forget", "Forget All Fuel Data", "Clear",
            MinionStore::clearFuel).askFirst());
    private final ForgetMinion forgetOne = new ForgetMinion(add(new Setting.Group("forget_one", "Forget One Minion (moved or removed)")));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Minion Menu Fuel Slot (debug)", false));

    public MinionFuelFeature() {
        super("minion_fuel", "Minion Fuel Tracker",
                "Open a minion once and see when its fuel runs out from anywhere. Handles stacked fuel, like several Inferno fuels at once.",
                Category.PRIVATE_ISLAND, "Minions");
    }

    @Override public List<Setting<?>> settings() { return forgetOne.update(super.settings()); }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
