package vi.modid.routes;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Reads routes people share online. Supported:
 * <ul>
 *   <li>ColeWeight / SkyHanni JSON: {@code [{"x":1,"y":2,"z":3,"r":0,"g":1,"b":0,"options":{"name":"1"}}, ...]}</li>
 *   <li>Skytils exports ({@code <Skytils-Waypoint-Data>(V1):...}) and Skyblocker exports
 *       ({@code [Skyblocker-Waypoint-Data-V1]...}): base64 + gzip around JSON</li>
 *   <li>Any other JSON with x/y/z numbers (or "pos": "x y z") per point, and plain text with one "x y z" per line</li>
 * </ul>
 * Points keep the order they appear in. An export with several named groups becomes several routes.
 */
public final class RouteParser {
    public static final int MAX_POINTS = 5000;
    private static final Pattern LINE_COORDS = Pattern.compile("(-?\\d+(?:\\.\\d+)?)[,\\s]+(-?\\d+(?:\\.\\d+)?)[,\\s]+(-?\\d+(?:\\.\\d+)?)");

    /** A group of points found in the input (name may be null). */
    public record Group(String name, List<Route.Point> points) {}

    /** What was found, plus the detected format for the chat message and the debug log. */
    public record Result(String format, List<Group> groups) {
        public int pointCount() { return groups.stream().mapToInt(g -> g.points().size()).sum(); }
    }

    private RouteParser() {}

    public static Result parse(String raw) {
        if (raw == null) return new Result("empty", List.of());
        String s = raw.trim();
        if (s.isEmpty()) return new Result("empty", List.of());

        String format = "JSON";
        if (s.startsWith("<Skytils-Waypoint-Data>")) {
            int i = s.indexOf(':');
            s = i < 0 ? "" : unpack(s.substring(i + 1));
            format = "Skytils";
        } else if (s.startsWith("[Skyblocker-Waypoint-Data")) {
            int i = s.indexOf(']');
            s = i < 0 ? "" : unpack(s.substring(i + 1));
            format = "Skyblocker";
        } else if (!s.startsWith("[") && !s.startsWith("{")) {
            String unpacked = unpack(s);
            if (unpacked != null && (unpacked.startsWith("[") || unpacked.startsWith("{"))) { s = unpacked; format = "packed JSON"; }
        }
        if (s == null) s = "";

        List<Group> groups = new ArrayList<>();
        JsonElement json = readJson(s);
        if (json != null) {
            Group root = new Group(null, new ArrayList<>());
            walk(json, root, groups);
            if (!root.points().isEmpty()) groups.add(0, root);
            groups.removeIf(g -> g.points().isEmpty());
            if (!groups.isEmpty()) {
                boolean cw = json.isJsonArray() && groups.size() == 1;
                return new Result(cw && "JSON".equals(format) ? "ColeWeight" : format, groups);
            }
        }

        // Plain text: one "x y z" per line (also "x, y, z").
        List<Route.Point> pts = new ArrayList<>();
        for (String line : s.split("\\R")) {
            Matcher m = LINE_COORDS.matcher(line);
            if (!m.find() || pts.size() >= MAX_POINTS) continue;
            pts.add(new Route.Point(floor(m.group(1)), floor(m.group(2)), floor(m.group(3)), null));
        }
        if (pts.isEmpty()) return new Result("unknown", List.of());
        return new Result("plain coordinates", List.of(new Group(null, pts)));
    }

