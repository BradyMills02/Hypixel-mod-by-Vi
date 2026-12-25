package vi.modid.diana;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Events > Diana > Only With A Griffin: hides everything Diana while no Griffin is out. Counting goes on as usual. */
public class GriffinOnlyFeature extends Feature {
    public final Setting.Slider keepSec = add(new Setting.Slider("keep_sec", "Hide After Swapping Pets (sec, 0 = at once)", 60, 0, 300, 5));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Griffin Check (debug)", false));

    public GriffinOnlyFeature() {
        super("diana_griffin_only", "Only With A Griffin",
                "Hides the Diana panels, burrow markers, hints and mob glow while you don't have a Griffin out. Everything keeps counting.",
                Category.EVENTS, "Diana");
        setEnabled(true);
    }
}
