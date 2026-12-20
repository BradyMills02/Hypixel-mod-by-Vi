package vi.modid.rift;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Ubik's Cube cooldown timer (Rift). When a Split or Steal match ends, Hypixel says
 * "You earned X Motes in this match!" and the cube goes on cooldown (2 hours). We start a real-time timer
 * from that message, show it in a HUD panel and remind you once it's ready. Display only: nothing is clicked for you.
 */
public class UbikCubeFeature extends Feature {
    public final Setting.Slider cooldownMin = add(new Setting.Slider("cooldown_min", "Cooldown (minutes)", 120, 10, 240, 5));
    public final Setting.Choice showHud = add(new Setting.Choice("show_hud", "Show Panel",
            List.of("Always", "Only In The Rift", "Never"), "Always"));
    public final Setting.Bool remindChat = add(new Setting.Bool("remind_chat", "Chat Reminder When Ready", true));
    public final Setting.Bool remindSound = add(new Setting.Bool("remind_sound", "Sound When Ready", true));
    public final Setting.Slider volume = add(new Setting.Slider("volume", "Sound Volume", 1.0, 0.1, 2.0, 0.1));
    public final Setting.Bool onlyInRift = add(new Setting.Bool("only_in_rift", "Hold Reminder Until I'm In The Rift", false));
    public final Setting.Slider repeatMin = add(new Setting.Slider("repeat_min", "Remind Again Every (min, 0 = once)", 0, 0, 60, 5));
    public final Setting.Action usedNow;
    public final Setting.Action clear;
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 2, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 40, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Rift Chat Lines (debug)", false));

    public UbikCubeFeature(Runnable onUsedNow, Runnable onClear) {
        super("ubik_cube", "Ubik's Cube Timer",
                "Starts a cooldown when your Split or Steal match ends and reminds you when the cube is ready again.",
                Category.RIFT);
        usedNow = add(new Setting.Action("used_now", "I Just Used It (start timer)", "Start", onUsedNow));
        clear = add(new Setting.Action("clear", "Mark Cube As Ready", "Clear", onClear));
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