    /** base64 (normal or URL-safe), optionally gzipped. Returns null if it isn't base64. */
    private static String unpack(String b64) {
        String t = b64.trim();
        if (t.isEmpty()) return null;
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(t); }
        catch (IllegalArgumentException e) {
            try { bytes = Base64.getUrlDecoder().decode(t); }
            catch (IllegalArgumentException e2) { return null; }
        }
        if (bytes.length > 2 && (bytes[0] & 0xFF) == 0x1F && (bytes[1] & 0xFF) == 0x8B) {
            try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                byte[] out = in.readNBytes(8 * 1024 * 1024);
                return new String(out, StandardCharsets.UTF_8).trim();
            } catch (Exception e) { return null; }
        }
        return new String(bytes, StandardCharsets.UTF_8).trim();
    }

    private static JsonElement readJson(String s) {
        if (!s.startsWith("[") && !s.startsWith("{")) return null;
        try {
            JsonReader r = new JsonReader(new StringReader(s));
            r.setStrictness(Strictness.LENIENT);
            return JsonParser.parseReader(r);
        } catch (Exception e) {
            return null;
        }
    }

    private static void walk(JsonElement e, Group current, List<Group> groups) {
        if (e == null || e.isJsonNull() || count(groups, current) >= MAX_POINTS) return;
        if (e.isJsonArray()) {
            for (JsonElement c : e.getAsJsonArray()) walk(c, current, groups);
            return;
        }
        if (!e.isJsonObject()) return;
        JsonObject o = e.getAsJsonObject();

        Route.Point p = point(o);
        if (p != null) { current.points().add(p); return; }

        // A named group of waypoints (Skytils "categories", Skyblocker groups, ...).
        if (o.has("waypoints") && o.get("waypoints").isJsonArray()) {
            Group g = new Group(string(o.get("name")), new ArrayList<>());
            groups.add(g);
            walk(o.get("waypoints"), g, groups);
            return;
        }
        for (var entry : o.entrySet()) walk(entry.getValue(), current, groups);
    }

    private static int count(List<Group> groups, Group current) {
        int n = current.points().size();
        for (Group g : groups) if (g != current) n += g.points().size();
        return n;
    }

    /** A JSON object is a point if it has numeric x, y, z, or a "pos" holding them. */
    private static Route.Point point(JsonObject o) {
        String label = string(o.get("name"));
        if (label == null && o.has("options") && o.get("options").isJsonObject()) label = string(o.getAsJsonObject("options").get("name"));
        if (number(o.get("x")) && number(o.get("y")) && number(o.get("z"))) {
            return new Route.Point(floor(o.get("x")), floor(o.get("y")), floor(o.get("z")), label);
        }
        JsonElement pos = o.get("pos");
        if (pos == null) return null;
        if (pos.isJsonObject()) {
            JsonObject po = pos.getAsJsonObject();
            if (number(po.get("x")) && number(po.get("y")) && number(po.get("z")))
                return new Route.Point(floor(po.get("x")), floor(po.get("y")), floor(po.get("z")), label);
        } else if (pos.isJsonArray()) {
            JsonArray a = pos.getAsJsonArray();
            if (a.size() >= 3 && number(a.get(0)) && number(a.get(1)) && number(a.get(2)))
                return new Route.Point(floor(a.get(0)), floor(a.get(1)), floor(a.get(2)), label);
        } else if (pos.isJsonPrimitive()) {
            Matcher m = LINE_COORDS.matcher(pos.getAsString());
            if (m.find()) return new Route.Point(floor(m.group(1)), floor(m.group(2)), floor(m.group(3)), label);
        }
        return null;
    }

    private static boolean number(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) return false;
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isNumber()) return true;
        if (!p.isString()) return false;
        try { Double.parseDouble(p.getAsString().trim()); return true; } catch (NumberFormatException ex) { return false; }
    }

    private static int floor(JsonElement e) { return (int) Math.floor(Double.parseDouble(e.getAsString().trim())); }
    private static int floor(String s) { return (int) Math.floor(Double.parseDouble(s)); }

    private static String string(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) return null;
        String s = e.getAsString().trim();
        return s.isEmpty() ? null : s;
    }

    /** ColeWeight JSON, the format most route sites and mods read. Coordinates are absolute. */
    public static String toColeWeight(Route r) {
        JsonArray a = new JsonArray();
        for (int i = 0; i < r.points.size(); i++) {
            Route.Point p = r.points.get(i);
            JsonObject o = new JsonObject();
            o.addProperty("x", p.x);
            o.addProperty("y", p.y);
            o.addProperty("z", p.z);
            o.addProperty("r", 0);
            o.addProperty("g", 1);
            o.addProperty("b", 0);
            JsonObject opt = new JsonObject();
            opt.addProperty("name", p.label != null ? p.label : String.valueOf(i + 1));
            o.add("options", opt);
            a.add(o);
        }
        return a.toString();
    }
}
