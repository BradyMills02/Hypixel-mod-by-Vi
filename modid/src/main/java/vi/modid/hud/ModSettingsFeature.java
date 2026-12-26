package vi.modid.hud;

import net.minecraft.client.Minecraft;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** The "Mod Settings" tab: global options for the mod itself, including HUD size and position editing. */
public class ModSettingsFeature extends Feature {
    public final Setting.Action editHud = add(new Setting.Action("edit_hud", "Edit HUD (move / resize)", "Open Editor",
            () -> Minecraft.getInstance().setScreenAndShow(new HudEditorScreen())));
    public final Setting.Keybind menuKey = add(new Setting.Keybind("menu_key", "Open This Menu"));
    public final Setting.Slider hudScale = add(new Setting.Slider("hud_scale", "Global HUD Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Action resetHud = add(new Setting.Action("reset_hud", "HUD Positions & Sizes", "Reset All",
            HudManager::resetAll).askFirst());
    public final Setting.Number bazaarTax = add(new Setting.Number("bazaar_tax", "Bazaar Tax (%), Used By Every Tracker", 1.25, 0, 10));
    public final Setting.Bool peek = add(new Setting.Bool("peek_mode",
            "Tracker Panels Only Show With Inventory Open", false));
    public final Setting.Bool showParticles = addDev(new Setting.Bool("show_hidden_particles", "Show All Hidden Particles", false));
    public final Setting.Bool debug = addDev(new Setting.Bool("debug_all", "Extra Debug Logs (items, Hollows, minions)", false));
    // REMOVE AT FIRST RELEASE (testMode and testChecklist)
    public final Setting.Bool testMode = addDev(new Setting.Bool("test_mode", "Test Mode (turns on every debug log)", false));
    public final Setting.Action testChecklist = addDev(new Setting.Action("test_checklist", "Test Checklist", "Show",
            vi.modid.client.gui.TestChecklistScreen::open));

    public ModSettingsFeature() {
        super("mod_settings", "Lodestone Settings",
                "HUD layout, global size and your Bazaar tax.", Category.GENERAL);
        settingsOnly();
    }

    /** The part of a Bazaar sale that goes to tax: 0.0125 for 1.25%. */
    public double taxFraction() { return bazaarTax.get() / 100.0; }
}
