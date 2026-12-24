package vi.modid.lodestone.glacite;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import vi.modid.lodestone.HypixelLocation;

/**
 * Shows a check/X advisory when entering a Glacite Mineshaft, saying whether it's worth
 * mining based on the shaft's type and how many Frozen Corpses it holds -- ported 1:1
 * from Lodestone's MineshaftAdvisor, including both corpse-threshold tables (NORMAL and
 * Lapis-only, the user's own real profit-per-hour numbers).
 *
 * <p>Deliberately chat-free: entry detection comes from {@link HypixelLocation#currentMap()}
 * flipping to "Mineshaft", type comes from the sidebar scoreboard's abbreviated code (e.g.
 * "AQUA_1", "TOPA_1"), corpse count comes from tab-list rows matching "&lt;Type&gt;: NOT
 * LOOTED"/"LOOTED". Only AQUA/TOPA are confirmed codes; the rest assume the same
 * "first 4 letters, uppercase" pattern.
 *
 * <p>MINE is announced the instant the corpse count reaches its threshold; SKIP is only
 * concluded after waiting out nearly the full realistic discovery window (corpses can
 * take 20-70+ real seconds to show up in the tab list), so the two aren't symmetric.
 */
public final class MineshaftAdvisor {
	private static final Pattern SCOREBOARD_TYPE_PATTERN = Pattern.compile("([A-Z]{4})(?:_\\S+)?$");
	private static final Pattern CORPSE_ROW_PATTERN = Pattern.compile("(Lapis|Tungsten|Umber|Vanguard): (NOT LOOTED|LOOTED)");
	private static final Pattern LAPIS_ROW_PATTERN = Pattern.compile("Lapis: (NOT LOOTED|LOOTED)");

	private static final Map<String, Integer> CORPSE_THRESHOLD = Map.ofEntries(
			Map.entry("ONYX", 3),
			Map.entry("AQUA", 3),
			Map.entry("CITR", 3),
			Map.entry("PERI", 3),
			Map.entry("JASP", 2),
			Map.entry("AMBE", 4),
			Map.entry("SAPP", 4),
			Map.entry("JADE", 4),
			Map.entry("AMET", 4),
			Map.entry("OPAL", 4),
			Map.entry("TOPA", 4));

	private static final Map<String, Integer> LAPIS_ONLY_THRESHOLD = Map.ofEntries(
			Map.entry("JASP", 3),
			Map.entry("PERI", 3),
			Map.entry("ONYX", 3),
			Map.entry("AQUA", 4),
			Map.entry("CITR", 4),
			Map.entry("AMBE", 4));

	private static final String RUBY_CODE = "RUBY";
	/** The Fairy mineshaft: one Vanguard corpse and nothing else, so there is no count to wait for. */
	private static final String VANGUARD_CODE = "FAIR";
	private static final int TYPE_POLL_TIMEOUT_TICKS = 200;
	private static final int CORPSE_MAX_WAIT_TICKS = 1200;

	private enum Phase { NONE, WAITING_FOR_TYPE, WAITING_FOR_CORPSES }

	private static boolean wasInMineshaft = false;
	private static Phase phase = Phase.NONE;
	private static int ticksRemaining = 0;
	private static String pendingCode = null;

	private static volatile String titleText;
	private static volatile boolean titleIsMine;
	private static volatile String subtitleText;
	private static volatile long expiresAtMillis;

	private MineshaftAdvisor() {
	}

