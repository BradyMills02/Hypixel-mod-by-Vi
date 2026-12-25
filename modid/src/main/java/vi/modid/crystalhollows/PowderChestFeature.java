package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Treasure chests you uncover while mining: a box around them, how long until they vanish, and where the lock is.
 * Only chests that appear right after your own "You uncovered a treasure chest!" are marked, and blocks hide the boxes,
 * so it never shows a chest you could not see anyway.
 */
public class PowderChestFeature extends Feature implements CrystalHollowsState.Listener {
    private static final int BOX = 0xFF55FF7F, LATE = 0xFFFF5555, LOCK = 0xFFFFFF55;
    private static final long LIFE_MS = 60_000, LATE_MS = 15_000, MATCH_MS = 2_000, SPARK_MS = 250;
    private static final double NEAR = 12, LOCK_NEAR = 0.8;
    private static final int MAX_LOCKS = 5;

    public final Setting.Bool box = add(new Setting.Bool("box", "Box Around Chests", true));
    public final Setting.Bool timer = add(new Setting.Bool("timer", "Time Left On Chests", true));
    public final Setting.Bool lock = add(new Setting.Bool("lock", "Show Where The Lock Is", true));
    public final Setting.Bool line = add(new Setting.Bool("line", "Line To The Nearest Chest", false));
    public final Setting.Slider x = add(new Setting.Slider("x", "Chest Timer X (%)", 50, 0, 100, 1));
    public final Setting.Slider y = add(new Setting.Slider("y", "Chest Timer Y (%)", 70, 0, 100, 1));
    public final Setting.Slider scale = add(new Setting.Slider("scale", "Chest Timer Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Treasure Chests (debug)", false));

    private record Spark(Vec3 pos, long at) {}

    private final CrystalHollowsState state;
    private final Map<BlockPos, Long> chests = new LinkedHashMap<>();  // yours, and when they appeared
    private final Map<BlockPos, Long> appeared = new LinkedHashMap<>(); // any chest that just appeared near you
    private final List<Spark> sparks = new ArrayList<>();
    private long uncoveredAt;
    private int waiting, picked, needed;

    public PowderChestFeature(CrystalHollowsState state) {
        super("powder_chests", "Powder Chest Highlight & Timer",
                "Marks treasure chests you uncover, with the time left and where their lock is.", Category.MINING);
        this.state = state;
        state.addListener(this);
        setEnabled(true);
        WorldRender.register(this::render);
    }

    void onChatLine(String text) {
        if (!isEnabled() || !text.startsWith("You uncovered a treasure chest")) return;
        long now = System.currentTimeMillis();
        uncoveredAt = now;
        // the chest can arrive just before the message or just after it
        BlockPos nearest = null;
        appeared.values().removeIf(at -> now - at > MATCH_MS);
        for (BlockPos p : appeared.keySet()) if (nearest == null || away(p) < away(nearest)) nearest = p;
        if (nearest == null) waiting++;
        else mine(nearest);
        if (debug.get()) SkyHubClient.LOGGER.info("[treasure chest] uncovered, chest {}", nearest == null ? "not seen yet" : nearest.toShortString());
    }

    private void mine(BlockPos pos) {
        appeared.remove(pos);
        chests.put(pos, System.currentTimeMillis());
        picked = 0;
    }

    void onBlock(BlockPos pos, BlockState now) {
        if (!isEnabled()) return;
        if (!now.is(Blocks.CHEST)) {
            appeared.remove(pos);
            if (chests.remove(pos) != null) picked = 0;
            return;
        }
        if (chests.containsKey(pos) || away(pos) > NEAR) return;
        appeared.put(pos, System.currentTimeMillis());
        if (waiting > 0 && System.currentTimeMillis() - uncoveredAt < MATCH_MS) {
            waiting--;
            mine(pos);
        }
    }

    void onParticle(ParticleType<?> type, double px, double py, double pz) {
        if (!isEnabled() || !lock.get() || chests.isEmpty() || type != ParticleTypes.CRIT) return;
        if (sparks.size() < 200) sparks.add(new Spark(new Vec3(px, py, pz), System.currentTimeMillis()));
    }

