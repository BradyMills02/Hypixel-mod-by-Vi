package vi.modid.dungeons;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Reads the rooms out of the 128x128 colour array of the vanilla dungeon map item (hotbar slot 9). Plain Java,
 * no Minecraft classes, so it can be tested on its own. It only uses what the map already shows you.
 *
 * How Hypixel draws the map (as other open-source mods describe it; the Dungeon Debug toggle logs what we see):
 *  - rooms are squares of roomSize pixels (18 on Entrance/F1-F3, 16 on F4+) with a 4 pixel gap between them;
 *  - cells of one big room are joined by filling the gap between them with the room colour;
 *  - doors are a short line in the middle of a gap;
 *  - the room colour tells its type, and a small tick in the room tells if it is cleared (white) or has
 *    every secret found (green), or a red cross for a failed puzzle;
 *  - rooms you can see but nobody opened yet are grey.
 */
public final class DungeonMapScanner {
    private DungeonMapScanner() {}

    public static final int SIZE = 128, GAP = 4, MAX_CELLS = 6;

    // map colour bytes (MapColor id * 4 + shade)
    public static final int C_BLOOD = 18, C_ENTRANCE = 30, C_WHITE = 34, C_TRAP = 62, C_NORMAL = 63,
            C_PUZZLE = 66, C_MINIBOSS = 74, C_FAIRY = 82, C_UNOPENED = 85, C_WITHER_DOOR = 119;

    public enum Type { NORMAL, ENTRANCE, BLOOD, PUZZLE, TRAP, MINIBOSS, FAIRY, UNOPENED }

    public enum State { OPEN, CLEARED, ALL_SECRETS, FAILED }

    public static final class Room {
        public final int id;
        public Type type;
        public State state = State.OPEN;
        /** Grid cells {col, row} this room covers. */
        public final List<int[]> cells = new ArrayList<>();
        Room(int id, Type type) { this.id = id; this.type = type; }

        public double centerCol() { double s = 0; for (int[] c : cells) s += c[0]; return s / cells.size(); }
        public double centerRow() { double s = 0; for (int[] c : cells) s += c[1]; return s / cells.size(); }
        public boolean done() { return state == State.CLEARED || state == State.ALL_SECRETS; }
        /** Rooms that need to be fought through to count as cleared. */
        public boolean needsClearing() {
            return type == Type.NORMAL || type == Type.TRAP || type == Type.MINIBOSS || type == Type.UNOPENED;
        }
        /** Stable key for remembering a room across scans: its top-left cell. */
        public int key() {
            int best = Integer.MAX_VALUE;
            for (int[] c : cells) best = Math.min(best, c[1] * MAX_CELLS + c[0]);
            return best;
        }
    }

    /** Result of one scan. grid[col][row] = index into rooms, or -1 for an empty cell. */
    public static final class Layout {
        public final int roomSize, startX, startY, cols, rows;
        public final int[][] grid;
        public final List<Room> rooms = new ArrayList<>();
        /** Doors: doorRight[col][row] = door between (col,row) and (col+1,row); doorDown likewise. 0 = none, else map colour. */
        public final int[][] doorRight, doorDown;

        Layout(int roomSize, int startX, int startY, int cols, int rows) {
            this.roomSize = roomSize; this.startX = startX; this.startY = startY; this.cols = cols; this.rows = rows;
            grid = new int[cols][rows];
            for (int[] g : grid) Arrays.fill(g, -1);
            doorRight = new int[cols][rows];
            doorDown = new int[cols][rows];
        }

        public Room roomAt(int col, int row) {
            if (col < 0 || row < 0 || col >= cols || row >= rows || grid[col][row] < 0) return null;
            return rooms.get(grid[col][row]);
        }

        public Room entrance() {
            for (Room r : rooms) if (r.type == Type.ENTRANCE) return r;
            return null;
        }

