package vi.modid.lodestone.glacite;

import java.nio.file.Path;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.lodestone.PeriodTracker;
import vi.modid.mining.BazaarPrices;
import vi.modid.tracker.ResetArm;
import vi.modid.tracker.TrackerUi;
import vi.modid.tracker.Views;

/**
 * Glacite Tunnels profit tracker, ported from Lodestone Profit Tracker: Hard Stone,
 * Mithril, Titanium, all twelve rough gemstones, Glacite, Umber, Tungsten (the full sack
 * item set), plus Frozen Corpse loot and the Umber/Tungsten/Skeleton Key cost of opening them.
 * Deliberately does NOT include Lodestone's Crystal Hollows/Sludge Tracker or Crimson
 * Isle trackers (both share most of this same item set, since the same ores drop on
 * every mining island) -- excluded per explicit request, not an oversight.
 *
 * <p>One thing from the original is still cut, called out so it's easy to pick up later
 * rather than silently missing: <b>Perfect-tier gemstone craft-up</b> (5 Flawless + a
 * Gemstone Crystal) -- the cascade here stops at Flawless (Rough-&gt;Flawed-&gt;Fine-
 * &gt;Flawless, confirmed 80-for-1 at every tier). Crystal detection needs its own
 * two-line chat correlation this port doesn't include yet.
 */
public class GlaciteTunnelsFeature extends Feature {
	public static final Logger LOGGER = LoggerFactory.getLogger("skyhub-lodestone-glacite");

	public final BazaarPrices prices = new BazaarPrices();
	public PeriodTracker ore;
	public PeriodTracker corpse;

	/** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
	public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
	public final Setting.Choice view = add(TrackerUi.view("mode", Views.DAILY));
	public final ResetArm resetArm = new ResetArm();
	public final Setting.Choice priceMode = add(new Setting.Choice("price_mode", "Price Mode",
			List.of("Instant Sell", "Sell Offer"), "Sell Offer"));
	public final Setting.Slider tax = add(new Setting.Slider("tax", "Bazaar Tax (%)", 1.25, 0, 5, 0.25));
	public final Setting.Slider idle = add(TrackerUi.idleSlider());
	public final Setting.Slider maxLines = add(new Setting.Slider("max_lines", "Max Item Lines", 10, 3, 25, 1));
	public final Setting.Slider hudX = add(new Setting.Slider("hud_x", "Panel X (%)", 1, 0, 100, 1));
	public final Setting.Slider hudY = add(new Setting.Slider("hud_y", "Panel Y (%)", 45, 0, 100, 1));
	public final Setting.Slider hudScale = add(new Setting.Slider("hud_scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
	public final Setting.Action refreshPrices = add(new Setting.Action("refresh_prices", "Bazaar Prices", "Refresh Now", prices::refreshNow));
	public final Setting.Bool mineshaftAdvisor = add(new Setting.Bool("mineshaft_advisor", "Mineshaft Advisor (Check/X worth-mining title)", true));
	public final Setting.Choice mineshaftAdvisorCorpseMode = add(new Setting.Choice("mineshaft_advisor_mode", "Mineshaft Advisor Corpse Counting",
			List.of("Normal", "Lapis Only"), "Normal"));
	public final Setting.Slider advisorX = add(new Setting.Slider("advisor_x", "Advisor Title X (%)", 50, 0, 100, 1));
	public final Setting.Slider advisorY = add(new Setting.Slider("advisor_y", "Advisor Title Y (%)", 25, 0, 100, 1));
	public final Setting.Slider advisorScale = add(new Setting.Slider("advisor_scale", "Advisor Title Size", 1.0, 0.5, 3.0, 0.1));
	public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Sack/Corpse Messages (debug)", false));
	public final Setting.Action reset = add(new Setting.Action("reset", "Profit", "Reset", this::resetCurrent).askFirst());

	public GlaciteTunnelsFeature() {
		super("glacite_tunnels", "Glacite Tunnels Profit Tracker",
				"Mithril/Titanium/Glacite/Umber/Tungsten, all 12 gemstones, and Frozen Corpse loot -- ported from Lodestone Profit Tracker.",
				Category.MINING);
	}

	public void init(Path configDir) {
		ore = new PeriodTracker(configDir.resolve("skyhub_lodestone_glacite_ore.json"), LOGGER);
		corpse = new PeriodTracker(configDir.resolve("skyhub_lodestone_glacite_corpse.json"), LOGGER);
	}

	public void tick() {
		if (!isEnabled()) {
			return;
		}
		prices.tick();
		ore.tick();
		corpse.tick();
	}

	public PeriodTracker.Mode mode() {
		return switch (view.get()) {
			case "Session" -> PeriodTracker.Mode.SESSION;
			case "Total" -> PeriodTracker.Mode.TOTAL;
			default -> PeriodTracker.Mode.DAILY;
		};
	}

	public boolean sellOffer() {
		return "Sell Offer".equals(priceMode.get());
	}

	public long pauseMs() {
		return TrackerUi.ms(idle);
	}

	/** A sack item. Both files share one idea of when you last got something. */
	public void addOre(String name, double amount) {
		ore.addDelta(name, amount, pauseMs());
		corpse.touch(pauseMs());
	}

	/** Corpse loot or a key. */
	public void addCorpse(String name, double amount) {
		corpse.addDelta(name, amount, pauseMs());
		ore.touch(pauseMs());
	}

	public void resetSession() {
		ore.reset(PeriodTracker.Mode.SESSION);
		corpse.reset(PeriodTracker.Mode.SESSION);
	}

	public void resetCurrent() {
		ore.reset(mode());
		corpse.reset(mode());
	}
}