    /** The sounds of picking: a ding for each part that worked, a grunt for a miss, and the lid. */
    void onSound(SoundEvent sound, float pitch) {
        if (!isEnabled() || chests.isEmpty()) return;
        if (same(sound, SoundEvents.EXPERIENCE_ORB_PICKUP) && pitch == 1.0f) {
            if (lookingAt() != null) { picked++; sparks.clear(); }
        } else if (same(sound, SoundEvents.VILLAGER_NO)) {
            picked = 0;
            sparks.clear();
        } else if (same(sound, SoundEvents.CHEST_OPEN)) {
            if (picked > 0) needed = Math.min(picked, MAX_LOCKS); // the next chest usually takes as many
            picked = 0;
            sparks.clear();
        }
    }

    private static boolean same(SoundEvent a, SoundEvent b) { return a.location().equals(b.location()); }

    private static double away(BlockPos p) {
        var player = Minecraft.getInstance().player;
        return player == null ? Double.MAX_VALUE : Math.sqrt(p.distToCenterSqr(player.position()));
    }

    /** Your chest under the crosshair, or null. */
    private BlockPos lookingAt() {
        return Minecraft.getInstance().hitResult instanceof BlockHitResult hit && chests.containsKey(hit.getBlockPos())
                ? hit.getBlockPos() : null;
    }

    void tick(Minecraft mc) {
        if (!state.inCrystalHollows() || !isEnabled()) { clear(); return; }
        long now = System.currentTimeMillis();
        sparks.removeIf(s -> now - s.at() > SPARK_MS);
        appeared.values().removeIf(at -> now - at > MATCH_MS);
        if (now - uncoveredAt > MATCH_MS) waiting = 0;
        chests.entrySet().removeIf(e -> now - e.getValue() > LIFE_MS
                || mc.level != null && mc.level.isLoaded(e.getKey()) && !mc.level.getBlockState(e.getKey()).is(Blocks.CHEST)
                && now - e.getValue() > MATCH_MS); // a fresh one may not be in the world yet
    }

    private void clear() {
        chests.clear();
        appeared.clear();
        sparks.clear();
        waiting = picked = 0;
    }

    private static long left(long since) { return Math.max(0, LIFE_MS - (System.currentTimeMillis() - since)); }

    private static String seconds(long ms) { return (ms + 999) / 1000 + "s"; }

    /** "2 chests, 41s left", for the first one to go, or null. */
    String hint() {
        if (!isEnabled() || !timer.get() || chests.isEmpty()) return null;
        long first = Long.MAX_VALUE;
        for (long at : chests.values()) first = Math.min(first, left(at));
        return (chests.size() == 1 ? "Chest: " : chests.size() + " chests, first ") + seconds(first) + " left";
    }

    private void render(WorldRender.Frame frame) {
        if (!isEnabled() || chests.isEmpty() || !state.inCrystalHollows()) return;
        WorldRender.Frame f = frame.occluded();
        BlockPos nearest = null, looking = lookingAt();
        for (var e : chests.entrySet()) {
            BlockPos p = e.getKey();
            long left = left(e.getValue());
            int color = left < LATE_MS ? LATE : BOX;
            Vec3 c = Vec3.atCenterOf(p);
            if (box.get()) f.box(AABB.ofSize(c.add(0, -0.06, 0), 0.92, 0.92, 0.92), color, 3);
            if (timer.get()) f.label(seconds(left), c.add(0, 1, 0), 1, color);
            if (nearest == null || away(p) < away(nearest)) nearest = p;
        }
        if (line.get() && nearest != null) f.line(HollowsClient.lineStart(frame), Vec3.atCenterOf(nearest), BOX, 2);
        if (!lock.get() || looking == null) return;
        Vec3 chest = Vec3.atCenterOf(looking), sum = Vec3.ZERO;
        int n = 0;
        for (Spark s : sparks) {
            if (s.pos().distanceTo(chest) > LOCK_NEAR) continue;
            sum = sum.add(s.pos());
            n++;
        }
        if (n > 0) f.box(AABB.ofSize(sum.scale(1.0 / n), 0.12, 0.12, 0.12), LOCK, 4);
        if (picked > 0 || needed > 0) {
            f.label(needed > 0 ? Math.min(picked, needed) + "/" + needed : String.valueOf(picked), chest.add(0, 0.75, 0), 0.8f, LOCK);
        }
    }

    @Override public void onLobbyChange() { clear(); needed = 0; }
}
