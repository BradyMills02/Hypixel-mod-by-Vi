package vi.modid.skyblock;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which SkyBlock island you're on, read once a second.
 *  - Island: the "Area: X" line in the tab list (Hypixel's Info column). "Dungeon: X" counts too.
 *  - Sub-area: the "⏣ X" line on the sidebar scoreboard.
 * Neither needs anything turned on: both are shown by Hypixel by default.
 */
public final class SkyBlockLocation {
    private static final Pattern AREA = Pattern.compile("^\\s*(?:Area|Dungeon): (.+?)\\s*$");
    // Hypixel now sends its own icon characters (U+E067 area, U+E020 rift) where it used to send ⏣ and ф
    private static final Pattern SUB_AREA = Pattern.compile("^\\s*[⏣ф\\uE067\\uE020] (.+?)\\s*$");

    private static String island = "";
    private static String subArea = "";
    private static int ticks;
    private static Object islandWorld; // the world the island was read in

    private SkyBlockLocation() {}

    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.getConnection() == null) { island = ""; subArea = ""; return; }
        if (++ticks % 20 != 0) return;
        island = readIsland(mc.getConnection());
        islandWorld = mc.level;
        subArea = readSubArea(mc);
    }

    private static String readIsland(ClientPacketListener conn) {
        for (PlayerInfo info : conn.getListedOnlinePlayers()) {
            if (info.getTabListDisplayName() == null) continue;
            Matcher m = AREA.matcher(Text.strip(info.getTabListDisplayName().getString()));
            if (m.matches()) return m.group(1);
        }
        return "";
    }

    private static String readSubArea(Minecraft mc) {
        if (mc.level == null) return "";
        Scoreboard sb = mc.level.getScoreboard();
        Objective obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (obj == null) return "";
        for (PlayerScoreEntry e : sb.listPlayerScores(obj)) {
            PlayerTeam team = sb.getPlayersTeam(e.owner());
            String line = team == null ? e.owner()
                    : team.getPlayerPrefix().getString() + e.owner() + team.getPlayerSuffix().getString();
            Matcher m = SUB_AREA.matcher(Text.strip(line).replaceAll("[^\\p{L}\\p{N}\\p{P}\\p{Z}⏣ф\\uE067\\uE020]", ""));
            if (m.matches()) return m.group(1);
        }
        return "";
    }

    /** Island name exactly as the tab list shows it ("" when unknown / not on SkyBlock). */
    public static String island() { return island; }

    public static String subArea() { return subArea; }

    /**
     * The island of the world you are in right now, "" until it is known. island() can still name the last one for a
     * moment after you change islands.
     */
    public static String islandNow() {
        String map = vi.modid.lodestone.HypixelLocation.mapHere();
        if (map != null) return map;
        Object world = Minecraft.getInstance().level;
        return world != null && world == islandWorld ? island : "";
    }

    /** True only while you are surely in the Hub. */
    public static boolean inHub() { return islandNow().equalsIgnoreCase("Hub"); }

    /** Island name used for tracker buckets: Galatea's tab name changed to "Moonglade Marsh", both map to "Galatea". */
    public static String islandKey() {
        String i = island;
        if (i.isEmpty()) return "Unknown";
        if (isGalatea()) return "Galatea";
        return i;
    }

    public static boolean is(String name) { return island.equalsIgnoreCase(name); }

    public static boolean isGalatea() {
        String i = island.toLowerCase(Locale.ROOT);
        return i.equals("galatea") || i.equals("moonglade marsh");
    }

    public static boolean isTorrhus() { return island.equalsIgnoreCase("Torrhus Canyon"); }

    public static boolean isPark() { return island.equalsIgnoreCase("The Park"); }

    public static boolean isCrimsonIsle() { return island.equalsIgnoreCase("Crimson Isle"); }

    public static boolean isLotusAtoll() { return island.equalsIgnoreCase("Lotus Atoll"); }
}
