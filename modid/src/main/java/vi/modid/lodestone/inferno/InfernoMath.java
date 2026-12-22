package vi.modid.lodestone.inferno;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import vi.modid.mining.BazaarPrices;

/**
 * Inferno Minion profit math, ported verbatim from Lodestone Profit Tracker's
 * {@code InfernoMath} (itself ported from the "Skyblock Hub" Electron app's
 * {@code data.js}/{@code math.js}, cross-checked there against the wiki). Same tier
 * times, fuel multipliers, buff bonuses, and drop rates. Parameterized with this repo's
 * {@link BazaarPrices} instead of a static price service -- {@code instantBuy(id)} (the
 * cheapest sell offer) is used for every revenue line and {@code buyOrder(id)} (the best
 * buy order) for every cost line, the same sell-offer/buy-order split the original was
 * built with, just expressed against this repo's own pricing method names.
 *
 * <p>Production and self-craft fuel consumption of Very Crude Gabagool are both priced
 * in full as two separate, honest numbers (not netted against each other) -- this was an
 * explicit later correction on the original project after its first "pooled" version was
 * found to hide the real cost, so this ports the corrected version, not the older one.
 */
public final class InfernoMath {
	private InfernoMath() {
	}

	public static final int TIER_COUNT = 11;

	private static final int[] TIER_SECONDS = {
			1013, 982, 950, 919, 886, 855, 823, 792, 760, 728, 697};

	@SuppressWarnings("unchecked")
	private static final Map<String, Long>[] TIER_SETUP = new Map[]{
			Map.of("DERELICT_ASHE", 80L, "BLAZE_ROD", 80L),
			Map.of("DERELICT_ASHE", 400L, "BLAZE_ROD", 80L),
			Map.of("DERELICT_ASHE", 400L, "BLAZE_ROD", 80L, "MOLTEN_POWDER", 8L),
			Map.of("DERELICT_ASHE", 400L, "BLAZE_ROD", 80L, "MOLTEN_POWDER", 24L),
			Map.of("DERELICT_ASHE", 400L, "BLAZE_ROD", 80L, "MOLTEN_POWDER", 56L),
			Map.of("DERELICT_ASHE", 400L, "BLAZE_ROD", 80L, "MOLTEN_POWDER", 120L),
			Map.of("DERELICT_ASHE", 400L, "BLAZE_ROD", 80L, "MOLTEN_POWDER", 248L),
			Map.of("DERELICT_ASHE", 400L, "BLAZE_ROD", 80L, "MOLTEN_POWDER", 504L),
			Map.of("DERELICT_ASHE", 400L, "BLAZE_ROD", 80L, "MOLTEN_POWDER", 760L, "INFERNO_VERTEX", 16L),
			Map.of("DERELICT_ASHE", 400L, "BLAZE_ROD", 80L, "MOLTEN_POWDER", 1016L, "INFERNO_VERTEX", 64L),
			Map.of("DERELICT_ASHE", 800L, "BLAZE_ROD", 160L, "MOLTEN_POWDER", 1776L, "INFERNO_VERTEX", 112L, "INFERNO_APEX", 1L)};

	public static final double RISING_CELSIUS_PER_MINION = 0.18;
	public static final double RISING_CELSIUS_CAP_COUNT = 10;
	public static final double MITHRIL_BONUS = 0.10;
	public static final double EXPANDER_BONUS = 0.05;
	public static final double FLYCATCHER_BONUS = 0.20;

	public static final double CHILI_RATE = 0.007352;
	public static final double VERTEX_RATE = 0.0001681;
	public static final double REAPER_RATE = 2.183e-6;
	public static final double APEX_RATE = 7.639e-7;
	public static final int APEX_DOUBLE_FROM_TIER_INDEX = 9;
	public static final double GABAGOOL_FISH_RATE = 1.0 / 3927273;
	public static final double CAPSAICIN_BOOST = 0.30;

	public static final long CRUDE_PER_VERY_CRUDE = 192;

	public static final long FUEL_BLOCKS_PER_INFERNO_FUEL = 2;
	public static final long DISTILLATE_PER_INFERNO_FUEL = 6;
	public static final long COAL_PER_HYPERGOLIC = 301;
	public static final double VERY_CRUDE_PER_HYPERGOLIC = 36;
	public static final long COAL_PER_FUEL_GABAGOOL = 1;
	public static final double VERY_CRUDE_PER_FUEL_GABAGOOL = 0.125;

	public record CalcResult(
			double itemsPerDay, double vcMadePerDay, double vcNeededPerDay, double crudeMadePerDay,
			Map<String, Double> dropsPerDay, Map<String, Double> fuelCostQtyPerDay,
			Map<String, Long> setupQty, double chiliPerDay) {
	}