        /** Every grid cell has a room drawn in it (Hypixel fills the whole grid, so then nothing is hidden). */
        public boolean fullyDiscovered() {
            for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
                Room room = roomAt(c, r);
                if (room == null || room.type == Type.UNOPENED) return false;
            }
            return true;
        }
    }

    /** Map pixel of the grid's top-left room on each floor ("E", "F1".."F7", "M1".."M7"), or null if unknown. */
    static int[] startCorner(String floor) {
        if (floor == null || floor.isEmpty()) return null;
        if (floor.equals("E")) return new int[]{22, 22};
        return switch (floor.substring(1)) {
            case "1" -> new int[]{22, 11};
            case "2", "3" -> new int[]{11, 11};
            case "4" -> new int[]{5, 16};
            default -> new int[]{5, 5};
        };
    }

    /** Grid size per floor {cols, rows}. */
    static int[] gridSize(String floor) {
        if (floor == null || floor.isEmpty()) return null;
        if (floor.equals("E")) return new int[]{4, 4};
        return switch (floor.substring(1)) {
            case "1" -> new int[]{4, 5};
            case "2", "3" -> new int[]{5, 5};
            case "4" -> new int[]{6, 5};
            default -> new int[]{6, 6};
        };
    }

    private static int px(byte[] colors, int x, int y) {
        if (x < 0 || y < 0 || x >= SIZE || y >= SIZE) return 0;
        return colors[x + y * SIZE] & 0xFF;
    }

    /** Scans the map. floor may be "" (then the grid is worked out from the green entrance room). Null if no map yet. */
    public static Layout scan(byte[] colors, String floor) {
        if (colors == null || colors.length < SIZE * SIZE) return null;
        // 1. find the entrance: the first green pixel with a long green run to the right and below (ticks are small)
        int ex = -1, ey = -1, rs = 0;
        outer:
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (px(colors, x, y) != C_ENTRANCE) continue;
                int run = 0;
                while (px(colors, x + run, y) == C_ENTRANCE) run++;
                int down = 0;
                while (px(colors, x, y + down) == C_ENTRANCE) down++;
                if (run >= 10 && down >= 10 && run <= 24) { ex = x; ey = y; rs = run; break outer; }
            }
        }
        if (ex < 0) return null;
        int stride = rs + GAP;

        int sx, sy;
        int[] corner = startCorner(floor);
        if (corner != null && Math.floorMod(ex - corner[0], stride) == 0 && Math.floorMod(ey - corner[1], stride) == 0) {
            sx = corner[0]; sy = corner[1];
        } else {
            sx = ex % stride; sy = ey % stride;
        }
        int cols = 0, rows = 0;
        while (cols < MAX_CELLS && sx + cols * stride + rs <= SIZE) cols++;
        while (rows < MAX_CELLS && sy + rows * stride + rs <= SIZE) rows++;
        int[] gs = gridSize(floor);
        if (gs != null && corner != null && sx == corner[0]) { cols = Math.min(cols, gs[0]); rows = Math.min(rows, gs[1]); }

        Layout lay = new Layout(rs, sx, sy, cols, rows);
        int[][] color = new int[cols][rows];
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            int x0 = sx + c * stride, y0 = sy + r * stride;
            color[c][r] = px(colors, x0 + 1, y0 + 1);
        }

        // 2. join cells of one room (the gap next to the cell's top / left edge is filled with the room colour)
        int[] parent = new int[cols * rows];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            int col = color[c][r];
            if (col == 0) continue;
            int x0 = sx + c * stride, y0 = sy + r * stride;
            if (c + 1 < cols && color[c + 1][r] == col && px(colors, x0 + rs + 1, y0 + 1) == col
                    && px(colors, x0 + rs + 2, y0 + 1) == col) union(parent, c * rows + r, (c + 1) * rows + r);
            if (r + 1 < rows && color[c][r + 1] == col && px(colors, x0 + 1, y0 + rs + 1) == col
                    && px(colors, x0 + 1, y0 + rs + 2) == col) union(parent, c * rows + r, c * rows + r + 1);
            // doors: something drawn in the middle of the gap
            if (c + 1 < cols) lay.doorRight[c][r] = px(colors, x0 + rs + 2, y0 + rs / 2);
            if (r + 1 < rows) lay.doorDown[c][r] = px(colors, x0 + rs / 2, y0 + rs + 2);
        }

        // 3. build rooms
        int[] roomOf = new int[cols * rows];
        Arrays.fill(roomOf, -1);
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            if (color[c][r] == 0) continue;
            int root = find(parent, c * rows + r);
            if (roomOf[root] < 0) {
                roomOf[root] = lay.rooms.size();
                lay.rooms.add(new Room(lay.rooms.size(), typeOf(color[c][r])));
            }
            Room room = lay.rooms.get(roomOf[root]);
            room.cells.add(new int[]{c, r});
            lay.grid[c][r] = room.id;
        }

        // 4. ticks: look for tick colours inside each room's cells (not the edges, where neighbours/doors touch)
        for (Room room : lay.rooms) {
            if (room.type == Type.UNOPENED || room.type == Type.ENTRANCE) continue;
            int roomColor = color[room.cells.get(0)[0]][room.cells.get(0)[1]];
            boolean green = false, white = false, red = false;
            for (int[] cell : room.cells) {
                int x0 = sx + cell[0] * stride, y0 = sy + cell[1] * stride;
                for (int y = y0 + 2; y < y0 + rs - 2; y++) for (int x = x0 + 2; x < x0 + rs - 2; x++) {
                    int p = px(colors, x, y);
                    if (p == roomColor) continue;
                    if (p == C_ENTRANCE) green = true;
                    else if (p == C_WHITE) white = true;
                    else if (p == C_BLOOD && room.type != Type.BLOOD) red = true;
                }
            }
            room.state = green ? State.ALL_SECRETS : white ? State.CLEARED : red ? State.FAILED : State.OPEN;
        }
        return lay;
    }

    static Type typeOf(int color) {
        return switch (color) {
            case C_ENTRANCE -> Type.ENTRANCE;
            case C_BLOOD -> Type.BLOOD;
            case C_PUZZLE -> Type.PUZZLE;
            case C_TRAP -> Type.TRAP;
            case C_MINIBOSS -> Type.MINIBOSS;
            case C_FAIRY -> Type.FAIRY;
            case C_NORMAL -> Type.NORMAL;
            default -> Type.UNOPENED; // grey, or a colour we don't know yet
        };
    }

    private static int find(int[] p, int i) { while (p[i] != i) { p[i] = p[p[i]]; i = p[i]; } return i; }

    private static void union(int[] p, int a, int b) { p[find(p, a)] = find(p, b); }
}
