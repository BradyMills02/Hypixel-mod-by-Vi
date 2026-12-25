package vi.modid.rift;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/** Counts the rounds of your Split or Steal games with Marshall and keeps the average. Display only. */
public class SplitOrStealFeature extends Feature {
    public final Setting.Choice opponent = add(new Setting.Choice("opponent", "Count Games With",
            List.of("Marshall", "Anyone"), "Marshall"));
    public final Setting.Choice showPanel = add(new Setting.Choice("show_panel", "Show Panel",
            List.of("During A Game", "Always In The Rift", "Never"), "During A Game"));
    public final Setting.Bool chat = add(new Setting.Bool("chat", "Chat Line After Each Game", true));
    public final Setting.Action reset;
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 2, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 52, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Rounds & Names Nearby (debug)", false));

    public SplitOrStealFeature(Runnable onReset) {
        super("split_or_steal", "Split or Steal Rounds",
                "Counts the rounds you get with Marshall when you use your Ubik's Cube, and your average.",
                Category.RIFT);
        reset = add(new Setting.Action("reset", "Saved Games", "Reset", onReset).askFirst());
        setEnabled(true);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