	public static CalcResult calc(InfernoMinionGroup group, double risingCelsiusCount) {
		int tierIndex = group.tierIndex;
		int seconds = TIER_SECONDS[tierIndex];
		InfernoFuel fuel = group.fuel;

		double riseCelsius = RISING_CELSIUS_PER_MINION * Math.min(Math.max(0, risingCelsiusCount), RISING_CELSIUS_CAP_COUNT);
		double slot2Bonus = group.slot2 == Slot2Upgrade.EXPANDER ? EXPANDER_BONUS
				: group.slot2 == Slot2Upgrade.FLYCATCHER ? FLYCATCHER_BONUS : 0;
		double buffs = 1 + riseCelsius + slot2Bonus + (group.mithril ? MITHRIL_BONUS : 0);
		double factor = buffs * (1 + fuel.mult);
		double items = (86400.0 / (2.0 * seconds)) * factor;

		double vcMadePerDay = group.compactor ? items / CRUDE_PER_VERY_CRUDE : 0;
		double crudeMadePerDay = group.compactor ? 0 : items;

		Map<String, Double> drops = new LinkedHashMap<>();
		if (vcMadePerDay > 1e-9) {
			drops.put("VERY_CRUDE_GABAGOOL", vcMadePerDay);
		}
		if (crudeMadePerDay > 1e-9) {
			drops.put("CRUDE_GABAGOOL", crudeMadePerDay);
		}

		boolean isLegendary = fuel == InfernoFuel.LEGENDARY;
		boolean capsaicinOn = isLegendary && group.capsaicin;
		double rareBoost = capsaicinOn ? 1 + CAPSAICIN_BOOST : 1;
		double chiliPerDay = 0;
		if (isLegendary) {
			chiliPerDay = items * CHILI_RATE;
			drops.put("CHILI_PEPPER", chiliPerDay);
			drops.put("INFERNO_VERTEX", items * VERTEX_RATE * rareBoost);
			drops.put("REAPER_PEPPER", items * REAPER_RATE * rareBoost);
			drops.put("INFERNO_APEX", items * APEX_RATE * (tierIndex >= APEX_DOUBLE_FROM_TIER_INDEX ? 2 : 1) * rareBoost);
			drops.put("GABAGOOL_THE_FISH", items * GABAGOOL_FISH_RATE * rareBoost);
			drops.put("HYPERGOLIC_IONIZED_CERAMICS", 1.0);
		}

		boolean craftFuelOn = (fuel == InfernoFuel.RARE || isLegendary) && group.craftFuel;

		Map<String, Double> fuelCostQtyPerDay = new LinkedHashMap<>();
		if (fuel != InfernoFuel.NONE) {
			fuelCostQtyPerDay.put("INFERNO_FUEL_BLOCK", (double) FUEL_BLOCKS_PER_INFERNO_FUEL);
			fuelCostQtyPerDay.put("CRUDE_GABAGOOL_DISTILLATE", (double) DISTILLATE_PER_INFERNO_FUEL);

			if (craftFuelOn) {
				fuelCostQtyPerDay.put("SULPHURIC_COAL", (double) (isLegendary ? COAL_PER_HYPERGOLIC : COAL_PER_FUEL_GABAGOOL));
				double vcNeeded = isLegendary ? VERY_CRUDE_PER_HYPERGOLIC : VERY_CRUDE_PER_FUEL_GABAGOOL;
				fuelCostQtyPerDay.put("VERY_CRUDE_GABAGOOL", vcNeeded);
			} else {
				fuelCostQtyPerDay.put(fuel.bazaarId, 1.0);
			}

			if (capsaicinOn) {
				fuelCostQtyPerDay.put("CAPSAICIN_EYEDROPS_NO_CHARGES", 1.0);
			}
		}
		double vcNeededPerDay = fuelCostQtyPerDay.getOrDefault("VERY_CRUDE_GABAGOOL", 0.0);

		Map<String, Long> setupQty = new LinkedHashMap<>(TIER_SETUP[tierIndex]);
		if (group.compactor) {
			setupQty.merge("SUPER_COMPACTOR_3000", 1L, Long::sum);
		}
		if (group.slot2 == Slot2Upgrade.EXPANDER) {
			setupQty.merge("MINION_EXPANDER", 1L, Long::sum);
		}
		if (group.slot2 == Slot2Upgrade.FLYCATCHER) {
			setupQty.merge("FLYCATCHER_UPGRADE", 1L, Long::sum);
		}
		if (group.mithril) {
			setupQty.merge("MITHRIL_INFUSION", 1L, Long::sum);
		}

		return new CalcResult(items, vcMadePerDay, vcNeededPerDay, crudeMadePerDay, drops, fuelCostQtyPerDay, setupQty, chiliPerDay);
	}

	public record PricedLine(String bazaarId, double qty, double unitPrice, double total) {
	}

	public record BuildResult(
			int totalMinions, double vcMadeTotal, double vcNeededTotal, double vcSpare,
			List<PricedLine> revenueLines, List<PricedLine> costLines, List<PricedLine> setupLines,
			double revenue, double cost, double setup, double profitPerDay, double chiliPerDay) {
	}

