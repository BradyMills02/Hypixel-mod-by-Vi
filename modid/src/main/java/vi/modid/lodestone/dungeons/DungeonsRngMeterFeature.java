package vi.modid.lodestone.dungeons;

import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Catacombs RNG Meter tracker, ported from Lodestone Profit Tracker: estimates each
 * floor's drop-meter % from a real per-floor menu read (the one real anchor Hypixel
 * exposes) plus every S/S+ run's own weighted score since that anchor.
 *
 * <p><b>Known cuts from the original, called out rather than silently missing</b> (all
 * worth a follow-up PR):
 * <ul>
 * <li>No Daemon Shard "Pity" multiplier (see {@link DungeonsRngMeterState}'s class doc).</li>
 * <li>No drop-detection via the reward chest (the original resets a floor's meter to 0
 * the moment it spots the target item sitting in a Wood-&gt;Bedrock/Croesus chest,
 * including a tie-break for floors sharing an identical target item). This port only
 * resets a floor's progress bar when you open the real per-floor menu again -- worth
 * adding once this project's own reward-chest scanning exists.</li>
 * <li>No tab-list bare "stored/required" secondary anchor, and no unclaimed-chest chat
 * reminder -- both separate, smaller features layered on top of the core estimate.</li>
 * </ul>
 */
public class DungeonsRngMeterFeature extends Feature {
	public static final Logger LOGGER = LoggerFactory.getLogger("skyhub-lodestone-dungeons-rng");

	public final DungeonsRngMeterState state = new DungeonsRngMeterState();

	/** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
	public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still tracks)", true));
	public final Setting.Slider deselectThresholdPercent = add(new Setting.Slider("deselect_threshold", "Deselect Threshold %", 90, 50, 100, 1));
	public final Setting.Slider hudX = add(new Setting.Slider("hud_x", "Panel X (%)", 1, 0, 100, 1));
	public final Setting.Slider hudY = add(new Setting.Slider("hud_y", "Panel Y (%)", 75, 0, 100, 1));
	public final Setting.Slider hudScale = add(new Setting.Slider("hud_scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
	public final Setting.Bool debug = add(new Setting.Bool("debug", "Log RNG Meter Chat/Menu Reads (debug)", false));

	public DungeonsRngMeterFeature() {
		super("dungeons_rng_meter", "Dungeons RNG Meter",
				"Estimates your Catacombs RNG Meter % and warns you when to deselect -- ported from Lodestone Profit Tracker.",
				Category.DUNGEONS, "Loot");
	}

	public void init(Path configDir) {
		state.load(configDir, LOGGER);
	}
}
