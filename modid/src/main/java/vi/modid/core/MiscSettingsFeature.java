package vi.modid.core;

/** The "Misc" tab's own global toggles -- separate from Mod Settings since it's about the menu, not the HUD. */
public class MiscSettingsFeature extends Feature {
    public final Setting.Bool hideBrokenFeatures = add(new Setting.Bool("hide_unfinished_features",
            "Hide Features That Don't Work Yet", true));
    public final Setting.Bool showWhatsNew = add(new Setting.Bool("show_whats_new",
            "Show What's New On The Title Screen", true));
    public final Setting.Action openWhatsNew = add(new Setting.Action("open_whats_new",
            "What's New", "Open", vi.modid.whatsnew.WhatsNew::open));

    public final Setting.Action openProfit = add(new Setting.Action("open_profit_summary",
            "Profit Summary (all trackers)", "Open", vi.modid.client.gui.ProfitSummaryScreen::open));

    public MiscSettingsFeature() {
        super("misc_settings", "Misc Settings", "Options for this settings menu itself.", Category.MISC);
        settingsOnly();
    }
}