	public static void register(GlaciteTunnelsFeature feature, Logger logger) {
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			boolean inMineshaft = HypixelLocation.isInGlaciteTunnels() && "Mineshaft".equals(HypixelLocation.currentMap());
			if (!inMineshaft) {
				phase = Phase.NONE;
				wasInMineshaft = false;
				return;
			}
			if (!wasInMineshaft && enabled(feature)) {
				if (feature.debug.get()) {
					logger.info("[MineshaftAdvisor] entered a mineshaft -- polling scoreboard for a type code");
				}
				phase = Phase.WAITING_FOR_TYPE;
				ticksRemaining = TYPE_POLL_TIMEOUT_TICKS;
			}
			wasInMineshaft = true;

			switch (phase) {
				case WAITING_FOR_TYPE -> {
					String code = readScoreboardTypeCode();
					if (code != null) {
						onTypeFound(code, feature, logger);
					} else if (--ticksRemaining <= 0) {
						phase = Phase.NONE;
						showAdvice(false, "Unknown/Special", -1);
					}
				}
				case WAITING_FOR_CORPSES -> {
					int corpses = countCorpsesFromTabList(feature);
					int threshold = thresholdFor(pendingCode, feature);
					if (corpses >= threshold) {
						phase = Phase.NONE;
						showAdvice(true, pendingCode, corpses);
					} else if (--ticksRemaining <= 0) {
						phase = Phase.NONE;
						showAdvice(false, pendingCode, corpses);
					}
				}
				case NONE -> {
				}
			}
		});
	}

	private static boolean enabled(GlaciteTunnelsFeature feature) {
		return feature.isEnabled() && feature.mineshaftAdvisor.get();
	}

	private static boolean lapisOnlyMode(GlaciteTunnelsFeature feature) {
		return "Lapis Only".equals(feature.mineshaftAdvisorCorpseMode.get());
	}

	private static int thresholdFor(String code, GlaciteTunnelsFeature feature) {
		Map<String, Integer> table = lapisOnlyMode(feature) ? LAPIS_ONLY_THRESHOLD : CORPSE_THRESHOLD;
		return table.getOrDefault(code, Integer.MAX_VALUE);
	}

	private static void onTypeFound(String code, GlaciteTunnelsFeature feature, Logger logger) {
		phase = Phase.NONE;
		if (RUBY_CODE.equals(code)) {
			showAdvice(false, "Ruby", -1);
			return;
		}
		if (VANGUARD_CODE.equals(code)) {
			show("VANGUARD", true, "One Vanguard corpse, needs a Skeleton Key");
			return;
		}
		Map<String, Integer> table = lapisOnlyMode(feature) ? LAPIS_ONLY_THRESHOLD : CORPSE_THRESHOLD;
		if (!table.containsKey(code)) {
			showAdvice(false, code, -1);
			return;
		}
		if (feature.debug.get()) {
			logger.info("[MineshaftAdvisor] entered {} -- watching corpse count", code);
		}
		pendingCode = code;
		phase = Phase.WAITING_FOR_CORPSES;
		ticksRemaining = CORPSE_MAX_WAIT_TICKS;
	}

	private static String readScoreboardTypeCode() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null) {
			return null;
		}
		Scoreboard scoreboard = minecraft.level.getScoreboard();
		Objective sidebar = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (sidebar == null) {
			return null;
		}
		for (PlayerScoreEntry entry : scoreboard.listPlayerScores(sidebar)) {
			PlayerTeam team = scoreboard.getPlayersTeam(entry.owner());
			String prefix = team != null ? team.getPlayerPrefix().getString() : "";
			String suffix = team != null ? team.getPlayerSuffix().getString() : "";
			String line = (prefix + entry.ownerName().getString() + suffix).replaceAll("§.", "").trim();
			Matcher matcher = SCOREBOARD_TYPE_PATTERN.matcher(line);
			if (matcher.find()) {
				return matcher.group(1);
			}
		}
		return null;
	}

	private static int countCorpsesFromTabList(GlaciteTunnelsFeature feature) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.getConnection() == null) {
			return 0;
		}
		Pattern rowPattern = lapisOnlyMode(feature) ? LAPIS_ROW_PATTERN : CORPSE_ROW_PATTERN;
		PlayerTabOverlay tabList = minecraft.gui.hud.getTabList();
		int count = 0;
		for (PlayerInfo info : minecraft.getConnection().getOnlinePlayers()) {
			String line = tabList.getNameForDisplay(info).getString().replaceAll("§.", "").trim();
			if (rowPattern.matcher(line).matches()) {
				count++;
			}
		}
		return count;
	}

	private static void showAdvice(boolean mine, String label, int corpses) {
		show(mine ? "✔ MINE" : "✖ SKIP", mine, corpses < 0 ? label : label + " (" + corpses + " corpse" + (corpses == 1 ? "" : "s") + ")");
	}

	private static void show(String title, boolean mine, String subtitle) {
		titleText = title;
		titleIsMine = mine;
		subtitleText = subtitle;
		expiresAtMillis = System.currentTimeMillis() + 5000;
	}

	public static String titleText() {
		return System.currentTimeMillis() <= expiresAtMillis ? titleText : null;
	}

	public static boolean titleIsMine() {
		return titleIsMine;
	}

	public static String subtitleText() {
		return subtitleText;
	}
}
