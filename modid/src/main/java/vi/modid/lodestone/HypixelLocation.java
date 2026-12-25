package vi.modid.lodestone;

import java.util.Locale;
import java.util.Objects;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonParseException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;

import vi.modid.core.Features;

/**
 * Ported from Lodestone Profit Tracker -- a second, independent island-detection source
 * alongside this repo's own {@code skyblock.SkyBlockLocation} (tab-list "Area:"/
 * "Dungeon:" reading). Not a replacement, and nothing existing is changed to use this --
 * it exists because Lodestone's own user had a real Hypixel setup where the tab list and
 * sidebar scoreboard carried *no* location info at all (confirmed via a direct debug
 * capture there), so Glacite Tunnels, Inferno Minions and the Dungeons RNG Meter use this
 * instead, as the more defensively-verified option.
 *
 * <p>With the Hypixel Mod API mod installed, Hypixel pushes a location packet on every
 * server switch and no command is ever sent. Without it, "/locraw" is sent once per server
 * switch, only on Hypixel and only while one of those features is on. An island change is
 * always a server switch, so there is nothing to poll for in between.
 */
public final class HypixelLocation {
	private static final Logger LOGGER = LoggerFactory.getLogger("skyhub-lodestone");
	/** Hypixel can answer /locraw with limbo data if asked in the first moments after a switch. */
	private static final int LOCRAW_DELAY_TICKS = 40;
	/** How long a /locraw reply counts as ours; later ones were typed by the player and stay in chat. */
	private static final int REPLY_WINDOW_TICKS = 100;

	private static volatile String currentMap;
	/** The world currentMap was sent for. Until the next one arrives, a new world still has the old map name. */
	private static Object mapWorld;
	private static boolean modApi;
	private static boolean locrawPending;
	private static int ticksSinceJoin;
	private static int replyWindow;

	private HypixelLocation() {
	}

	public static void register() {
		modApi = hookModApi();
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			currentMap = null; // not in execute(): the game drops waiting tasks when you leave a server
			client.execute(() -> {
				locrawPending = false;
				replyWindow = 0;
			});
		});
		if (modApi) {
			return;
		}

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
			locrawPending = true;
			ticksSinceJoin = 0;
			replyWindow = 0;
		}));
		ClientTickEvents.END_CLIENT_TICK.register(HypixelLocation::tickFallback);
		ClientReceiveMessageEvents.ALLOW_GAME.register(HypixelLocation::onGameMessage);
	}

	private static boolean hookModApi() {
		if (!FabricLoader.getInstance().isModLoaded("hypixel-mod-api")) {
			LOGGER.info("[LodestoneLocation] Hypixel Mod API not installed; using one /locraw per server switch");
			return false;
		}
		try {
			ModApiImpl.init();
			return true;
		} catch (Throwable t) {
			LOGGER.warn("[LodestoneLocation] Hypixel Mod API hookup failed; using one /locraw per server switch", t);
			return false;
		}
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

	private static void setMap(String map) {
		if (!Objects.equals(map, currentMap)) {
			LOGGER.info("[LodestoneLocation] map changed: \"{}\" -> \"{}\"", currentMap, map);
		}
		currentMap = map;
		mapWorld = Minecraft.getInstance().level;
	}

	/** The map of the world you are in right now, or null while that isn't known yet. */
	public static String mapHere() {
		Object world = Minecraft.getInstance().level;
		return world != null && world == mapWorld ? currentMap : null;
	}

	private static void tickFallback(Minecraft client) {
		if (replyWindow > 0) {
			replyWindow--;
		}
		if (!locrawPending || client.player == null || client.getConnection() == null) {
			return;
		}
		if (++ticksSinceJoin < LOCRAW_DELAY_TICKS || !anyFeatureNeedsLocation() || !onHypixel(client)) {
			return;
		}
		locrawPending = false;
		replyWindow = REPLY_WINDOW_TICKS;
		client.getConnection().sendCommand("locraw");
	}

	private static boolean anyFeatureNeedsLocation() {
		return Features.GLACITE_TUNNELS.isEnabled() || Features.INFERNO_MINIONS.isEnabled()
				|| Features.DUNGEONS_RNG_METER.isEnabled() || Features.MINING_PROFIT.isEnabled()
				|| Features.WAYPOINTS.isEnabled() || Features.MINING_ROUTES.isEnabled() || Features.FORAGING_ROUTES.isEnabled();
	}

	public static boolean onHypixel(Minecraft client) {
		ServerData server = client.getCurrentServer();
		if (server == null) {
			return false;
		}
		String host = server.ip.toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "").replaceFirst("\\.$", "");
		return host.equals("hypixel.net") || host.endsWith(".hypixel.net");
	}

	private static boolean onGameMessage(Component message, boolean overlay) {
		String text = message.getString().trim();
		if (overlay || !text.startsWith("{") || !text.contains("\"server\"")) {
			return true;
		}
		try {
			JsonObject json = JsonParser.parseString(text).getAsJsonObject();
			setMap(json.has("map") ? json.get("map").getAsString() : null);
		} catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
			LOGGER.warn("[LodestoneLocation] failed to parse locraw response: \"{}\"", text, e);
			return true;
		}
		boolean ours = replyWindow > 0;
		replyWindow = 0;
		return !ours;
	}

	/** Only loaded when the Hypixel Mod API mod is installed, so the mod still runs without it. */
	private static final class ModApiImpl {
		static void init() {
			var api = net.hypixel.modapi.HypixelModAPI.getInstance();
			var type = net.hypixel.modapi.packet.impl.clientbound.event.ClientboundLocationPacket.class;
			api.createHandler(type, packet -> {
				String map = packet.getMap().orElse(null);
				Minecraft.getInstance().execute(() -> setMap(map));
			});
			api.subscribeToEventPacket(type);
		}
	}
}
