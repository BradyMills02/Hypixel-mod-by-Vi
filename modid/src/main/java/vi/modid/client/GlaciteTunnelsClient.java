package vi.modid.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.lodestone.PeriodTracker;
import vi.modid.lodestone.glacite.GlaciteItems;
import vi.modid.lodestone.glacite.MineshaftAdvisor;
import vi.modid.lodestone.glacite.GlaciteTunnelsFeature;
import vi.modid.lodestone.sacks.SackLedger;
import vi.modid.lodestone.sacks.SackMessages;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.LowestBinPrices;
import vi.modid.skyblock.Text;
import vi.modid.tracker.TrackerUi;

/**
 * Minecraft-facing glue for Glacite Tunnels: sack chat hook, Frozen Corpse loot block chat hook, tick hook, HUD overlay.
 * Same shape as {@code MiningProfitClient} on purpose, for consistency with the rest of
 * this repo.
 */
public final class GlaciteTunnelsClient {
	private static final long GEM_RATIO = 80;
	private static final String KEY_COST_PSEUDO_ITEM = "__glacite_key_cost";

	private static final Pattern CORPSE_TITLE = Pattern.compile("(LAPIS|TUNGSTEN|UMBER|VANGUARD) CORPSE LOOT!");
	private static final String KEY_SAVED = "LUCKY! Your Resourceful perk saved your key from being consumed!";
	private static final Pattern BONUS_DROP = Pattern.compile("\\+\\d+ bonus drop!");
	private static final Pattern ITEM_LINE = Pattern.compile("(.+?)(?:\\s+x([\\d,]+))?");

	private static GlaciteTunnelsFeature feature;
	private static final SackLedger LEDGER = new SackLedger(true);
	private static String currentCorpseType;
	private static boolean keySaved;
	private static double lastKeyCost;
	private static long lastKeyAt;

	private static ItemStack icon;

	private GlaciteTunnelsClient() {
	}

