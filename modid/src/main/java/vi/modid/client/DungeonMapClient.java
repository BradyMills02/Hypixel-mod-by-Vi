package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import vi.modid.dungeons.DungeonMapFeature;
import vi.modid.dungeons.DungeonMapScanner;
import vi.modid.dungeons.DungeonMapScanner.Layout;
import vi.modid.dungeons.DungeonMapScanner.Room;
import vi.modid.dungeons.DungeonMapScanner.State;
import vi.modid.dungeons.DungeonMapScanner.Type;
import vi.modid.dungeons.DungeonRun;
import vi.modid.dungeons.RoomSplitter;
import vi.modid.dungeons.ScorePlanner;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Dungeon Map panel. Every 10 ticks it reads the colour array of the map item in hotbar slot 9 (the map Hypixel
 * gives you), finds the rooms, works out who should clear each one and what the party needs for S+, and paints
 * all of that into a small picture. Only the vanilla map is used: no blocks or entities are scanned for rooms.
 * Party dots use the players' positions the game already has (the same ones the vanilla map shows).
 */
public final class DungeonMapClient {
    private static final int CELL = 18, GAP = 4, STRIDE = CELL + GAP, PAD = 5, LINE_H = 10;
    private static final int BG = 0x00000000, STRIPE = 0xFF2A2A2A, OUTLINE_DARK = 0xFF000000;

    private static DungeonMapFeature feature;
    private static int ticks;
    private static Object lastLevel;
    private static final RoomSplitter.Memory memory = new RoomSplitter.Memory();

    // results of the last scan
    private static Layout layout;
    private static Map<Integer, String> owners = new HashMap<>();
    private static Map<String, String> classOf = new HashMap<>();
    private static ScorePlanner.Plan plan;
    private static int[] image; // ARGB, imgW x imgH
    private static int imgW, imgH;
    private static String lastLog = "";

    /** Hypixel's action bar shows "3/7 Secrets" for the room you are standing in. */
    private static final Pattern ACTION_SECRETS = Pattern.compile("(\\d+)/(\\d+) Secrets");
    /** Secrets per room (room key -> {found, total}), from the action bar while someone stood in it. */
    private static final Map<Integer, int[]> secrets = new HashMap<>();
    private static String lastSecretLog = "";

    private DungeonMapClient() {}

