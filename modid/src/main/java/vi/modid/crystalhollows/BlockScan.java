package vi.modid.crystalhollows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One saved block scan: the blocks in a box, as offsets from the block the player stood on. No game classes, so the
 * matching can be checked on its own. The box is stored as runs of (length, palette index) with y outermost, then z,
 * then x. Palette index 0 is always air.
 */
final class BlockScan {
    static final String AIR = "minecraft:air";
    /** Codes a {@link World} may return besides palette indices. */
    static final int OTHER = -1, UNLOADED = -2;
    private static final double SHARE = 0.85, DISTINCT_SHARE = 0.7;
    private static final int ANCHOR_TYPES = 3, ANCHORS_PER_TYPE = 4;
    /** Blocks that are everywhere underground, so they say little about where you are. */
    private static final Set<String> COMMON = Set.of("minecraft:stone", "minecraft:cobblestone", "minecraft:dirt",
            "minecraft:andesite", "minecraft:diorite", "minecraft:granite", "minecraft:gravel", "minecraft:sand",
            "minecraft:clay", "minecraft:water", "minecraft:lava", "minecraft:bedrock", "minecraft:deepslate",
            "minecraft:tuff", "minecraft:netherrack", "minecraft:grass_block", "minecraft:mossy_cobblestone",
            "minecraft:torch", "minecraft:wall_torch", "minecraft:fire");

    /** The blocks of the place being searched, as palette indices of this scan. */
    interface World {
        int at(int x, int y, int z);
    }

    /** A scanned block: offset from the standing block and what was there. */
    record Cell(int x, int y, int z, int block) {}

    enum Verdict { MATCH, NO, UNLOADED }

    final String name;
    final int[] min, size, runs;
    final List<String> palette;
    private final List<Cell> cells; // every position, the telling ones first so a wrong place fails fast
    private final int solid, distinct;

    BlockScan(String name, int[] min, int[] size, List<String> palette, int[] runs) {
        if (name == null || name.isBlank() || min == null || min.length != 3 || size == null || size.length != 3
                || palette == null || palette.isEmpty() || !AIR.equals(palette.get(0)) || runs == null || runs.length % 2 != 0) {
            throw new IllegalArgumentException("not a scan");
        }
        long volume = 1;
        for (int s : size) {
            if (s < 1 || s > 64) throw new IllegalArgumentException("bad scan size");
            volume *= s;
        }
        this.name = name;
        this.min = min;
        this.size = size;
        this.palette = palette;
        this.runs = runs;
        List<Cell> all = new ArrayList<>((int) volume);
        int i = 0, nonAir = 0, telling = 0;
        for (int r = 0; r < runs.length; r += 2) {
            int length = runs[r], block = runs[r + 1];
            if (length < 1 || i + length > volume || block < 0 || block >= palette.size()) {
                throw new IllegalArgumentException("bad scan runs");
            }
            for (int k = 0; k < length; k++, i++) {
                // invisible barriers are not part of how a place looks
                if ("minecraft:barrier".equals(palette.get(block))) continue;
                all.add(new Cell(min[0] + i % size[0], min[1] + i / (size[0] * size[2]),
                        min[2] + i / size[0] % size[2], block));
                if (block != 0) {
                    nonAir++;
                    if (!COMMON.contains(palette.get(block))) telling++;
                }
            }
        }
        if (i != volume || nonAir == 0) throw new IllegalArgumentException("incomplete scan");
        all.sort(Comparator.comparingInt(c -> c.block() == 0 ? 2 : COMMON.contains(palette.get(c.block())) ? 1 : 0));
        this.cells = all;
        this.solid = nonAir;
        this.distinct = telling;
    }

    /** Turns a full box (same order as the runs) into runs. */
    static int[] encode(int[] box) {
        int[] out = new int[box.length * 2];
        int n = 0;
        for (int i = 0; i < box.length; i++) {
            if (n > 0 && out[n - 1] == box[i]) out[n - 2]++;
            else {
                out[n++] = 1;
                out[n++] = box[i];
            }
        }
        return Arrays.copyOf(out, n);
    }

