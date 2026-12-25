package vi.modid.dungeons;

import com.google.gson.Gson;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import vi.modid.client.SkyHubClient;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which dungeon room you are standing in, by name, and how it is turned. A room is recognised by the column of blocks
 * in the middle of each 32 block cell it covers: the column's fingerprint is looked up in rooms.json (from Odin, see
 * ODIN_LICENSE.txt). Only reads chunks the server already sent.
 */
public final class DungeonRooms {
    private DungeonRooms() {}

    private static final int GRID = 6;
    /** Fingerprint of a cell with nothing in it. */
    private static final int EMPTY = -318865360;

    /** An entry of rooms.json. */
    public record Info(String name, String shape, int[] cores) {}

    /** The room you are in. */
    public record Current(String name, RoomShape.Placement placement) {}

    private static Map<Integer, Info> byCore = Map.of();
    private static final Info[] cells = new Info[GRID * GRID];
    private static final int[] roof = new int[GRID * GRID];
    private static final int[] logged = new int[GRID * GRID];
    private static Object lastLevel;
    private static int ticks;
    private static Current current;
    private static String lastLog = "";

    /** The room you are in, or null outside dungeons, in the boss room and while the room isn't known yet. */
    public static Current current() { return current; }

    /** Every room name we can recognise. */
    public static boolean known(String name) {
        for (Info i : byCore.values()) if (i.name().equals(name)) return true;
        return false;
    }

    public static void register() {
        byCore = load();
        ClientTickEvents.END_CLIENT_TICK.register(DungeonRooms::tick);
    }

    private static Map<Integer, Info> load() {
        Map<Integer, Info> out = new HashMap<>();
        try (InputStream in = DungeonRooms.class.getResourceAsStream("/assets/modbyvi/dungeons/rooms.json")) {
            for (Info i : new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Info[].class))
                for (int core : i.cores()) out.put(core, i);
        } catch (Exception e) {
            SkyHubClient.LOGGER.warn("[dungeon] could not read the room list", e);
        }
        return out;
    }

    private static void tick(Minecraft mc) {
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            java.util.Arrays.fill(cells, null);
            java.util.Arrays.fill(logged, 0);
            current = null;
            lastLog = "";
        }
        if (++ticks % 5 != 0) return;
        if (mc.level == null || mc.player == null || !DungeonRun.inDungeon() || DungeonRun.bossEntry > 0) { current = null; return; }
        for (int i = 0; i < cells.length; i++) if (cells[i] == null) identify(mc, i);
        current = locate(mc);
        if (DungeonRun.debug()) {
            String s = String.valueOf(current);
            if (!s.equals(lastLog)) SkyHubClient.LOGGER.info("[dungeon] room {}", s);
            lastLog = s;
        }
    }

    private static Current locate(Minecraft mc) {
        int cx = Math.floorDiv(mc.player.getBlockX() + 201, 32), cz = Math.floorDiv(mc.player.getBlockZ() + 201, 32);
        if (cx < 0 || cz < 0 || cx >= GRID || cz >= GRID) return null;
        int here = cz * GRID + cx;
        Info info = cells[here];
        if (info == null) return null;
        RoomShape.Placement p;
        if (info.shape().equals("1x1")) {
            p = info.name().equals("Fairy") ? RoomShape.at(RoomShape.Turn.SOUTH, cx, cz) : findCorner(mc, cx, cz, roof[here]);
        } else {
            List<int[]> all = new ArrayList<>();
            for (int i = 0; i < cells.length; i++) if (cells[i] == info) all.add(new int[]{i % GRID, i / GRID});
            p = RoomShape.place(info.shape(), all); // null until every cell of the room has loaded
        }
        return p == null ? null : new Current(info.name(), p);
    }

    /** One cell rooms have blue terracotta in their own corner of the roof. Null if that corner hasn't loaded yet. */
    private static RoomShape.Placement findCorner(Minecraft mc, int cx, int cz, int y) {
        for (RoomShape.Turn t : RoomShape.Turn.values()) {
            RoomShape.Placement p = RoomShape.at(t, cx, cz);
            Block b = mc.level.getBlockState(new BlockPos(p.cornerX(), y, p.cornerZ())).getBlock();
            if (BuiltInRegistries.BLOCK.getKey(b).getPath().equals("blue_terracotta")) return p;
        }
        return null;
    }

    private static void identify(Minecraft mc, int cell) {
        int x = RoomShape.center(cell % GRID), z = RoomShape.center(cell / GRID);
        LevelChunk chunk = mc.level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return;

        // The text must be built exactly like this: rooms.json holds hashes of it.
        StringBuilder column = new StringBuilder(1024);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean inRoom = false;
        int top = 0, bedrock = 0;
        for (int y = 140; y >= 12; y--) {
            BlockState state = chunk.getBlockState(pos.set(x, y, z));
            Block block = state.getBlock();
            if (!inRoom) {
                if (state.isAir() || block == Blocks.GOLD_BLOCK) { column.append('0'); continue; }
                inRoom = true;
                top = y;
            }
            if (state.isAir() && bedrock >= 2 && y < 69) { column.append("0".repeat(y - 11)); break; }
            if (block == Blocks.BEDROCK) bedrock++;
            else {
                bedrock = 0;
                if (block == Blocks.OAK_PLANKS || block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST) continue;
            }
            column.append(block);
        }
        int core = column.toString().hashCode();
        cells[cell] = byCore.get(core);
        roof[cell] = top;
        if (cells[cell] == null && core != EMPTY && core != logged[cell] && DungeonRun.debug()) {
            logged[cell] = core;
            SkyHubClient.LOGGER.info("[dungeon] unknown room at cell {},{}: {}", cell % GRID, cell / GRID, core);
        }
    }
}
