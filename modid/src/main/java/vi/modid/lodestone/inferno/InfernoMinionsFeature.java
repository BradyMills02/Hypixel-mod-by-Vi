package vi.modid.lodestone.inferno;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.lodestone.PeriodTracker;
import vi.modid.mining.BazaarPrices;

/**
 * Inferno Minion profit tracker, ported from Lodestone Profit Tracker: 8 fixed minion
 * slots (count/tier/fuel/upgrades each), the full projected-profit math ({@link
 * InfernoMath}, including the pooled Very Crude Gabagool self-fuel accounting), plus a
 * confirmed/actual side tracked from real drops.
 *
 * <p><b>One real scope cut from the original, called out rather than silently
 * missing</b>: the original tracks Inferno Vertex/Apex/Reaper Pepper/Gabagool the
 * Fish/Hypergolic Ionized Ceramics via an inventory-diff gated to clicking "Collect All"
 * in the minion's own GUI, which needs a hovered-slot mixin accessor this repo doesn't
 * have yet. This port's confirmed side only tracks what already has a real chat signal
 * without that extra machinery: Chili Pepper (a genuine Combat Sack item, Legendary fuel
 * only). The projected math still covers every drop type regardless -- only the
 * *confirmed* tracker is narrower for now.
 */
public class InfernoMinionsFeature extends Feature {
	public static final Logger LOGGER = LoggerFactory.getLogger("skyhub-lodestone-inferno");
	private static final String[] TIERS = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI"};
	private static final List<String> FUELS = List.of("None", "Rare", "Epic", "Legendary");
	private static final List<String> SLOT2S = List.of("None", "Expander", "Flycatcher");

	public final BazaarPrices prices = new BazaarPrices();
	public PeriodTracker confirmed;
	/** Real coins spent on fuel, Session/Daily/Total like {@link #confirmed} -- a single "fuel" key. */
	public PeriodTracker fuelSpent;
	public final InfernoMinionGroup[] groups = new InfernoMinionGroup[8];

	public final Setting.Choice mode = add(new Setting.Choice("mode", "Confirmed Profit Mode",
			List.of("Session", "Daily", "Total"), "Daily"));
	public final Setting.Slider pauseAfter = add(new Setting.Slider("pause_after", "Pause After (min, 0=never)", 3, 0, 30, 1));
	public final Setting.Bool onlyPrivateIsland = add(new Setting.Bool("only_private_island", "Only Track On Private Island", true));
	public final Setting.Slider hudX = add(new Setting.Slider("hud_x", "HUD X (%)", 1, 0, 100, 1));
	public final Setting.Slider hudY = add(new Setting.Slider("hud_y", "HUD Y (%)", 60, 0, 100, 1));
	public final Setting.Slider hudScale = add(new Setting.Slider("hud_scale", "HUD Size", 1.0, 0.5, 3.0, 0.1));
	public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Confirmed Drops (debug)", false));
	public final Setting.Action reset = add(new Setting.Action("reset", "Confirmed Profit", "Reset", this::resetCurrent));

	public final Setting.Group[] slotGroups = new Setting.Group[8];
	public final Setting.Slider[] slotCount = new Setting.Slider[8];
	public final Setting.Choice[] slotTier = new Setting.Choice[8];
	public final Setting.Choice[] slotFuel = new Setting.Choice[8];
	public final Setting.Bool[] slotMithril = new Setting.Bool[8];
	public final Setting.Choice[] slotSlot2 = new Setting.Choice[8];
	public final Setting.Bool[] slotCompactor = new Setting.Bool[8];
	public final Setting.Bool[] slotCraftFuel = new Setting.Bool[8];
	public final Setting.Bool[] slotCapsaicin = new Setting.Bool[8];
	public final Setting.Action[] slotRefuel = new Setting.Action[8];

	public InfernoMinionsFeature() {
		super("inferno_minions", "Inferno Minion Profit Tracker",
				"Projected + confirmed profit from your configured Inferno Minion slots -- ported from Lodestone Profit Tracker.",
				Category.PRIVATE_ISLAND, "Minions");
		for (int i = 0; i < 8; i++) {
			groups[i] = new InfernoMinionGroup();
			int slot = i + 1;
			Setting.Group group = add(new Setting.Group("slot" + slot, "Slot " + slot));
			slotGroups[i] = group;

			slotCount[i] = inGroup(add(new Setting.Slider("slot" + slot + "_count", "Count", 0, 0, 50, 1)), group);
			slotTier[i] = inGroup(add(new Setting.Choice("slot" + slot + "_tier", "Tier", List.of(TIERS), "I")), group);
			slotFuel[i] = inGroup(add(new Setting.Choice("slot" + slot + "_fuel", "Fuel", FUELS, "None")), group);
			slotMithril[i] = inGroup(add(new Setting.Bool("slot" + slot + "_mithril", "Mithril Infusion (+10% speed)", false)), group);
			slotSlot2[i] = inGroup(add(new Setting.Choice("slot" + slot + "_slot2", "Slot 2 Upgrade", SLOT2S, "None")), group);
			slotCompactor[i] = inGroup(add(new Setting.Bool("slot" + slot + "_compactor", "Super Compactor 3000", true)), group);
			slotCraftFuel[i] = inGroup(add(new Setting.Bool("slot" + slot + "_craft_fuel", "Self-Craft Fuel", true)), group);
			slotCapsaicin[i] = inGroup(add(new Setting.Bool("slot" + slot + "_capsaicin", "Capsaicin Eyedrops", false)), group);
			int idx = i;
			slotRefuel[i] = inGroup(add(new Setting.Action("slot" + slot + "_refuel", "Fuel", "Refuel +24h", () -> refuel(idx))), group);
		}
	}