	public static void register(GlaciteTunnelsFeature f) {
		feature = f;

		vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
			if (overlay) {
				return;
			}
			if (!feature.isEnabled() || !HypixelLocation.isInGlaciteTunnels()) {
				currentCorpseType = null;
				keySaved = false;
				return;
			}

			String plain = message.getString();
			String trimmed = plain.trim();

			if (trimmed.startsWith("[Sacks]")) {
				onSacksMessage(message, plain);
				return;
			}

			LEDGER.onChat(trimmed);
			onCorpseLine(trimmed, plain);
		});

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			feature.tick();
			if (feature.isEnabled() && HypixelLocation.isInGlaciteTunnels()) {
				tickItemPrices();
			}
		});

		// Where.ANYWHERE on purpose: the generic Where filter checks SkyBlockLocation's
		// tab-list reading, confirmed unreliable on real Hypixel setups (see HypixelLocation's
		// class doc) -- so real location gating here goes through the check
		// below instead, same as the chat parsing already does.
		HudManager.register(new HudWidget("Glacite Tunnels Profit", f.hudX, f.hudY, f.hudScale,
				() -> f.isEnabled() && f.showPanel.get() && HypixelLocation.isInGlaciteTunnels(), GlaciteTunnelsClient::content).interactive()
				.where(HudWidget.Where.ANYWHERE).when(HudWidget.When.MINING));

		MineshaftAdvisor.register(f, GlaciteTunnelsFeature.LOGGER);
		HudManager.register(new HudWidget("Mineshaft Advisor", f.advisorX, f.advisorY, f.advisorScale,
				() -> f.isEnabled() && f.mineshaftAdvisor.get() && MineshaftAdvisor.titleText() != null,
				GlaciteTunnelsClient::advisorContent)
				.where(HudWidget.Where.ANYWHERE).when(HudWidget.When.MINING));
	}

	private static HudWidget.Content advisorContent(boolean preview) {
		Minecraft mc = Minecraft.getInstance();
		String title = preview ? "✔ MINE" : MineshaftAdvisor.titleText();
		boolean mine = preview || MineshaftAdvisor.titleIsMine();
		String subtitle = preview ? "Aquamarine (3 corpses)" : MineshaftAdvisor.subtitleText();
		int titleColor = mine ? 0xFF55FF55 : 0xFFFF5555;
		int w = Math.max(mc.font.width(title) * 3, subtitle == null ? 0 : mc.font.width(subtitle));
		int h = mc.font.lineHeight * 3 + 4 + mc.font.lineHeight;
		return new HudWidget.Content() {
			public int width() { return w; }
			public int height() { return h; }
			public void draw(GuiGraphicsExtractor g) {
				int titleW = mc.font.width(title) * 3;
				g.pose().pushMatrix();
				g.pose().translate((w - titleW) / 2f, 0);
				g.pose().scale(3f, 3f);
				g.text(mc.font, title, 0, 0, titleColor);
				g.pose().popMatrix();
				if (subtitle != null) {
					g.text(mc.font, subtitle, (w - mc.font.width(subtitle)) / 2, mc.font.lineHeight * 3 + 4, 0xFFAAAAAA);
				}
			}
		};
	}

	private static void onSacksMessage(net.minecraft.network.chat.Component message, String plain) {
		String hover = Text.allHoverText(message);
		if (hover == null || vi.modid.skyblock.ItemFeed.sackMenuRecently()) { // items put into sacks from their menu
			return;
		}
		if (feature.debug.get()) {
			GlaciteTunnelsFeature.LOGGER.info("[GlaciteSacks] '{}' hover: '{}'", plain, hover);
		}

		for (SackLedger.Change change : LEDGER.read(hover)) {
			if (GlaciteItems.SACK_ITEMS.contains(change.name())) {
				feature.addOre(change.name(), change.amount());
			} else if (feature.debug.get()) {
				GlaciteTunnelsFeature.LOGGER.info("[GlaciteSacks] item not in allow-list: '{}' x{}", change.name(), change.amount());
			}
		}
	}

	private static void onCorpseLine(String trimmed, String rawLine) {
		if (trimmed.equals(KEY_SAVED)) { // may come before or just after the loot
			if (System.currentTimeMillis() - lastKeyAt < 5_000) {
				feature.addCorpse(KEY_COST_PSEUDO_ITEM, -lastKeyCost);
				lastKeyAt = 0;
			} else {
				keySaved = true;
			}
			return;
		}
		Matcher titleMatch = CORPSE_TITLE.matcher(trimmed);
		if (titleMatch.matches()) {
			currentCorpseType = titleMatch.group(1);
			return;
		}
		if (currentCorpseType == null) {
			return;
		}
		if (isClosingBar(trimmed)) {
			String keyName = switch (currentCorpseType) {
				case "UMBER" -> "Umber Key";
				case "TUNGSTEN" -> "Tungsten Key";
				case "VANGUARD" -> "Skeleton Key";
				default -> null; // Lapis corpses need no key
			};
			if (keyName != null && !keySaved) {
				double keyCost = feature.prices.buyOrder(GlaciteItems.bazaarId(keyName));
				if (keyCost > 0) {
					feature.addCorpse(KEY_COST_PSEUDO_ITEM, keyCost);
					lastKeyCost = keyCost;
					lastKeyAt = System.currentTimeMillis();
				}
			}
			currentCorpseType = null;
			keySaved = false;
			return;
		}
		if (trimmed.isEmpty() || trimmed.equals("REWARDS") || BONUS_DROP.matcher(trimmed).matches()) {
			return;
		}

		String cleaned = stripLeadingIcon(trimmed);
		Matcher itemMatch = ITEM_LINE.matcher(cleaned);
		if (!itemMatch.matches()) {
			if (feature.debug.get()) {
				GlaciteTunnelsFeature.LOGGER.info("[GlaciteCorpse] couldn't parse loot line: '{}'", rawLine);
			}
			return;
		}
		String name = itemMatch.group(1).trim();
		long qty = itemMatch.group(2) == null ? 1 : Long.parseLong(itemMatch.group(2).replace(",", ""));
		if ("Glacite Powder".equals(name) || GlaciteItems.SACK_ITEMS.contains(name)) {
			return; // Glacite Powder isn't a priceable item; sack-eligible drops are already counted via [Sacks].
		}
		if (feature.debug.get()) {
			GlaciteTunnelsFeature.LOGGER.info("[GlaciteCorpse] {} corpse loot: {} x{}", currentCorpseType, name, qty);
		}
		feature.addCorpse(name, qty);
	}

	private static boolean isClosingBar(String trimmed) {
		return trimmed.length() >= 10 && trimmed.chars().allMatch(c -> c == '▬');
	}

	private static String stripLeadingIcon(String s) {
		int i = 0;
		while (i < s.length() && (Character.isWhitespace(s.charAt(i)) || (s.charAt(i) >= '\uE000' && s.charAt(i) <= '\uF8FF'))) {
			i++;
		}
		return s.substring(i);
	}

	// -------------------------------------------------------------- display

	private static HudWidget.Content content(boolean preview) {
		if (icon == null) icon = new ItemStack(Items.PACKED_ICE);
		PeriodTracker.Mode mode = feature.mode();
		Panel p = new Panel("Glacite Tunnels", Panel.BLUE, icon);

		if (preview) {
			p.line("Flawless Onyx Gemstone", Panel.WHITE, "x3", Panel.AQUA, "240K", Panel.GOLD);
			p.divider();
			p.line("Profit", Panel.LABEL, "890K", Panel.GREEN, "1.78M/h", Panel.AQUA);
			p.line("Time", Panel.LABEL, "30m 0s", Panel.WHITE, "", Panel.GRAY);
			return footer(p);
		}

		Map<String, Double> values = new HashMap<>();
		double oreTotal = 0, corpseTotal = 0, keySpent = 0;
		boolean oreStarted = !feature.ore.items(mode).isEmpty();
		boolean corpseStarted = !feature.corpse.items(mode).isEmpty();
		if (!oreStarted && !corpseStarted) {
			p.note("Waiting for sack/corpse items...", Panel.GRAY);
			for (String line : SackMessages.SETTING_NEEDED) {
				p.note(line, Panel.GRAY);
			}
			return footer(p);
		}

		Map<String, Long> cascaded = cascadeGemstones(feature.ore.items(mode));
		for (Map.Entry<String, Long> e : cascaded.entrySet()) {
			double value = worth(e.getKey(), e.getValue());
			values.put(e.getKey(), value);
			oreTotal += value;
		}
		for (var e : feature.corpse.items(mode).entrySet()) {
			if (KEY_COST_PSEUDO_ITEM.equals(e.getKey())) {
				keySpent += e.getValue().count;
				continue;
			}
			double value = worth(e.getKey(), e.getValue().count);
			values.merge(e.getKey(), value, Double::sum);
			corpseTotal += value;
		}
		double total = oreTotal + corpseTotal - keySpent;
		long activeMs = Math.max(feature.ore.activeMs(mode, feature.pauseMs()), feature.corpse.activeMs(mode, feature.pauseMs()));

		List<Map.Entry<String, Double>> sorted = new ArrayList<>(values.entrySet());
		sorted.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
		int max = (int) Math.round(feature.maxLines.get());
		int shown = 0;
		Map<String, Long> countByName = new HashMap<>();
		cascaded.forEach(countByName::put);
		for (var e : feature.corpse.items(mode).entrySet()) {
			if (!KEY_COST_PSEUDO_ITEM.equals(e.getKey())) {
				countByName.merge(e.getKey(), (long) e.getValue().count, Long::sum);
			}
		}
		for (var e : sorted) {
			if (shown++ >= max) {
				p.note("+" + (sorted.size() - max) + " more", Panel.GRAY);
				break;
			}
			boolean priced = e.getValue() > 0;
			p.line(e.getKey(), Panel.WHITE, "x" + Text.count(countByName.getOrDefault(e.getKey(), 0L)), Panel.AQUA,
					priced ? Text.coins(e.getValue()) : "n/a", priced ? Panel.GOLD : Panel.RED);
		}
		p.divider();
		p.line("No Corpses", Panel.LABEL, Text.coins(oreTotal), Panel.WHITE, Text.rate(oreTotal, activeMs, true), Panel.AQUA);
		p.line("Spent on keys", Panel.LABEL, Text.coins(keySpent), Panel.RED, "", Panel.GRAY);
		p.line("Profit", Panel.LABEL, Text.coins(total), total >= 0 ? Panel.GREEN : Panel.RED, Text.rate(total, activeMs, true), Panel.AQUA);
		p.line("Time", Panel.LABEL, Text.duration(activeMs), Panel.WHITE,
				feature.ore.isPaused(mode, feature.pauseMs()) ? "Paused" : "", Panel.GRAY);
		if (!feature.prices.isLoaded()) {
			p.note(feature.prices.status(), Panel.RED);
		}
		return footer(p);
	}

	/** For the Profit Summary: {ore, corpse loot, keys spent, active ms}, worked out the same way as the panel. */
	public static double[] summary(PeriodTracker.Mode mode) {
		feature.prices.tick();
		tickItemPrices();
		feature.ore.tick(); // starts a new day even while the tracker is off
		feature.corpse.tick();
		double ore = 0, corpse = 0, keys = 0;
		for (var e : cascadeGemstones(feature.ore.items(mode)).entrySet()) ore += worth(e.getKey(), e.getValue());
		for (var e : feature.corpse.items(mode).entrySet()) {
			if (KEY_COST_PSEUDO_ITEM.equals(e.getKey())) keys += e.getValue().count;
			else corpse += worth(e.getKey(), e.getValue().count);
		}
		long activeMs = Math.max(feature.ore.activeMs(mode, feature.pauseMs()), feature.corpse.activeMs(mode, feature.pauseMs()));
		return new double[]{ore, corpse, keys, activeMs};
	}

	private static void tickItemPrices() {
		ItemPricer.tickShared();
		LowestBinPrices.SHARED.tick();
	}

	/** Bazaar price less tax; items that are not sold there count at lowest BIN (no tax). 0 if neither is known. */
	private static double worth(String name, double count) {
		String id = GlaciteItems.bazaarId(name);
		if (id == null) {
			id = ItemPricer.idFor(name);
		}
		double bazaar = feature.prices.price(id, feature.sellOffer());
		if (bazaar > 0) {
			return count * bazaar * (1 - vi.modid.core.Features.MOD_SETTINGS.taxFraction());
		}
		return count * LowestBinPrices.SHARED.price(id);
	}

	private static HudWidget.Content footer(Panel p) {
		return TrackerUi.footer(p, feature.view, feature.resetArm, feature::resetSession).build();
	}

	/** Rough->Flawed->Fine->Flawless, 80-for-1 at every tier, remainder spills into the lower tier. Perfect tier (5 Flawless + Crystal) is a known cut, see the Feature's class doc. */
	private static Map<String, Long> cascadeGemstones(Map<String, PeriodTracker.ItemCount> items) {
		Map<String, Long> raw = new HashMap<>();
		items.forEach((name, ic) -> raw.put(name, (long) ic.count));
		Map<String, Long> out = new HashMap<>();
		Set<String> consumed = new java.util.HashSet<>();
		String[] types = {"Ruby", "Amber", "Jade", "Amethyst", "Sapphire", "Topaz",
				"Aquamarine", "Citrine", "Onyx", "Peridot", "Jasper", "Opal"};
		for (String type : types) {
			String roughName = "Rough " + type + " Gemstone";
			String flawedName = "Flawed " + type + " Gemstone";
			String fineName = "Fine " + type + " Gemstone";
			String flawlessName = "Flawless " + type + " Gemstone";
			if (!raw.containsKey(roughName) && !raw.containsKey(flawedName) && !raw.containsKey(fineName) && !raw.containsKey(flawlessName)) {
				continue;
			}
			consumed.add(roughName);
			consumed.add(flawedName);
			consumed.add(fineName);
			consumed.add(flawlessName);
			long rough = raw.getOrDefault(roughName, 0L);
			long flawed = raw.getOrDefault(flawedName, 0L) + rough / GEM_RATIO;
			long fine = raw.getOrDefault(fineName, 0L) + flawed / GEM_RATIO;
			long flawless = raw.getOrDefault(flawlessName, 0L) + fine / GEM_RATIO;
			putIfPositive(out, roughName, rough % GEM_RATIO);
			putIfPositive(out, flawedName, flawed % GEM_RATIO);
			putIfPositive(out, fineName, fine % GEM_RATIO);
			putIfPositive(out, flawlessName, flawless);
		}
		raw.forEach((name, count) -> {
			if (!consumed.contains(name)) {
				putIfPositive(out, name, count);
			}
		});
		return out;
	}

	private static void putIfPositive(Map<String, Long> map, String name, long count) {
		if (count > 0) {
			map.put(name, count);
		}
	}
}
