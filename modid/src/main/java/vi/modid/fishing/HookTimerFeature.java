package vi.modid.fishing;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Hook and bobber timer: how long your bobber has been out, and the countdown Hypixel shows above it
 * ("2.5" ... then "!!!" when a fish bites), copied into a HUD panel so you can read it from anywhere on screen.
 * Display and sound only: it never reels in for you.
 */
public class HookTimerFeature extends Feature {
    public final Setting.Bool showBobber = add(new Setting.Bool("show_bobber", "Show Time Since Cast", true));
    public final Setting.Bool showHook = add(new Setting.Bool("show_hook", "Show Hypixel's Bite Countdown", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound When A Fish Bites (!!!)", true));
    public final Setting.Slider volume = add(new Setting.Slider("volume", "Sound Volume", 1.0, 0.1, 2.0, 0.1));
    public final Setting.Slider warnAfter = add(new Setting.Slider("warn_after", "Bobber Time Turns Red After (s)", 30, 5, 120, 5));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 50, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 60, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Names Above The Bobber (debug)", false));

    public HookTimerFeature() {
        super("hook_timer", "Hook & Bobber Timer",
                "Time since your cast and Hypixel's bite countdown in one HUD panel, with an optional sound on '!!!'.",
                Category.FISHING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
