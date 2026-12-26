package vi.modid.dungeons;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Reads what Odin's "/dwp export" copies: JSON of room name to waypoints, or that JSON gzipped and Base64 coded.
 * The text comes from other players, so sizes and numbers are limited and broken waypoints are skipped.
 */
public final class OdinWaypointParser {
    private OdinWaypointParser() {}

    private static final int MAX_BYTES = 8 * 1024 * 1024, MAX_WAYPOINTS = 50_000, MAX_PER_ROOM = 1_000;
    private static final int MAX_NAME = 64; // the longest real room name is far shorter
    private static final int GREEN = 0xFF55FF55;
    /** Names of a box's or position's numbers: today's, then the ones older Odin files have. */
    private static final String[][] BOX = {
            {"minX", "minY", "minZ", "maxX", "maxY", "maxZ"},
            {"field_1323", "field_1322", "field_1321", "field_1320", "field_1325", "field_1324"},
            {"field_72340_a", "field_72338_b", "field_72339_c", "field_72336_d", "field_72337_e", "field_72334_f"}};
    private static final String[][] POS = {{"x", "y", "z"}, {"field_11175", "field_11174", "field_11173"}};

    public record Result(Map<String, List<OdinWaypoint>> rooms, int count, int skipped) {}

    /** @throws IllegalArgumentException if this isn't an Odin waypoint export; the message is fit to show the player */
    public static Result parse(String text) {
        String s = text.trim();
        if (s.startsWith("http")) throw new IllegalArgumentException("That's a link. Open it, copy all of its text, then import.");
        if (s.length() > MAX_BYTES) throw new IllegalArgumentException("That's too big to be a waypoint list.");
        JsonElement json;
        try { json = JsonParser.parseString(s.startsWith("{") ? s : unpack(s)); }
        catch (IOException | RuntimeException e) { throw new IllegalArgumentException("That isn't an Odin waypoint export, or part of it is missing."); }
        if (!json.isJsonObject()) throw new IllegalArgumentException("That isn't an Odin waypoint export.");

        Map<String, List<OdinWaypoint>> rooms = new LinkedHashMap<>();
        int count = 0, skipped = 0;
        for (var room : json.getAsJsonObject().entrySet()) {
            if (!room.getValue().isJsonArray() || room.getKey().length() > MAX_NAME) continue;
            List<OdinWaypoint> list = new ArrayList<>();
            for (JsonElement e : room.getValue().getAsJsonArray()) {
                OdinWaypoint w = null;
                if (count < MAX_WAYPOINTS && list.size() < MAX_PER_ROOM) {
                    try { w = waypoint(e.getAsJsonObject()); }
                    catch (RuntimeException ignored) {} // counted as skipped below
                }
                if (w == null) { skipped++; continue; }
                list.add(w);
                count++;
            }
            if (!list.isEmpty()) rooms.put(room.getKey(), list);
        }
        if (count == 0) throw new IllegalArgumentException("There are no dungeon waypoints in that.");
        return new Result(rooms, count, skipped);
    }

    private static String unpack(String s) throws IOException {
        byte[] packed = Base64.getMimeDecoder().decode(s); // ignores line breaks
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(packed))) {
            byte[] out = in.readNBytes(MAX_BYTES + 1);
            if (out.length > MAX_BYTES) throw new IOException("too big");
            return new String(out, StandardCharsets.UTF_8);
        }
    }

    private static OdinWaypoint waypoint(JsonObject o) {
        double[] p = numbers(o.has("blockPos") ? o.getAsJsonObject("blockPos") : o, POS, 512);
        double[] b = o.has("aabb") ? numbers(o.getAsJsonObject("aabb"), BOX, 64) : null;
        if (p == null) return null;
        if (b == null) b = new double[]{0, 0, 0, 1, 1, 1};
        boolean filled = o.has("filled") && o.get("filled").getAsBoolean();
        return new OdinWaypoint((int) p[0], (int) p[1], (int) p[2], color(o.get("color")), filled,
                b[0], b[1], b[2], b[3], b[4], b[5], title(o.get("title")), secret(o));
    }

    /** Older files say "secret": true, newer ones "type": "SECRET". */
    private static boolean secret(JsonObject o) {
        if (o.has("type") && o.get("type").isJsonPrimitive()) return o.get("type").getAsString().equals("SECRET");
        return o.has("secret") && o.get("secret").isJsonPrimitive() && o.get("secret").getAsBoolean();
    }

    /** The numbers under the first set of names that is there, or null if none is or one is out of range. */
    private static double[] numbers(JsonObject o, String[][] names, double limit) {
        for (String[] set : names) {
            if (!o.has(set[0])) continue;
            double[] out = new double[set.length];
            for (int i = 0; i < set.length; i++) {
                out[i] = o.get(set[i]).getAsDouble();
                if (!(Math.abs(out[i]) <= limit)) return null; // also catches NaN
            }
            return out;
        }
        return null;
    }

    /** "#RRGGBBAA" or "#RRGGBB" to ARGB. */
    private static int color(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) return GREEN;
        String h = e.getAsString().replace("#", "");
        try {
            long v = Long.parseLong(h, 16);
            if (h.length() == 6) return (int) (0xFF000000L | v);
            if (h.length() == 8) return (int) ((v >>> 8) | (v << 24));
        } catch (NumberFormatException ignored) {}
        return GREEN;
    }

    private static String title(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) return null;
        String t = e.getAsString().replaceAll("\\p{Cntrl}", " ").strip();
        if (t.length() > 60) t = t.substring(0, 60);
        return t.isEmpty() ? null : t;
    }
}
