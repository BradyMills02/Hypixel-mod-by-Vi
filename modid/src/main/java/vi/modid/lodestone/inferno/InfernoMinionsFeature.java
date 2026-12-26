package vi.modid.lodestone.inferno;

import vi.modid.core.Profiles;
import java.io.IOException;
import vi.modid.core.ConfigManager;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import vi.modid.core.SafeFiles;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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
 * Inferno Minion profit tracker, ported from Lodestone Profit Tracker: 8 fixed minion
 * slots (count/tier/fuel/upgrades each), profit counted from real drops, minus the fuel
 * the slots burn ({@link InfernoFuelLog} says how that becomes a profit per day).
 *
 * <p><b>One real scope cut from the original, called out rather than silently
 * missing</b>: the original tracks Inferno Vertex/Apex/Reaper Pepper/Gabagool the
 * Fish/Hypergolic Ionized Ceramics via an inventory-diff gated to clicking "Collect All"
 * in the minion's own GUI, which needs a hovered-slot mixin accessor this repo doesn't
 * have yet. This port's confirmed side only tracks what already has a real chat signal
 * without that extra machinery: Chili Pepper (a genuine Combat Sack item, Legendary fuel
 * only). The rest can be added by hand with {@code /lodestone inferno edit}.
 */
public class InfernoMinionsFeature extends Feature {
	public static final Logger LOGGER = LoggerFactory.getLogger("skyhub-lodestone-inferno");
	private static final String[] TIERS = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI"};
	private static final List<String> FUELS = List.of("None", "Rare", "Epic", "Legendary");
	private static final List<String> SLOT2S = List.of("None", "Expander", "Flycatcher");

	/** Display name -> bazaar id for every item this tracker can hold, including the 7 with no
	 * automatic chat/inventory signal yet -- used by both pricing and the manual `edit` command. */
	public static final Map<String, String> EDITABLE_ITEMS = new LinkedHashMap<>();
	static {
		EDITABLE_ITEMS.put("Chili Pepper", "CHILI_PEPPER");
		EDITABLE_ITEMS.put("Crude Gabagool", "CRUDE_GABAGOOL");
		EDITABLE_ITEMS.put("Very Crude Gabagool", "VERY_CRUDE_GABAGOOL");
		EDITABLE_ITEMS.put("Inferno Vertex", "INFERNO_VERTEX");
		EDITABLE_ITEMS.put("Inferno Apex", "INFERNO_APEX");
		EDITABLE_ITEMS.put("Reaper Pepper", "REAPER_PEPPER");
		EDITABLE_ITEMS.put("Gabagool the Fish", "GABAGOOL_THE_FISH");
		EDITABLE_ITEMS.put("Hypergolic Ionized Ceramics", "HYPERGOLIC_IONIZED_CERAMICS");
	}

	public final BazaarPrices prices = new BazaarPrices();
	public PeriodTracker confirmed;
	/** What the fuel cost, Session/Daily/Total like {@link #confirmed}, and the profit per day. */
	public InfernoFuelLog fuelLog;
	private static final String SLOTS_FILE = "skyhub_lodestone_inferno_slots.json";
	/** When each slot's fuel runs out, kept across restarts so the same fuel is never paid for twice. */
	private Path expiryFile;
	public final InfernoMinionGroup[] groups = new InfernoMinionGroup[8];