    public static void register(DungeonMapFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(DungeonMapClient::tick);
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (!overlay) return;
            try { actionBar(Text.strip(message.getString())); }
            catch (RuntimeException e) { SkyHubClient.LOGGER.warn("[dungeon] map action bar failed", e); }
        });
        HudManager.register(new HudWidget("Dungeon Map", f.x, f.y, f.scale, DungeonMapClient::active, DungeonMapClient::content)
                .where(HudWidget.Where.DUNGEONS).when(HudWidget.When.DUNGEON));
    }

    private static boolean active() {
        if (feature == null || !feature.isEnabled() || !DungeonRun.inDungeon() || layout == null) return false;
        return !(feature.hideInBoss.get() && DungeonRun.bossEntry > 0);
    }

    // ------------------------------------------------------------------ scanning

    private static void tick(Minecraft mc) {
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            layout = null; plan = null; image = null;
            owners = new HashMap<>();
            memory.clear();
            secrets.clear();
        }
        if (feature == null || !feature.isEnabled() || mc.player == null || mc.level == null) return;
        if (++ticks % 10 != 0 || !DungeonRun.inDungeon()) return;
        if (DungeonRun.bossEntry > 0) return; // the boss room has its own map; keep the last dungeon picture
        try {
            scan(mc);
        } catch (RuntimeException e) {
            SkyHubClient.LOGGER.warn("[dungeon] map scan failed", e);
        }
    }

    private static void scan(Minecraft mc) {
        ItemStack stack = mc.player.getInventory().getItem(8);
        if (stack.isEmpty() || stack.get(DataComponents.MAP_ID) == null) return;
        MapItemSavedData data = MapItem.getSavedData(stack, mc.level);
        if (data == null || data.colors == null) return;
        Layout lay = DungeonMapScanner.scan(data.colors, DungeonRun.floor);
        if (lay == null) return;

        // party, with positions on the room grid
        List<RoomSplitter.Player> party = new ArrayList<>();
        Map<String, String> classes = new HashMap<>();
        for (DungeonRun.Member m : DungeonRun.party.values()) {
            double[] pos = gridPos(mc, m.name);
            party.add(new RoomSplitter.Player(m.name, m.cls, m.dead, pos[0], pos[1]));
            classes.put(m.name, m.cls);
        }

        // S+ plan first, so rooms that can be skipped aren't handed to anyone
        ScorePlanner.Plan p = null;
        if (feature.planner.get()) {
            ScorePlanner.Input in = new ScorePlanner.Input();
            in.layout = lay;
            if (DungeonRun.completedRooms > 0 && DungeonRun.clearedPct > 0 && !lay.fullyDiscovered())
                in.totalRooms = (int) Math.round(DungeonRun.completedRooms * 100.0 / DungeonRun.clearedPct);
            in.clearedRooms = DungeonRun.completedRooms;
            in.secretsPct = DungeonRun.secretsPct;
            in.secretsNeededPct = DungeonRun.requiredSecretsPct();
            in.assumeSecretsDone = feature.assumeSecrets.get();
            in.puzzlePenalty = DungeonRun.puzzlesFailed;
            in.deaths = Math.max(0, DungeonRun.deaths);
            in.bonus = DungeonInfoClient.bonus();
            in.roomsAhead = DungeonRun.roomsAhead();
            in.offMapRooms = DungeonRun.floor.equals("E") ? 0 : 1;
            p = ScorePlanner.plan(in);
        }
        Set<Integer> skip = p == null ? Set.of() : p.skippable;
        boolean everyone = feature.puzzles.get().startsWith("Everyone");
        Map<Integer, String> own = feature.splits.get()
                ? RoomSplitter.split(lay, party, everyone, memory, skip) : new HashMap<>();

        layout = lay; plan = p; owners = own; classOf = classes;
        paint();
        if (DungeonRun.debug()) log(mc, lay, own, p);
    }

    /** Reads "N/M Secrets" from the action bar and files it under the room you are standing in. */
    private static void actionBar(String s) {
        if (feature == null || !feature.isEnabled() || layout == null || !DungeonRun.inDungeon() || DungeonRun.bossEntry > 0) return;
        Matcher m = ACTION_SECRETS.matcher(s);
        if (!m.find()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        int col = (int) Math.floor((mc.player.getX() + 200) / 32.0), row = (int) Math.floor((mc.player.getZ() + 200) / 32.0);
        Room room = layout.roomAt(col, row);
        if (room == null) return;
        int found = Integer.parseInt(m.group(1)), total = Integer.parseInt(m.group(2));
        if (total <= 0 || total > 20 || found > total) return;
        int[] old = secrets.get(room.key());
        // never go down (teammates' finds stay counted even if the bar flickers)
        if (old != null && old[1] == total && old[0] > found) return;
        secrets.put(room.key(), new int[]{found, total});
        if (DungeonRun.debug()) {
            String log = room.type + Arrays.toString(room.cells.get(0)) + " " + found + "/" + total + " from '" + s + "'";
            if (!log.equals(lastSecretLog)) { lastSecretLog = log; SkyHubClient.LOGGER.info("[dungeon] map secrets {}", log); }
        }
    }

    /** A player's position on the room grid (room index as a decimal), NaN if they are out of sight. */
    private static double[] gridPos(Minecraft mc, String name) {
        for (Player pl : mc.level.players()) {
            if (!pl.getName().getString().equals(name)) continue;
            return new double[]{(pl.getX() + 200) / 32.0 - 0.5, (pl.getZ() + 200) / 32.0 - 0.5};
        }
        return new double[]{Double.NaN, Double.NaN};
    }

    private static void log(Minecraft mc, Layout lay, Map<Integer, String> own, ScorePlanner.Plan p) {
        StringBuilder sb = new StringBuilder();
        sb.append("floor=").append(DungeonRun.floor).append(" roomPx=").append(lay.roomSize).append(" start=")
                .append(lay.startX).append(',').append(lay.startY).append(" grid=").append(lay.cols).append('x').append(lay.rows);
        int myCol = (int) Math.floor((mc.player.getX() + 200) / 32.0), myRow = (int) Math.floor((mc.player.getZ() + 200) / 32.0);
        Room mine = lay.roomAt(myCol, myRow);
        sb.append(" me=").append(myCol).append(',').append(myRow).append(mine == null ? "(no room on map)" : "(" + mine.type + ")");
        for (Room r : lay.rooms) {
            sb.append(" | ").append(r.type).append(Arrays.toString(r.cells.get(0))).append('x').append(r.cells.size())
                    .append(' ').append(r.state);
            String o = own.get(r.id);
            if (o != null) sb.append(" ->").append(o);
            if (p != null && p.skippable.contains(r.id)) sb.append(" skip");
        }
        if (p != null) sb.append(" | S+ total=").append(p.totalRooms).append(" cleared=").append(p.clearedRooms)
                .append(" need=").append(p.roomsForSPlus).append(" more=").append(p.moreNeeded);
        String s = sb.toString();
        if (!s.equals(lastLog)) { lastLog = s; SkyHubClient.LOGGER.info("[dungeon] map {}", s); }
    }

    // ------------------------------------------------------------------ painting

    private static int typeColor(Type t) {
        return switch (t) {
            case NORMAL -> 0xFF6D4C2F;
            case ENTRANCE -> 0xFF2E7D32;
            case BLOOD -> 0xFFB71C1C;
            case PUZZLE -> 0xFF7B1FA2;
            case TRAP -> 0xFFD35400;
            case MINIBOSS -> 0xFFC9A227;
            case FAIRY -> 0xFFE06090;
            case UNOPENED -> 0xFF454545;
        };
    }

    private static int dim(int c, double f) {
        int r = (int) (((c >> 16) & 0xFF) * f), g = (int) (((c >> 8) & 0xFF) * f), b = (int) ((c & 0xFF) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Paints rooms, joins, doors, stripes and outlines into `image` (text and dots are drawn live). */
    private static void paint() {
        Layout lay = layout;
        imgW = lay.cols * STRIDE - GAP;
        imgH = lay.rows * STRIDE - GAP;
        int[] img = new int[imgW * imgH];
        int[] roomAt = new int[imgW * imgH];
        Arrays.fill(roomAt, -1);

        for (Room r : lay.rooms) {
            int base = typeColor(r.type);
            if (r.done()) base = dim(base, 0.55);
            boolean skip = plan != null && plan.skippable.contains(r.id);
            for (int[] c : r.cells) {
                int x0 = c[0] * STRIDE, y0 = c[1] * STRIDE;
                fillRoom(img, roomAt, r.id, x0, y0, CELL, CELL, base, skip);
                // fill the gap to a neighbouring cell of the same room (and the middle of 2x2 rooms)
                Room right = lay.roomAt(c[0] + 1, c[1]), down = lay.roomAt(c[0], c[1] + 1), diag = lay.roomAt(c[0] + 1, c[1] + 1);
                if (right == r) fillRoom(img, roomAt, r.id, x0 + CELL, y0, GAP, CELL, base, skip);
                if (down == r) fillRoom(img, roomAt, r.id, x0, y0 + CELL, CELL, GAP, base, skip);
                if (right == r && down == r && diag == r) fillRoom(img, roomAt, r.id, x0 + CELL, y0 + CELL, GAP, GAP, base, skip);
            }
        }
        // doors
        for (int c = 0; c < lay.cols; c++) for (int r = 0; r < lay.rows; r++) {
            Room a = lay.roomAt(c, r);
            if (a == null) continue;
            if (lay.doorRight[c][r] != 0 && lay.roomAt(c + 1, r) != null && lay.roomAt(c + 1, r) != a)
                rect(img, c * STRIDE + CELL, r * STRIDE + CELL / 2 - 2, GAP, 4, doorColor(lay.doorRight[c][r]));
            if (lay.doorDown[c][r] != 0 && lay.roomAt(c, r + 1) != null && lay.roomAt(c, r + 1) != a)
                rect(img, c * STRIDE + CELL / 2 - 2, r * STRIDE + CELL, 4, GAP, doorColor(lay.doorDown[c][r]));
        }
        // outlines: two pixels along the inside edge of each owned room
        for (int y = 0; y < imgH; y++) for (int x = 0; x < imgW; x++) {
            int id = roomAt[x + y * imgW];
            if (id < 0) continue;
            String owner = owners.get(id);
            if (owner == null) continue;
            int d = edgeDistance(roomAt, x, y, id);
            if (d == 1) img[x + y * imgW] = classColor(owner);
            else if (d == 2) img[x + y * imgW] = layout.rooms.get(id).done() ? dim(classColor(owner), 0.5) : classColor(owner);
        }
        image = img;
    }

    private static void fillRoom(int[] img, int[] roomAt, int id, int x0, int y0, int w, int h, int color, boolean stripes) {
        for (int y = y0; y < y0 + h; y++) for (int x = x0; x < x0 + w; x++) {
            if (x < 0 || y < 0 || x >= imgW || y >= imgH) continue;
            img[x + y * imgW] = stripes && ((x + y) / 2) % 2 == 0 ? STRIPE : color;
            roomAt[x + y * imgW] = id;
        }
    }

    private static void rect(int[] img, int x0, int y0, int w, int h, int color) {
        for (int y = y0; y < y0 + h; y++) for (int x = x0; x < x0 + w; x++)
            if (x >= 0 && y >= 0 && x < imgW && y < imgH) img[x + y * imgW] = color;
    }

    /** 1 if (x,y) touches a pixel outside its room, 2 if one step further in, else 0. */
    private static int edgeDistance(int[] roomAt, int x, int y, int id) {
        for (int d = 1; d <= 2; d++) {
            for (int[] o : new int[][]{{d, 0}, {-d, 0}, {0, d}, {0, -d}}) {
                int nx = x + o[0], ny = y + o[1];
                if (nx < 0 || ny < 0 || nx >= imgW || ny >= imgH || roomAt[nx + ny * imgW] != id) return d;
            }
        }
        return 0;
    }

    private static int doorColor(int mapColor) {
        if (mapColor == DungeonMapScanner.C_WITHER_DOOR) return 0xFF101010;
        if (mapColor == DungeonMapScanner.C_BLOOD) return 0xFFE53935;
        if (mapColor == DungeonMapScanner.C_UNOPENED) return 0xFF5A5A5A;
        return 0xFF9C7A5B;
    }

    private static int classColor(String player) {
        return DungeonInfoClient.classColor(classOf.getOrDefault(player, ""));
    }

    // ------------------------------------------------------------------ widget

    private static HudWidget.Content content(boolean preview) {
        if (preview && layout == null) return previewContent();
        if (layout == null || image == null) return null;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        List<String[]> lines = infoLines(mc); // {text, colour as hex}
        int textW = 0;
        for (String[] l : lines) textW = Math.max(textW, font.width(l[0]));
        final int w = Math.max(imgW, textW) + PAD * 2;
        final int h = PAD + imgH + 4 + lines.size() * LINE_H + PAD - 2;
        final int ox = PAD + (w - PAD * 2 - imgW) / 2, oy = PAD;
        final int[] img = image;
        final int iw = imgW, ih = imgH;
        final Layout lay = layout;
        final Map<Integer, String> own = owners;
        final ScorePlanner.Plan pl = plan;

        return new HudWidget.Content() {
            public int width() { return w; }
            public int height() { return h; }
            public void draw(GuiGraphicsExtractor g) {
                g.fill(0, 0, w, h, BG);
                // picture: one fill per run of equal pixels
                for (int y = 0; y < ih; y++) {
                    int x = 0;
                    while (x < iw) {
                        int c = img[x + y * iw];
                        int run = 1;
                        while (x + run < iw && img[x + run + y * iw] == c) run++;
                        if (c != 0) g.fill(ox + x, oy + y, ox + x + run, oy + y + 1, c);
                        x += run;
                    }
                }
                // labels and ticks
                for (Room r : lay.rooms) {
                    int[] cell = labelCell(r);
                    int[] sec = feature.secrets.get() ? secrets.get(r.key()) : null;
                    int cx = ox + cell[0] * STRIDE + CELL / 2;
                    int cy = oy + cell[1] * STRIDE + (sec != null ? 1 : CELL / 2 - 4);
                    if (sec != null) {
                        String st = sec[0] + "/" + sec[1];
                        int col = sec[0] >= sec[1] ? GREEN : WHITE;
                        float k = font.width(st) > CELL - 2 ? 0.75f : 1f;
                        g.pose().pushMatrix();
                        g.pose().translate(cx + 1 - font.width(st) * k / 2f, oy + cell[1] * STRIDE + CELL - 8 * k - 1);
                        g.pose().scale(k, k);
                        g.text(font, st, 0, 0, col, true);
                        g.pose().popMatrix();
                    }
                    String o = own.get(r.id);
                    if (r.state == State.FAILED) { g.centeredText(font, "✖", cx + 1, cy, RED); continue; }
                    if (r.done()) {
                        g.centeredText(font, "✔", cx + 1, cy, r.state == State.ALL_SECRETS ? GREEN : WHITE);
                        continue;
                    }
                    if (pl != null && pl.skippable.contains(r.id)) continue;
                    if (o == null || feature.label.get().equals("Off")) continue;
                    String text = feature.label.get().startsWith("Class") ? classLetter(classOf.getOrDefault(o, ""))
                            : o.substring(0, Math.min(2, o.length()));
                    g.text(font, text, cx - font.width(text) / 2 + 1, cy, classColor(o), true);
                }
                // party dots
                if (feature.players.get()) drawPlayers(g, ox, oy);
                // info lines
                int ty = oy + ih + 4;
                for (String[] l : lines) {
                    g.text(font, l[0], PAD, ty, (int) Long.parseLong(l[1], 16));
                    ty += LINE_H;
                }
            }
        };
    }

    /** The cell nearest the middle of a room (where its label goes). */
    private static int[] labelCell(Room r) {
        double cc = r.centerCol(), cr = r.centerRow();
        int[] best = r.cells.get(0);
        double bd = Double.MAX_VALUE;
        for (int[] c : r.cells) {
            double d = Math.hypot(c[0] - cc, c[1] - cr);
            if (d < bd) { bd = d; best = c; }
        }
        return best;
    }

    private static void drawPlayers(GuiGraphicsExtractor g, int ox, int oy) {
        Minecraft mc = Minecraft.getInstance();
        String me = mc.player.getName().getString();
        for (Player pl : mc.level.players()) {
            String name = pl.getName().getString();
            boolean self = name.equals(me);
            if (!self && !DungeonRun.party.containsKey(name)) continue;
            double gx = (pl.getX() + 200) / 32.0 * STRIDE, gy = (pl.getZ() + 200) / 32.0 * STRIDE;
            if (gx < 0 || gy < 0 || gx > imgW || gy > imgH) continue;
            int x = ox + (int) gx, y = oy + (int) gy;
            int s = self ? 2 : 1;
            g.fill(x - s - 1, y - s - 1, x + s + 2, y + s + 2, OUTLINE_DARK);
            g.fill(x - s, y - s, x + s + 1, y + s + 1, self ? WHITE : classColor(name));
        }
    }

    private static String classLetter(String cls) { return cls.isEmpty() ? "?" : cls.substring(0, 1); }

    private static String hex(int c) { return Integer.toHexString(c); }

    private static List<String[]> infoLines(Minecraft mc) {
        List<String[]> out = new ArrayList<>();
        String me = mc.player.getName().getString();
        if (feature.splits.get() && !owners.isEmpty()) {
            int mine = 0;
            for (Map.Entry<Integer, String> e : owners.entrySet()) {
                Room r = layout.rooms.get(e.getKey());
                if (e.getValue().equals(me) && !r.done() && r.type != Type.BLOOD) mine++;
            }
            out.add(new String[]{"Your rooms left: " + mine, hex(classColor(me) == GRAY ? WHITE : classColor(me))});
        } else if (feature.splits.get() && DungeonRun.party.isEmpty()) {
            out.add(new String[]{"Waiting for party classes (tab list)...", hex(GRAY)});
        }
        if (plan != null) {
            if (plan.totalRooms <= 0) {
                out.add(new String[]{"S+: open more rooms to plan", hex(GRAY)});
            } else if (plan.roomsForSPlus < 0) {
                out.add(new String[]{"S+: out of reach (max ~" + plan.scoreIfAllCleared + ")", hex(RED)});
            } else if (plan.moreNeeded == 0) {
                out.add(new String[]{"S+: enough rooms cleared", hex(GREEN)});
            } else {
                String est = plan.mapComplete ? "" : " (est.)";
                out.add(new String[]{"S+: clear " + plan.moreNeeded + " more of " + plan.totalRooms + est, hex(GOLD)});
                if (plan.mapComplete) {
                    out.add(plan.skippable.isEmpty()
                            ? new String[]{"No rooms can be skipped", hex(GRAY)}
                            : new String[]{"Can skip " + plan.skippable.size() + " (striped)", hex(GRAY)});
                }
            }
        }
        return out;
    }

    /** Sample map for Edit HUD. */
    private static HudWidget.Content previewContent() {
        Font font = Minecraft.getInstance().font;
        int cells = 4, w0 = cells * STRIDE - GAP;
        int w = w0 + PAD * 2, h = PAD + w0 + 4 + 2 * LINE_H + PAD - 2;
        int[] cols = {0xFFFF5555, 0xFFFFAA00, 0xFF55FFFF, 0xFFFF55FF};
        return new HudWidget.Content() {
            public int width() { return w; }
            public int height() { return h; }
            public void draw(GuiGraphicsExtractor g) {
                g.fill(0, 0, w, h, BG);
                for (int c = 0; c < cells; c++) for (int r = 0; r < cells; r++) {
                    int x = PAD + c * STRIDE, y = PAD + r * STRIDE;
                    boolean ent = c == 1 && r == 3;
                    g.fill(x, y, x + CELL, y + CELL, ent ? typeColor(Type.ENTRANCE) : typeColor(Type.NORMAL));
                    if (!ent) g.outline(x, y, CELL, CELL, cols[(c + (r < 2 ? 0 : 2)) % 4]);
                }
                g.text(font, "Your rooms left: 4", PAD, PAD + w0 + 4, 0xFFFF5555);
                g.text(font, "S+: clear 12 more of 25", PAD, PAD + w0 + 4 + LINE_H, GOLD);
            }
        };
    }
}
