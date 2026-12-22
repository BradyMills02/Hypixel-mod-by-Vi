package vi.modid.core;

// test commit: confirming pushes now go out under the Bolts1010 identity.
/** The "Misc" tab's own global toggles -- separate from Mod Settings since it's about the menu, not the HUD. */
public class MiscSettingsFeature extends Feature {
    public final Setting.Bool hideBrokenFeatures = add(new Setting.Bool("hide_broken_features",
            "Hide Features That Don't Work Yet", false));
    public final Setting.Bool showWhatsNew = add(new Setting.Bool("show_whats_new",
            "Show What's New On The Title Screen", true));
    public final Setting.Action openWhatsNew = add(new Setting.Action("open_whats_new",
            "What's New", "Open", vi.modid.whatsnew.WhatsNew::open));

    public MiscSettingsFeature() {
        super("misc_settings", "Misc Settings", "Options for this settings menu itself.", Category.MISC);
        settingsOnly();
    }
}