    int solidBlocks() { return solid; }

    /** Blocks that are not everywhere. Too few and the scan would match any patch of rock. */
    int tellingBlocks() { return distinct; }

    /** Offset (x, z) turned by this many quarter turns around the standing block. */
    static int turnX(int x, int z, int turns) {
        return switch (turns) { case 1 -> -z; case 2 -> -x; case 3 -> z; default -> x; };
    }

    static int turnZ(int x, int z, int turns) {
        return switch (turns) { case 1 -> x; case 2 -> -z; case 3 -> -x; default -> z; };
    }

    /**
     * The blocks worth searching for: a few of each of the rarest distinctive types. More than one type, so that one
     * mined or placed block does not hide the whole place.
     */
    List<Cell> anchors() {
        int[] count = new int[palette.size()];
        for (Cell c : cells) count[c.block()]++;
        List<Integer> types = new ArrayList<>();
        // never anchor on everyday rock: checking every such block would stall the game
        for (int b = 1; b < palette.size(); b++) if (count[b] > 0 && !COMMON.contains(palette.get(b))) types.add(b);
        types.sort(Comparator.<Integer>comparingInt(b -> COMMON.contains(palette.get(b)) ? 1 : 0)
                .thenComparingInt(b -> count[b] < 3 ? 1 : 0) // a lone block may well be something a player placed
                .thenComparingInt(b -> count[b]));
        List<Cell> out = new ArrayList<>();
        for (int b : types.subList(0, Math.min(ANCHOR_TYPES, types.size()))) {
            List<Cell> of = cells.stream().filter(c -> c.block() == b).toList();
            int take = Math.min(ANCHORS_PER_TYPE, of.size());
            for (int i = 0; i < take; i++) out.add(of.get(i * of.size() / take)); // spread over the box
        }
        return out;
    }

    /** Is the standing block at (x, y, z), with the box turned this far, the place that was scanned? */
    Verdict verify(World world, int x, int y, int z, int turns) {
        int solidAllowed = (int) (solid * (1 - SHARE)), distinctAllowed = (int) (distinct * (1 - DISTINCT_SHARE));
        int allAllowed = (int) (cells.size() * (1 - SHARE));
        int solidWrong = 0, distinctWrong = 0, allWrong = 0, solidRight = 0, allRight = 0;
        boolean unloaded = false;
        for (Cell c : cells) {
            int there = world.at(x + turnX(c.x(), c.z(), turns), y + c.y(), z + turnZ(c.x(), c.z(), turns));
            if (there == UNLOADED) {
                unloaded = true;
                continue;
            }
            if (c.block() == 0 && there == palette.indexOf("minecraft:barrier") && there > 0) {
                allRight++; // a barrier where there was nothing does not change how the place looks
                continue;
            }
            if (there == c.block()) {
                allRight++;
                if (c.block() != 0) solidRight++;
                continue;
            }
            if (++allWrong > allAllowed) return Verdict.NO;
            if (c.block() != 0) {
                if (++solidWrong > solidAllowed) return Verdict.NO;
                if (!COMMON.contains(palette.get(c.block())) && ++distinctWrong > distinctAllowed) return Verdict.NO;
            }
        }
        if (!unloaded) return Verdict.MATCH;
        return solidRight >= solid * SHARE && allRight >= cells.size() * SHARE ? Verdict.MATCH : Verdict.UNLOADED;
    }

    /** The route stop a scan name stands for, or null. Loose spellings are fine. */
    static String stopFor(String name) {
        String n = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (n.contains("queen")) return RoutePlanner.QUEEN;
        if (n.contains("yolkar") || n.startsWith("king")) return RoutePlanner.KING;
        if (n.contains("temple") || n.equals("jungle")) return "Jungle Temple";
        if (n.contains("divan")) return "Mines of Divan";
        if (n.contains("precursor") || n.contains("lostcity")) return "Lost Precursor City";
        if (n.contains("khaz") || n.equals("bal")) return "Khazad-dûm";
        return null;
    }
}
