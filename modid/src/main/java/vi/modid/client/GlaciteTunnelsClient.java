package vi.modid.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.lodestone.PeriodTracker;
import vi.modid.lodestone.glacite.GlaciteItems;
import vi.modid.lodestone.glacite.MineshaftAdvisor;
import vi.modid.lodestone.glacite.GlaciteTunnelsFeature;
import vi.modid.lodestone.sacks.PendingCraftOffsets;
import vi.modid.lodestone.sacks.SackMessages;
import vi.modid.skyblock.Text;

/**
 * Minecraft-facing glue for Glacite Tunnels: sack chat hook (with the gemstone-tier and
 * Supercraft corrections), Frozen Corpse loot block chat hook, tick hook, HUD overlay.
 * Same shape as {@code MiningProfitClient} on purpose, for consistency with the rest of
 * this repo.
 */
public final class GlaciteTunnelsClient {
	private static final int BG = 0x00000000, TITLE = 0xFF4FC3F7, WHITE = 0xFFFFFFFF,
			GOLD = 0xFFFFD54F, GRAY = 0xFFAAAAAA, RED = 0xFFFF7070, GREEN = 0xFF7CFC9C;
	private static final long GEM_RATIO = SackMessages.gemTierRatio();
	private static final String KEY_COST_PSEUDO_ITEM = "__glacite_key_cost";

	private static final Pattern CORPSE_TITLE = Pattern.compile("(LAPIS|TUNGSTEN|UMBER) CORPSE LOOT!");
	private static final Pattern BONUS_DROP = Pattern.compile("\\+\\d+ bonus drop!");
	private static final Pattern ITEM_LINE = Pattern.compile("(.+?)(?:\\s+x([\\d,]+))?");

	private static GlaciteTunnelsFeature feature;
	private static final PendingCraftOffsets CRAFT_OFFSETS = new PendingCraftOffsets();
	private static String currentCorpseType;

	private record Row(String left, String right, int leftColor, int rightColor) {
	}

	private GlaciteTunnelsClient() {
	}

	public static void register(GlaciteTunnelsFeature f) {
		feature = f;

		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay || !feature.isEnabled() || !HypixelLocation.isInGlaciteTunnels()) {
				currentCorpseType = null;
				return;
			}

			String plain = message.getString();
			String trimmed = plain.trim();

			if (trimmed.startsWith("[Sacks]")) {
				onSacksMessage(message, plain);
				return;
			}