	public static BuildResult build(List<InfernoMinionGroup> groups, BazaarPrices prices) {
		int totalMinions = 0;
		for (InfernoMinionGroup g : groups) {
			totalMinions += g.count;
		}
		double risingCelsiusCount = Math.min(totalMinions, RISING_CELSIUS_CAP_COUNT);

		double vcMadeTotal = 0, vcNeededTotal = 0, chiliPerDay = 0;
		Map<String, Double> revenueQty = new LinkedHashMap<>();
		Map<String, Double> costQty = new LinkedHashMap<>();
		Map<String, Long> setupQtyTotal = new LinkedHashMap<>();

		for (InfernoMinionGroup g : groups) {
			if (g.count <= 0) {
				continue;
			}
			CalcResult c = calc(g, risingCelsiusCount);
			vcMadeTotal += c.vcMadePerDay() * g.count;
			vcNeededTotal += c.vcNeededPerDay() * g.count;
			chiliPerDay += c.chiliPerDay() * g.count;
			for (var drop : c.dropsPerDay().entrySet()) {
				revenueQty.merge(drop.getKey(), drop.getValue() * g.count, Double::sum);
			}
			for (var fuelCost : c.fuelCostQtyPerDay().entrySet()) {
				costQty.merge(fuelCost.getKey(), fuelCost.getValue() * g.count, Double::sum);
			}
			for (var setupItem : c.setupQty().entrySet()) {
				setupQtyTotal.merge(setupItem.getKey(), setupItem.getValue() * g.count, Long::sum);
			}
		}

		double vcSpare = vcMadeTotal - vcNeededTotal;
		List<PricedLine> revenueLines = priceLines(revenueQty, prices, true);
		List<PricedLine> costLines = priceLines(costQty, prices, false);
		List<PricedLine> setupLines = priceSetupLines(setupQtyTotal, prices);
		double revenue = sum(revenueLines);
		double cost = sum(costLines);
		double setup = sum(setupLines);

		return new BuildResult(totalMinions, vcMadeTotal, vcNeededTotal, vcSpare,
				revenueLines, costLines, setupLines, revenue, cost, setup, revenue - cost, chiliPerDay);
	}

	private static List<PricedLine> priceLines(Map<String, Double> qtyById, BazaarPrices prices, boolean selling) {
		List<PricedLine> lines = new ArrayList<>();
		for (var entry : qtyById.entrySet()) {
			double unit = selling ? prices.instantBuy(entry.getKey()) : prices.buyOrder(entry.getKey());
			lines.add(new PricedLine(entry.getKey(), entry.getValue(), unit, unit * entry.getValue()));
		}
		return lines;
	}

	private static List<PricedLine> priceSetupLines(Map<String, Long> qtyById, BazaarPrices prices) {
		List<PricedLine> lines = new ArrayList<>();
		for (var entry : qtyById.entrySet()) {
			double unit = prices.buyOrder(entry.getKey());
			lines.add(new PricedLine(entry.getKey(), entry.getValue(), unit, unit * entry.getValue()));
		}
		return lines;
	}

	private static double sum(List<PricedLine> lines) {
		double total = 0;
		for (PricedLine line : lines) {
			total += line.total();
		}
		return total;
	}

	/**
	 * Real coin cost of fuelling one group for {@code days} days at its current tier/fuel/
	 * craftFuel/capsaicin settings, priced at buy-order same as every other cost line. Scaled by
	 * {@code group.count} -- {@link #calc} returns per-minion rates, so a slot's fuel bill must be
	 * multiplied by how many minions are actually in it.
	 */
	public static double fuelCostForDays(InfernoMinionGroup group, int days, BazaarPrices prices) {
		if (group.fuel == InfernoFuel.NONE || group.count <= 0 || days <= 0) {
			return 0;
		}
		CalcResult c = calc(group, 0);
		double perMinionPerDay = 0;
		for (var entry : c.fuelCostQtyPerDay().entrySet()) {
			perMinionPerDay += prices.buyOrder(entry.getKey()) * entry.getValue();
		}
		return perMinionPerDay * group.count * days;
	}

	public static long fuelRemainingMillis(InfernoMinionGroup group, long nowMillis) {
		if (group.fuel == InfernoFuel.NONE || group.fuelExpiresAtMillis < 0) {
			return 0;
		}
		return group.fuelExpiresAtMillis - nowMillis;
	}

	public static String formatDuration(long millis) {
		if (millis <= 0) {
			return "0h";
		}
		long totalMinutes = millis / 60_000;
		long days = totalMinutes / (24 * 60);
		long hours = (totalMinutes % (24 * 60)) / 60;
		long minutes = totalMinutes % 60;
		if (days > 0) {
			return days + " day" + (days == 1 ? "" : "s") + " " + hours + " hour" + (hours == 1 ? "" : "s");
		}
		return hours + "h" + minutes + "m";
	}
}
