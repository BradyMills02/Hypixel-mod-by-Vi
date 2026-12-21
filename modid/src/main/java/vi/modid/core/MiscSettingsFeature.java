package vi.modid.core;

/** The "Misc" tab's own global toggles -- separate from Mod Settings since it's about the menu, not the HUD. */
public class MiscSettingsFeature extends Feature {
    public final Setting.Bool hideBrokenFeatures = add(new Setting.Bool("hide_broken_features",
            "Hide Features That Don't Work Yet", false));

    public MiscSettingsFeature() {
        super("misc_settings", "Misc Settings", "Options for this settings menu itself.", Category.MISC);
        settingsOnly();
    }
}
