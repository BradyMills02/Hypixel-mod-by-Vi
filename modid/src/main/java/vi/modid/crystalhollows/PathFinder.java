package vi.modid.crystalhollows;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;

/**
 * A* over the blocks the client has loaded: walk, step or jump up one block, or drop down. It never mines, so
 * solid rock is a wall. Runs a few thousand nodes per tick on the game thread. When the goal is out of reach
 * (unloaded or walled off) the result is the way to the reachable spot closest to it.
 */
final class PathFinder {
    private static final int MAX_NODES = 60_000, MAX_DROP = 12;

    private record Node(BlockPos pos, Node parent, double cost, double score) {}

    record Result(List<Vec3> points, boolean reachedGoal, int searched) {}

    private final Level level;
    private final BlockPos goal;
    private final PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.score, b.score));
    private final HashMap<BlockPos, Double> best = new HashMap<>();
    private Node closest;
    private double closestDist;
    private int searched;

    PathFinder(Level level, BlockPos from, BlockPos goal) {
        this.level = level;
        this.goal = goal;
        BlockPos start = from;
        for (int i = 0; i < MAX_DROP && !standable(start); i++) start = start.below(); // player may be mid-jump
        if (!standable(start)) start = from;
        closest = new Node(start, null, 0, distance(start));
        closestDist = distance(start);
        open.add(closest);
        best.put(start, 0.0);
    }

    /** Searches up to budget more nodes; returns null while still working. */
    Result step(int budget) {
        for (int n = 0; n < budget; n++) {
            Node node = open.poll();
            if (node == null || searched >= MAX_NODES) return result(closest, false);
            if (node.cost > best.get(node.pos)) continue;
            searched++;
            double d = distance(node.pos);
            if (d < closestDist) { closest = node; closestDist = d; }
            if (d <= 3) return result(node, true);
            expand(node);
        }
        return null;
    }

    private void expand(Node node) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos flat = node.pos.offset(dx, 0, dz);
                if (!level.getChunkSource().hasChunk(flat.getX() >> 4, flat.getZ() >> 4)) continue;
                boolean diagonal = dx != 0 && dz != 0;
                // no cutting corners through walls
                if (diagonal && (!clear(node.pos.offset(dx, 0, 0)) || !clear(node.pos.offset(0, 0, dz)))) continue;
                double step = diagonal ? 1.414 : 1;
                if (standable(flat)) {
                    add(node, flat, step);
                } else if (!diagonal && standable(flat.above()) && passable(node.pos.above(2))) {
                    add(node, flat.above(), step + 0.6); // jump
                } else if (clear(flat)) {
                    BlockPos down = flat;
                    for (int fall = 1; fall <= MAX_DROP; fall++) {
                        down = down.below();
                        if (standable(down)) { add(node, down, step + fall * 0.3); break; }
                        if (!passable(down)) break;
                    }
                }
            }
        }
    }

    private void add(Node from, BlockPos pos, double step) {
        double cost = from.cost + step;
        Double known = best.get(pos);
        if (known != null && known <= cost) return;
        best.put(pos, cost);
        open.add(new Node(pos, from, cost, cost + distance(pos) * 1.2));
    }

    private double distance(BlockPos p) {
        return Math.sqrt(p.distSqr(goal));
    }

    private boolean clear(BlockPos feet) {
        return passable(feet) && passable(feet.above());
    }

    private boolean standable(BlockPos feet) {
        if (!clear(feet)) return false;
        BlockState at = level.getBlockState(feet), below = level.getBlockState(feet.below());
        if (at.getFluidState().is(FluidTags.WATER) || below.getFluidState().is(FluidTags.WATER)) return true;
        if (!at.getCollisionShape(level, feet).isEmpty()) return true; // on a slab or carpet
        return !below.getCollisionShape(level, feet.below()).isEmpty();
    }

    /** Room for the player's body: air, plants, water, or something no taller than a slab. */
    private boolean passable(BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.getFluidState().is(FluidTags.LAVA)) return false;
        VoxelShape shape = s.getCollisionShape(level, p);
        return shape.isEmpty() || shape.bounds().maxY <= 0.5;
    }

    private Result result(Node end, boolean reached) {
        List<Vec3> points = new ArrayList<>();
        for (Node n = end; n != null; n = n.parent) points.add(Vec3.atBottomCenterOf(n.pos).add(0, 0.25, 0));
        Collections.reverse(points);
        return new Result(smooth(points), reached, searched);
    }

    /** Averages out the block-by-block zigzag; corners move by a fraction of a block at most. */
    private static List<Vec3> smooth(List<Vec3> in) {
        if (in.size() < 3) return in;
        List<Vec3> out = new ArrayList<>(in.size());
        out.add(in.get(0));
        for (int i = 1; i + 1 < in.size(); i++) {
            Vec3 a = in.get(i - 1), b = in.get(i), c = in.get(i + 1);
            out.add(new Vec3((a.x + 2 * b.x + c.x) / 4, b.y, (a.z + 2 * b.z + c.z) / 4));
        }
        out.add(in.get(in.size() - 1));
        return out;
    }
}