	private <S extends Setting<?>> S inGroup(S setting, Setting.Group group) {
		setting.setGroup(group);
		return setting;
	}

	public void init(Path configDir) {
		confirmed = new PeriodTracker(configDir.resolve("skyhub_lodestone_inferno_confirmed.json"), LOGGER);
		fuelSpent = new PeriodTracker(configDir.resolve("skyhub_lodestone_inferno_fuel_spent.json"), LOGGER);
	}

	public void tick() {
		if (!isEnabled()) {
			return;
		}
		prices.tick();
		confirmed.tick();
		fuelSpent.tick();
		syncGroupsFromSettings();
	}

	/** The Setting objects are the persisted source of truth; keep the plain InfernoMinionGroup objects (what InfernoMath reads) in sync every tick. */
	private void syncGroupsFromSettings() {
		for (int i = 0; i < 8; i++) {
			InfernoMinionGroup g = groups[i];
			g.count = (int) Math.round(slotCount[i].get());
			g.tierIndex = indexOf(TIERS, slotTier[i].get());
			g.fuel = InfernoFuel.valueOf(slotFuel[i].get().toUpperCase(java.util.Locale.ROOT));
			g.mithril = slotMithril[i].get();
			g.slot2 = Slot2Upgrade.valueOf(slotSlot2[i].get().toUpperCase(java.util.Locale.ROOT));
			g.compactor = slotCompactor[i].get();
			g.craftFuel = slotCraftFuel[i].get();
			g.capsaicin = slotCapsaicin[i].get();
		}
	}

	private static int indexOf(String[] arr, String v) {
		for (int i = 0; i < arr.length; i++) {
			if (arr[i].equals(v)) {
				return i;
			}
		}
		return 0;
	}

	private void refuel(int index) {
		InfernoMinionGroup g = groups[index];
		long now = System.currentTimeMillis();
		long base = Math.max(now, g.fuelExpiresAtMillis);
		g.fuelExpiresAtMillis = base + 24L * 60 * 60 * 1000;
		fuelSpent.addDelta("fuel", InfernoMath.fuelCostForDays(g, 1, prices), 0);
	}

	/**
	 * {@code /lodestone inferno fuel <slot> <rare|epic|legendary> [days]} equivalent --
	 * ported 1:1 so the original command (and any keybind that fires it) keeps working
	 * after the switch from the GUI-only original to this repo. Stacks on top of
	 * whatever's already remaining, same as {@link #refuel}/the GUI Refuel button.
	 */
	public String commandFuel(int oneBasedSlot, String fuelType, int days) {
		int index = oneBasedSlot - 1;
		if (index < 0 || index >= groups.length) {
			return "No such Inferno minion slot: " + oneBasedSlot;
		}
		String capitalized = fuelType.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + fuelType.substring(1).toLowerCase(java.util.Locale.ROOT);
		slotFuel[index].set(capitalized);
		InfernoMinionGroup g = groups[index];
		g.fuel = InfernoFuel.valueOf(capitalized.toUpperCase(java.util.Locale.ROOT));
		long now = System.currentTimeMillis();
		long base = Math.max(now, g.fuelExpiresAtMillis);
		g.fuelExpiresAtMillis = base + days * 24L * 60 * 60 * 1000;
		fuelSpent.addDelta("fuel", InfernoMath.fuelCostForDays(g, days, prices), 0);
		long remaining = InfernoMath.fuelRemainingMillis(g, now);
		return "Slot " + oneBasedSlot + " fuelled with " + capitalized + " for " + days + " day(s) -- "
				+ InfernoMath.formatDuration(remaining) + " left.";
	}

	public List<InfernoMinionGroup> activeGroups() {
		List<InfernoMinionGroup> out = new ArrayList<>();
		for (InfernoMinionGroup g : groups) {
			if (g.count > 0) {
				out.add(g);
			}
		}
		return out;
	}

	public PeriodTracker.Mode mode() {
		return switch (mode.get()) {
			case "Session" -> PeriodTracker.Mode.SESSION;
			case "Total" -> PeriodTracker.Mode.TOTAL;
			default -> PeriodTracker.Mode.DAILY;
		};
	}

	public long pauseMs() {
		return (long) (pauseAfter.get() * 60_000);
	}

	public void resetCurrent() {
		confirmed.reset(mode());
		fuelSpent.reset(mode());
	}
}
