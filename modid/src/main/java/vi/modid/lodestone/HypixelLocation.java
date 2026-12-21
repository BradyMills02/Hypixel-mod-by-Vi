package vi.modid.lodestone;

import java.util.Objects;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/**
 * Ported from Lodestone Profit Tracker -- a second, independent island-detection source
 * alongside this repo's own {@code skyblock.SkyBlockLocation} (tab-list "Area:"/
 * "Dungeon:" reading). Not a replacement, and nothing existing is changed to use this --
 * it exists because Lodestone's own user had a real Hypixel setup where the tab list and
 * sidebar scoreboard carried *no* location info at all (confirmed via a direct debug
 * capture there), so anything this PR adds that needs location gating (Glacite Tunnels,
 * Inferno Minions' Private Island check, Dungeons) uses this instead, as the more
 * defensively-verified option. Sends "/locraw" periodically and parses its JSON {@code
 * "map"} field, cancelling the response before it reaches chat.
 */
public final class HypixelLocation {
	private static final Logger LOGGER = LoggerFactory.getLogger("skyhub-lodestone");
	private static final long REFRESH_INTERVAL_TICKS = 100; // 5s at 20 TPS

	private static volatile String currentMap;
	private static long ticksSinceRefresh = REFRESH_INTERVAL_TICKS;

	private HypixelLocation() {
	}

	public static void register() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.schedule(HypixelLocation::requestUpdate));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null) {
				return;
			}
			ticksSinceRefresh++;
			if (ticksSinceRefresh >= REFRESH_INTERVAL_TICKS) {
				requestUpdate();
			}
		});

		ClientReceiveMessageEvents.ALLOW_GAME.register(HypixelLocation::onGameMessage);
	}

	public static String currentMap() {
		return currentMap;
	}

	public static boolean isInGlaciteTunnels() {
		return "Dwarven Mines".equals(currentMap) || "Mineshaft".equals(currentMap);
	}

	public static boolean isOnPrivateIsland() {
		return "Private Island".equals(currentMap);
	}

	public static boolean isInDungeon() {
		return "Dungeon".equals(currentMap);
	}

	public static boolean isInDungeonHub() {
		return "Dungeon Hub".equals(currentMap);
	}

	private static void requestUpdate() {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || client.getConnection() == null) {
			return;
		}
		ticksSinceRefresh = 0;
		client.getConnection().sendCommand("locraw");
	}

	private static boolean onGameMessage(Component message, boolean overlay) {
		String text = message.getString().trim();
		if (!text.startsWith("{") || !text.contains("\"gametype\"")) {
			return true;
		}
		try {
			JsonObject json = JsonParser.parseString(text).getAsJsonObject();
			String map = json.has("map") ? json.get("map").getAsString() : null;
			if (!Objects.equals(map, currentMap)) {
				LOGGER.info("[LodestoneLocation] locraw map changed: \"{}\" -> \"{}\"", currentMap, map);
			}
			currentMap = map;
		} catch (JsonSyntaxException | IllegalStateException e) {
			LOGGER.warn("[LodestoneLocation] failed to parse locraw response: \"{}\"", text, e);
		}
		return false;
	}
}
