package vi.modid.minions;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Minion Profit Tracker: every time you open a minion, what's new in its storage since you last looked is counted as
 * made by that minion and priced (Bazaar, else NPC). The panel shows coins per day for each minion and in total.
 * Only storage going up counts, so collecting items never adds anything. Display only.
 */
public class MinionProfitFeature extends Feature {
    /** Set by MinionProfitClient: reloads prices. Declared first so the Refresh button below can use it. */
    public Runnable onRefresh;

    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Bool showInferno = add(new Setting.Bool("show_inferno_panel", "Show Inferno Panel (off = hidden, still counts)", true));
    public final Setting.Choice priceMode = add(new Setting.Choice("price_mode", "Price Mode", List.of("Instant Sell", "Sell Offer", "NPC Sell"), "Sell Offer"));
    public final Setting.Slider tax = add(new Setting.Slider("tax", "Bazaar Tax (%)", 1.25, 0, 5, 0.25));
    public final Setting.Bool npcFallback = add(new Setting.Bool("npc_fallback", "Use NPC Price When Not On Bazaar", true));
    public final Setting.Choice rate = add(new Setting.Choice("rate", "Show Rate Per", List.of("Day", "Hour"), "Day"));
    public final Setting.Bool groupBySkill = add(new Setting.Bool("group_by_skill", "Group By Skill (Inferno on its own)", true));
    public final Setting.Slider maxRows = add(new Setting.Slider("max_rows", "Most Minions Listed (per group)", 8, 0, 25, 1));
    public final Setting.Slider topItems = add(new Setting.Slider("top_items", "Drops Listed (per group)", 5, 0, 25, 1));
    public final Setting.Bool perMinionDrops = add(new Setting.Bool("per_minion_drops", "List Drops Under Each Minion", false));
    public final Setting.Bool onlyInMenu = add(new Setting.Bool("only_in_menu", "Only Show While A Minion Menu Is Open", true));
    public final Setting.Bool onlyOpened = add(new Setting.Bool("only_opened", "In A Minion Menu, Show Only That Minion", true));
    public final Setting.Bool separateInferno = add(new Setting.Bool("separate_inferno", "Inferno Minions On Their Own Panel (always shown)", true));
    public final Setting.Bool onlyOnIsland = add(new Setting.Bool("only_island", "Only Show Panel On Private Island", true));
    public final Setting.Action refresh = add(new Setting.Action("refresh", "Prices", "Refresh Now", () -> {
        if (onRefresh != null) onRefresh.run();
    }));
    public final Setting.Action reset = add(new Setting.Action("reset", "Profit History (every minion)", "Reset",
            MinionStore::resetProfit).askFirst());
    private final ForgetMinion forgetOne = new ForgetMinion(add(new Setting.Group("forget_one", "Forget One Minion (moved or removed)")));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 65, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Slider infernoX = inLayout(new Setting.Slider("inferno_x", "Inferno Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider infernoY = inLayout(new Setting.Slider("inferno_y", "Inferno Panel Y (%)", 35, 0, 100, 1));
    public final Setting.Slider infernoScale = inLayout(new Setting.Slider("inferno_scale", "Inferno Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Minion Storage Reads (debug)", false));


    public MinionProfitFeature() {
        super("minion_profit", "Minion Profit Tracker",
                "Counts what each minion makes between your visits and shows coins per day, per minion and in total.",
                Category.PRIVATE_ISLAND, "Minions");
    }

    @Override public List<Setting<?>> settings() { return forgetOne.update(super.settings()); }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