	/** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
	public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
	public final Setting.Choice view = add(TrackerUi.view("mode", Views.DAILY));
	public final ResetArm resetArm = new ResetArm();
	/** Minions work while you are away, so this one starts at never. */
	public final Setting.Slider idle = add(new Setting.Slider("afk_after", "Pause When Idle (min)", 0, 0, 30, 1));
	public final Setting.Bool onlyPrivateIsland = add(new Setting.Bool("only_private_island", "Only Track On Private Island", true));
	public final Setting.Slider hudX = add(new Setting.Slider("hud_x", "Panel X (%)", 1, 0, 100, 1));
	public final Setting.Slider hudY = add(new Setting.Slider("hud_y", "Panel Y (%)", 60, 0, 100, 1));
	public final Setting.Slider hudScale = add(new Setting.Slider("hud_scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
	public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Confirmed Drops (debug)", false));
	public final Setting.Action reset = add(new Setting.Action("reset", "Confirmed Profit", "Reset", this::resetCurrent).askFirst());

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
				"Profit per day from your Inferno Minions: the Chili Peppers that go into your sacks, minus the fuel that burnt. "
						+ "Set up your slots below and press Refuel each time you add fuel.",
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

	public void init() {
		confirmed = new PeriodTracker("skyhub_lodestone_inferno_confirmed.json", LOGGER);
		PeriodTracker fuelBeforeLog = new PeriodTracker("skyhub_lodestone_inferno_fuel_spent.json", LOGGER);
		Profiles.store(this::saveSlots, () -> load(fuelBeforeLog));
	}

	private void load(PeriodTracker fuelBeforeLog) {
		if (Profiles.switched()) {
			loadSlots();
		}
		expiryFile = Profiles.file("skyhub_lodestone_inferno_fuel_expiry.json");
		long[] expiry = SafeFiles.readJson(expiryFile, new Gson(), long[].class, LOGGER);
		for (int i = 0; i < groups.length; i++) {
			groups[i].fuelExpiresAtMillis = expiry != null && i < expiry.length ? expiry[i] : -1;
		}
		fuelLog = new InfernoFuelLog(Profiles.file("skyhub_lodestone_inferno_fuel_log.json"), fuelBeforeLog,
				expiry(), System.currentTimeMillis(), LOGGER);
	}

	/**
	 * The slots are settings, but they describe the minions on one profile. The profile being played has them in
	 * skyhub.json like any setting; this file keeps them for when you come back from another profile.
	 */
	private void saveSlots() {
		JsonObject slots = new JsonObject();
		slotSettings().forEach(s -> slots.add(s.id(), s.toJson()));
		Path file = Profiles.file(SLOTS_FILE);
		try {
			SafeFiles.write(file, slots.toString());
		} catch (IOException e) {
			LOGGER.warn("Failed to save {}", file, e);
		}
	}

	private void loadSlots() {
		JsonObject saved = SafeFiles.readJson(Profiles.file(SLOTS_FILE), new Gson(), JsonObject.class, LOGGER);
		slotSettings().forEach(s -> {
			toDefault(s);
			if (saved == null || !saved.has(s.id())) {
				return;
			}
			try {
				s.fromJson(saved.get(s.id()));
			} catch (RuntimeException e) {
				LOGGER.warn("Bad saved value for {}", s.id());
			}
		});
		syncGroupsFromSettings();
		ConfigManager.save();
	}

	private static <T> void toDefault(Setting<T> s) {
		s.set(s.defaultValue());
	}

	private Stream<Setting<?>> slotSettings() {
		List<Setting.Group> slots = Arrays.asList(slotGroups);
		return settings().stream().filter(s -> s.persistent() && slots.contains(s.group()));
	}

	private long[] expiry() {
		return Arrays.stream(groups).mapToLong(g -> g.fuelExpiresAtMillis).toArray();
	}

	private void saveExpiry() {
		if (expiryFile == null) {
			return;
		}
		try {
			SafeFiles.write(expiryFile, new Gson().toJson(expiry()));
		} catch (IOException e) {
			LOGGER.warn("Failed to save {}", expiryFile, e);
		}
	}

	public void tick() {
		if (!isEnabled()) {
			return;
		}
		prices.tick();
		priceFuel();
		confirmed.tick();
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
		syncGroupsFromSettings(); // tick() skips this entirely while the tracker is disabled -- don't
		// let a stale (default-NONE-fuel) InfernoMinionGroup silently cost nothing when fuelling.
		addFuel(index, 1);
	}

	private void addFuel(int index, int days) {
		InfernoMinionGroup g = groups[index];
		long now = System.currentTimeMillis();
		long base = Math.max(now, g.fuelExpiresAtMillis);
		g.fuelExpiresAtMillis = base + days * InfernoFuelLog.DAY;
		saveExpiry();
		fuelLog.add(index, base, days * InfernoFuelLog.DAY, InfernoMath.fuelItems(g, days), now);
		priceFuel();
	}

	/** Fuel added before the prices had loaded gets its cost as soon as they have. */
	private void priceFuel() {
		if (prices.isLoaded()) {
			fuelLog.price(prices::buyOrder, System.currentTimeMillis());
		}
	}

	/** {@code /lodestone inferno unfuel <slot> <days>} -- the exact inverse of {@link #refuel}/
	 * {@link #commandFuel}: removes days*24h from the countdown (floored at the "never fuelled"
	 * sentinel) and takes back what that fuel cost when it was added. */
	public String commandUnfuel(int oneBasedSlot, int days) {
		int index = oneBasedSlot - 1;
		if (index < 0 || index >= groups.length) {
			return "No such Inferno minion slot: " + oneBasedSlot;
		}
		if (days <= 0) {
			return "Days must be positive.";
		}
		InfernoMinionGroup g = groups[index];
		if (g.fuelExpiresAtMillis >= 0) {
			g.fuelExpiresAtMillis = Math.max(-1, g.fuelExpiresAtMillis - days * InfernoFuelLog.DAY);
			saveExpiry();
		}
		double refund = fuelLog.takeOut(index, days * InfernoFuelLog.DAY, System.currentTimeMillis());
		return "Slot " + oneBasedSlot + " unfuelled " + days + " day(s), refunded " + Math.round(refund) + " coins.";
	}

	/** {@code /lodestone inferno edit <item> <amount>} -- manual correction/fallback for the drops
	 * this port's confirmed side can't always see automatically (see the class doc's scope note). */
	public String commandEdit(String bazaarId, int amount) {
		for (var e : EDITABLE_ITEMS.entrySet()) {
			if (e.getValue().equals(bazaarId)) {
				confirmed.addDelta(e.getKey(), amount, pauseMs());
				return "Edited " + e.getKey() + " by " + amount + ".";
			}
		}
		return "Unknown Inferno item id: " + bazaarId;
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
		syncGroupsFromSettings();
		String capitalized = fuelType.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + fuelType.substring(1).toLowerCase(java.util.Locale.ROOT);
		slotFuel[index].set(capitalized);
		InfernoMinionGroup g = groups[index];
		g.fuel = InfernoFuel.valueOf(capitalized.toUpperCase(java.util.Locale.ROOT));
		addFuel(index, days);
		ConfigManager.save(); // the fuel type chosen above has to survive a restart too
		long remaining = InfernoMath.fuelRemainingMillis(g, System.currentTimeMillis());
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
		return switch (view.get()) {
			case "Session" -> PeriodTracker.Mode.SESSION;
			case "Total" -> PeriodTracker.Mode.TOTAL;
			default -> PeriodTracker.Mode.DAILY;
		};
	}

	public long pauseMs() {
		return TrackerUi.ms(idle);
	}

	public void resetSession() {
		confirmed.reset(PeriodTracker.Mode.SESSION);
		fuelLog.reset(PeriodTracker.Mode.SESSION, System.currentTimeMillis());
	}

	public void resetCurrent() {
		confirmed.reset(mode());
		fuelLog.reset(mode(), System.currentTimeMillis());
	}
}