			onCorpseLine(trimmed, plain);
		});

		ClientTickEvents.END_CLIENT_TICK.register(mc -> feature.tick());

		// Where.ANYWHERE on purpose: the generic Where filter checks SkyBlockLocation's
		// tab-list reading, confirmed unreliable on real Hypixel setups (see HypixelLocation's
		// class doc) -- so real location gating here goes through the locraw-based check
		// below instead, same as the chat parsing already does.
		HudManager.register(new HudWidget("Glacite Tunnels Profit", f.hudX, f.hudY, f.hudScale,
				() -> f.isEnabled() && HypixelLocation.isInGlaciteTunnels(), GlaciteTunnelsClient::content)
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
		if (hover == null) {
			return;
		}
		if (feature.debug.get()) {
			GlaciteTunnelsFeature.LOGGER.info("[GlaciteSacks] '{}' hover: '{}'", plain, hover);
		}

		Set<String> removed = SackMessages.removedItemNames(hover);
		Set<String> added = SackMessages.addedItemNames(hover);

		SackMessages.forEachRemovedItem(hover, (name, amount) -> {
			String nextTier = SackMessages.nextGemTierFor(name);
			if (nextTier == null || !GlaciteItems.SACK_ITEMS.contains(nextTier) || amount < GEM_RATIO) {
				return;
			}
			long crafted = amount / GEM_RATIO;
			if (crafted > 0) {
				CRAFT_OFFSETS.record(nextTier, crafted);
			}
		});

		SackMessages.forEachAddedItem(hover, (name, amount) -> {
			if (!GlaciteItems.SACK_ITEMS.contains(name)) {
				if (feature.debug.get()) {
					GlaciteTunnelsFeature.LOGGER.info("[GlaciteSacks] item not in allow-list: '{}' x{}", name, amount);
				}
				return;
			}
			String rawName = name.startsWith("Enchanted ") ? name.substring("Enchanted ".length()) : null;
			if (rawName != null && (removed.contains(rawName) || added.contains(rawName))) {
				return;
			}
			long net = CRAFT_OFFSETS.consume(name, amount);
			if (net > 0) {
				feature.ore.addDelta(name, net, feature.pauseMs());
			}
		});

		SackMessages.ifSupercraftMessage(plain, (name, amount) -> {
			if (GlaciteItems.SACK_ITEMS.contains(name)) {
				CRAFT_OFFSETS.record(name, amount);
			}
		});
	}

	private static void onCorpseLine(String trimmed, String rawLine) {
		Matcher titleMatch = CORPSE_TITLE.matcher(trimmed);
		if (titleMatch.matches()) {
			currentCorpseType = titleMatch.group(1);
			return;
		}
		if (currentCorpseType == null) {
			return;
		}
		if (isClosingBar(trimmed)) {
			if (!"LAPIS".equals(currentCorpseType)) {
				String keyName = "UMBER".equals(currentCorpseType) ? "Umber Key" : "Tungsten Key";
				String keyId = GlaciteItems.bazaarId(keyName);
				double keyCost = keyId != null ? feature.prices.buyOrder(keyId) : 0;
				if (keyCost > 0) {
					feature.corpse.addDelta(KEY_COST_PSEUDO_ITEM, keyCost, feature.pauseMs());
				}
			}
			currentCorpseType = null;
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
		feature.corpse.addDelta(name, qty, feature.pauseMs());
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
		Minecraft mc = Minecraft.getInstance();
		PeriodTracker.Mode mode = feature.mode();
		List<Row> rows = new ArrayList<>();
		rows.add(new Row("Glacite Tunnels", feature.ore.isPaused(mode, feature.pauseMs()) ? "Paused" : "", TITLE, GRAY));

		if (preview) {
			rows.add(new Row("Profit", "890K", WHITE, GOLD));
			rows.add(new Row("Profit/hr", "1.78M/h", WHITE, GOLD));
			rows.add(new Row("3x Flawless Onyx Gemstone", "240K", WHITE, GOLD));
			return fixedContent(mc, rows);
		}

		Map<String, Double> values = new HashMap<>();
		double oreTotal = 0, corpseTotal = 0, keySpent = 0;
		boolean oreStarted = !feature.ore.items(mode).isEmpty();
		boolean corpseStarted = !feature.corpse.items(mode).isEmpty();
		if (!oreStarted && !corpseStarted) {
			rows.add(new Row("Waiting for sack/corpse items...", "", GRAY, GRAY));
			return fixedContent(mc, rows);
		}

		Map<String, Long> cascaded = cascadeGemstones(feature.ore.items(mode));
		for (Map.Entry<String, Long> e : cascaded.entrySet()) {
			String id = GlaciteItems.bazaarId(e.getKey());
			double price = id != null ? feature.prices.price(id, feature.sellOffer()) : 0;
			double value = e.getValue() * price * (1 - feature.tax.get() / 100.0);
			values.put(e.getKey(), value);
			oreTotal += value;
		}
		for (var e : feature.corpse.items(mode).entrySet()) {
			if (KEY_COST_PSEUDO_ITEM.equals(e.getKey())) {
				keySpent += e.getValue().count;
				continue;
			}
			String id = GlaciteItems.bazaarId(e.getKey());
			double price = id != null ? feature.prices.price(id, feature.sellOffer()) : 0;
			double value = e.getValue().count * price * (1 - feature.tax.get() / 100.0);
			values.merge(e.getKey(), value, Double::sum);
			corpseTotal += value;
		}
		double total = oreTotal + corpseTotal - keySpent;

		long activeMs = Math.max(feature.ore.activeMs(mode, feature.pauseMs()), feature.corpse.activeMs(mode, feature.pauseMs()));
		rows.add(new Row("Profit", Text.coins(total), WHITE, total >= 0 ? GREEN : RED));
		rows.add(new Row("Profit/hr", Text.rate(total, activeMs, true), WHITE, GOLD));
		rows.add(new Row("Time", Text.duration(activeMs), WHITE, GRAY));
		rows.add(new Row("Spent on keys", Text.coins(keySpent), WHITE, RED));
		double oreRate = activeMs > 0 ? oreTotal / (activeMs / 3_600_000.0) : 0;
		rows.add(new Row("No Corpses", Text.coins(oreTotal) + " (" + Text.coins(oreRate) + "/hr)", WHITE, GRAY));
		if (!feature.prices.isLoaded()) {
			rows.add(new Row(feature.prices.status(), "", RED, GRAY));
		}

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
				rows.add(new Row("+" + (sorted.size() - max) + " more", "", GRAY, GRAY));
				break;
			}
			long count = countByName.getOrDefault(e.getKey(), 0L);
			boolean priced = e.getValue() > 0;
			rows.add(new Row(String.format(Locale.ROOT, "%,dx %s", count, e.getKey()),
					priced ? Text.coins(e.getValue()) : "n/a", WHITE, priced ? GOLD : RED));
		}

		return fixedContent(mc, rows);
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

	private static HudWidget.Content fixedContent(Minecraft mc, List<Row> rows) {
		int pad = 4, gap = 12, lineH = mc.font.lineHeight + 2;
		int w = 0;
		for (Row r : rows) {
			w = Math.max(w, mc.font.width(r.left()) + (r.right().isEmpty() ? 0 : gap + mc.font.width(r.right())));
		}
		final int width = w + pad * 2, height = rows.size() * lineH + pad * 2 - 2;
		return new HudWidget.Content() {
			public int width() {
				return width;
			}

			public int height() {
				return height;
			}

			public void draw(GuiGraphicsExtractor g) {
				g.fill(0, 0, width, height, BG);
				int ty = pad;
				for (Row r : rows) {
					g.text(mc.font, r.left(), pad, ty, r.leftColor());
					if (!r.right().isEmpty()) {
						g.text(mc.font, r.right(), width - pad - mc.font.width(r.right()), ty, r.rightColor());
					}
					ty += lineH;
				}
			}
		};
	}
}
