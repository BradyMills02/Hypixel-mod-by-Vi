package vi.modid.dungeons;

import vi.modid.core.Setting;

/** Deaths this run: who died, how many times, and what killed them last. */
public class DeathTrackerFeature extends DungeonFeature {
    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Bool cause = add(new Setting.Bool("cause", "Show What Killed Them Last", true));
    public final Setting.Bool alwaysShow = add(new Setting.Bool("always_show", "Show Panel Before Anyone Dies", false));
    public final Setting.Bool endChat = add(new Setting.Bool("end_chat", "Chat Summary Of Deaths When The Run Ends", true));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 80, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public DeathTrackerFeature() {
        super("death_tracker", "Death Tracker",
                "Panel listing who died this run, how many times, and what killed them last, plus a death summary "
                        + "in chat at the end of the run. Reads Hypixel's '☠ Name was killed by X' lines.", "Run");
    }
}
