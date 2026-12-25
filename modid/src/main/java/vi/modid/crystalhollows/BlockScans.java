package vi.modid.crystalhollows;

import vi.modid.core.Clipboard;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.Chat;
import vi.modid.client.SkyHubClient;
import vi.modid.render.WorldRender;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Debug feature: /lodestone scan &lt;name&gt; records the blocks around you, and in any Crystal Hollows lobby the mod
 * looks through loaded chunks for the same blocks and marks the spot you stood on. It only reads the world and draws.
 * A match stays hidden (no mark, message or route stop) until you have actually seen some of its blocks: on your
 * screen, with nothing in the way.
 */
public final class BlockScans implements CrystalHollowsState.Listener {
    private static final int[] MIN = {-20, -13, -20}, SIZE = {40, 32, 40}; // feet are one above the standing block
    private static final long BUDGET_NANOS = 6_000_000;
    private static final int COLOR = 0xFF66FF99;
    private static final String BUNDLED = "/assets/modbyvi/scans.json";

    /** A scan with what is needed to look for it. */
    private static final class Target {
        final BlockScan scan;
        double best; // closest match so far in this lobby, for the log
        final Map<Block, Integer> codes = new IdentityHashMap<>();
        final Map<Block, List<BlockScan.Cell>> anchors = new IdentityHashMap<>();
        final Set<Candidate> waiting = new LinkedHashSet<>(); // could not be checked: chunks not loaded

        Target(BlockScan scan) {
            this.scan = scan;
            for (int i = 1; i < scan.palette.size(); i++) {
                Identifier id = Identifier.tryParse(scan.palette.get(i));
                int code = i;
                if (id != null) BuiltInRegistries.BLOCK.getOptional(id).ifPresent(b -> codes.put(b, code));
            }
            for (BlockScan.Cell c : scan.anchors()) {
                codes.forEach((block, code) -> {
                    if (code == c.block()) anchors.computeIfAbsent(block, k -> new ArrayList<>()).add(c);
                });
            }
        }
    }

    private record Candidate(int x, int y, int z, int turns) {}

    /** A match you have not looked at yet: which of its blocks you have seen so far. */
    private static final class Unseen {
        final Target target;
        final Candidate at;
        final List<BlockScan.Cell> cells;
        final Set<BlockPos> seen = new HashSet<>();
        int next;

        Unseen(Target target, Candidate at) {
            this.target = target;
            this.at = at;
            this.cells = target.scan.tellingCells();
        }
    }

    private static final int BLOCKS_TO_SEE = 8, RAYS_PER_CHECK = 60;
    private static final double SEE_RANGE = 64, VIEW_CONE = 0.64; // about 50 degrees either side of the crosshair
    private final List<Unseen> unseen = new ArrayList<>();

    private final CrystalHollowsState state;
    private final BooleanSupplier searchOn;
    private boolean searching;
    private final Path file;
    private final Map<String, BlockScan> saved = new LinkedHashMap<>(), bundled = new LinkedHashMap<>();
    private final Map<String, Target> targets = new LinkedHashMap<>(); // not found yet in this lobby
    private final Map<String, BlockPos> found = new LinkedHashMap<>();
    private final Set<Long> searched = new HashSet<>();
    private final ArrayDeque<Long> queue = new ArrayDeque<>();
    private Long current; // the chunk being searched
    private int section, index, ticks;

    BlockScans(CrystalHollowsState state, BooleanSupplier searchOn) {
        this.state = state;
        this.searchOn = searchOn;
        this.file = FabricLoader.getInstance().getConfigDir().resolve("skyhub_scans.json");
        state.addListener(this);
        load();
        restart();
        WorldRender.register(this::render);
    }

    /** Stop name to where the matching scan was taken (feet height), for the route. */
    Map<String, Vec3> stopPositions() {
        Map<String, Vec3> out = new LinkedHashMap<>();
        found.forEach((name, pos) -> {
            String stop = BlockScan.stopFor(name);
            if (stop != null && state.lobbyReady()) out.putIfAbsent(stop, new Vec3(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5));
        });
        return out;
    }

    // ---- commands ----

    void record(String rawName) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        String name = rawName.trim();
        if (name.isEmpty()) return;
        BlockPos stand = mc.player.getOnPos();
        if (!mc.player.onGround() || mc.level.getBlockState(stand).isAir()) {
            Chat.say("Stand still on a block first, then scan.");
            return;
        }
        List<String> palette = new ArrayList<>(List.of(BlockScan.AIR));
        Map<Block, Integer> codes = new IdentityHashMap<>();
        int[] box = new int[SIZE[0] * SIZE[1] * SIZE[2]];
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int i = 0;
        for (int y = 0; y < SIZE[1]; y++) {
            for (int z = 0; z < SIZE[2]; z++) {
                for (int x = 0; x < SIZE[0]; x++) {
                    BlockState s = mc.level.getBlockState(p.set(stand.getX() + MIN[0] + x, stand.getY() + MIN[1] + y,
                            stand.getZ() + MIN[2] + z));
                    box[i++] = s.isAir() ? 0 : codes.computeIfAbsent(s.getBlock(), b -> {
                        palette.add(BuiltInRegistries.BLOCK.getKey(b).toString());
                        return palette.size() - 1;
                    });
                }
            }
        }
        BlockScan scan;
        try {
            scan = new BlockScan(name, MIN.clone(), SIZE.clone(), palette, BlockScan.encode(box));
        } catch (IllegalArgumentException ex) {
            Chat.say("Nothing to scan here.");
            return;
        }
        if (scan.tellingBlocks() < 30) {
            Chat.say("§cThat spot is too plain to find again. Stand next to something built, like the structure itself.");
            return;
        }
        saved.put(key(name), scan);
        boolean written = save();
        Clipboard.copy(json(List.of(scan))); // says so itself if it had to use a file
        restart();
        // You are standing on it, so there is no need to search this lobby for it.
        if (state.inCrystalHollows() && state.lobbyReady()) {
            targets.remove(key(name));
            found.put(scan.name, stand.immutable());
        }
        String stop = BlockScan.stopFor(name);
        Chat.say("Scanned " + name + " (" + scan.solidBlocks() + " blocks). Copied, paste it to us."
                + (stop != null ? " Used as the spot for " + stop + "." : "")
                + (written ? "" : " Saving the file failed, see the log."));
        SkyHubClient.LOGGER.info("[block scan] recorded {} at {}", name, stand.toShortString());
    }

    void list() {
        Set<String> keys = new LinkedHashSet<>(bundled.keySet());
        keys.addAll(saved.keySet());
        if (keys.isEmpty()) {
            Chat.say("No scans yet. Type /lodestone scan <name>.");
            return;
        }
        for (String k : keys) {
            BlockScan scan = saved.getOrDefault(k, bundled.get(k));
            BlockPos at = found.get(scan.name);
            Chat.say(scan.name + (saved.containsKey(k) ? "" : " (comes with the mod)") + ", " + scan.solidBlocks() + " blocks"
                    + (at == null ? "" : ", found at " + at.toShortString()));
        }
    }

    void remove(String name) {
        BlockScan gone = saved.remove(key(name));
        if (gone == null) {
            Chat.say(bundled.containsKey(key(name)) ? "That scan comes with the mod and cannot be removed."
                    : "No scan called " + name.trim() + ".");
            return;
        }
        boolean written = save();
        restart();
        Chat.say("Removed the scan " + gone.name + "." + (written ? "" : " Saving the file failed, see the log."));
    }

    private static String key(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    // ---- file ----

    private static String json(Iterable<BlockScan> scans) {
        Gson gson = new Gson();
        JsonArray array = new JsonArray();
        for (BlockScan s : scans) {
            JsonObject o = new JsonObject();
            o.addProperty("name", s.name);
            o.add("min", gson.toJsonTree(s.min));
            o.add("size", gson.toJsonTree(s.size));
            o.add("palette", gson.toJsonTree(s.palette));
            o.add("runs", gson.toJsonTree(s.runs));
            array.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("scans", array);
        return gson.toJson(root);
    }

    /** Reads every good scan; a broken entry is skipped. Returns false if anything could not be read. */
    private static boolean read(String text, Map<String, BlockScan> into) {
        Gson gson = new Gson();
        boolean clean = true;
        try {
            for (JsonElement e : JsonParser.parseString(text).getAsJsonObject().getAsJsonArray("scans")) {
                try {
                    JsonObject o = e.getAsJsonObject();
                    BlockScan scan = new BlockScan(o.get("name").getAsString(), gson.fromJson(o.get("min"), int[].class),
                            gson.fromJson(o.get("size"), int[].class),
                            List.of(gson.fromJson(o.get("palette"), String[].class)),
                            gson.fromJson(o.get("runs"), int[].class));
                    into.put(key(scan.name), scan);
                } catch (RuntimeException ex) {
                    SkyHubClient.LOGGER.warn("[block scan] skipping a broken scan", ex);
                    clean = false;
                }
            }
        } catch (RuntimeException ex) {
            SkyHubClient.LOGGER.warn("[block scan] not a scan file", ex);
            return false;
        }
        return clean;
    }

    private void load() {
        try (InputStream in = BlockScans.class.getResourceAsStream(BUNDLED)) {
            if (in != null) read(new String(in.readAllBytes(), StandardCharsets.UTF_8), bundled);
        } catch (IOException ex) {
            SkyHubClient.LOGGER.warn("[block scan] cannot read the scans that come with the mod", ex);
        }
        if (Files.exists(file)) {
            boolean good = false;
            try {
                good = read(Files.readString(file), saved);
            } catch (IOException ex) {
                SkyHubClient.LOGGER.warn("[block scan] cannot read {}", file, ex);
            }
            if (!good) { // keep a copy before the next save writes over it
                try {
                    Files.copy(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ex) {
                    SkyHubClient.LOGGER.warn("[block scan] cannot keep a copy of {}", file, ex);
                }
            }
        }
    }

    private boolean save() {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.writeString(tmp, json(saved.values()));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException ex) {
            SkyHubClient.LOGGER.warn("[block scan] cannot save {}", file, ex);
            return false;
        }
    }

    // ---- searching ----

    /** Looks for everything again: after a lobby change or when the list of scans changes. */
    private void restart() {
        Map<String, BlockScan> all = new LinkedHashMap<>(bundled);
        all.putAll(saved);
        targets.clear();
        all.forEach((k, scan) -> targets.put(k, new Target(scan)));
        found.clear();
        unseen.clear();
        searched.clear();
        queue.clear();
        current = null;
    }

    @Override public void onLobbyChange() { restart(); }
    @Override public void onKeyHandedIn() {}
    @Override public void onCrystalCollected(String crystal, Vec3 pos) {}

    void tick(Minecraft mc) {
        if (!searchOn.getAsBoolean()) {
            if (searching) restart(); // just turned off: also forget what the search had found
            searching = false;
            return;
        }
        searching = true;
        if (mc.player == null || mc.level == null || !state.inCrystalHollows() || !state.lobbyReady()) return;
        ClientLevel level = mc.level;
        if (ticks % 5 == 0) look(mc, level);
        if (targets.isEmpty()) {
            ticks++;
            return;
        }
        long stop = System.nanoTime() + BUDGET_NANOS;
        if (++ticks % 10 == 0) recheck(level, stop);
        if (ticks % 20 == 1) { // start again from where you are now, so what is next to you is looked at first
            queue.clear();
            enqueue(mc, level);
            if (current != null) queue.remove(current);
        }
        while (System.nanoTime() < stop && !targets.isEmpty()) {
            if (current == null) {
                current = queue.poll();
                if (current == null) return;
                section = 0;
                index = 0;
            }
            search(level, stop);
        }
    }

    /** Loaded chunks not looked at yet, nearest first. */
    private void enqueue(Minecraft mc, ClientLevel level) {
        int range = mc.options.getEffectiveRenderDistance();
        int cx = mc.player.blockPosition().getX() >> 4, cz = mc.player.blockPosition().getZ() >> 4;
        for (int r = 0; r <= range; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    long key = ChunkPos.pack(cx + dx, cz + dz);
                    if (!searched.contains(key) && level.getChunkSource().hasChunk(cx + dx, cz + dz)) queue.add(key);
                }
            }
        }
    }

    /** Carries on through the current chunk until it is done or the time is up. */
    private void search(ClientLevel level, long stop) {
        int cx = ChunkPos.getX(current), cz = ChunkPos.getZ(current);
        LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk == null) { // gone again; it is queued again when it comes back
            current = null;
            return;
        }
        LevelChunkSection[] sections = chunk.getSections();
        for (; section < sections.length; section++, index = 0) {
            LevelChunkSection s = sections[section];
            if (index == 0 && (s.hasOnlyAir() || !s.maybeHas(this::isAnchor))) continue;
            int baseY = (level.getMinSectionY() + section) << 4;
            while (index < 4096) {
                int x = index & 15, z = index >> 4 & 15, y = index >> 8;
                index++;
                Block block = s.getBlockState(x, y, z).getBlock();
                for (var it = targets.values().iterator(); it.hasNext(); ) {
                    Target t = it.next();
                    List<BlockScan.Cell> cells = t.anchors.get(block);
                    if (cells != null && tryAt(level, t, cells, (cx << 4) + x, baseY + y, (cz << 4) + z)) it.remove();
                }
                if (System.nanoTime() >= stop && ((index & 255) == 0 || isAnchorBlock(block))) return;
            }
        }
        searched.add(current);
        current = null;
    }

    private boolean isAnchor(BlockState state) {
        return isAnchorBlock(state.getBlock());
    }

    private boolean isAnchorBlock(Block block) {
        for (Target t : targets.values()) if (t.anchors.containsKey(block)) return true;
        return false;
    }

    /** This block might be one of the anchors: check every place and turn that would put it there. */
    private boolean tryAt(ClientLevel level, Target t, List<BlockScan.Cell> cells, int x, int y, int z) {
        BlockScan.World world = world(level, t);
        for (BlockScan.Cell c : cells) {
            for (int turns = 0; turns < 4; turns++) {
                Candidate at = new Candidate(x - BlockScan.turnX(c.x(), c.z(), turns), y - c.y(),
                        z - BlockScan.turnZ(c.x(), c.z(), turns), turns);
                BlockScan.Verdict verdict = t.scan.verify(world, at.x(), at.y(), at.z(), turns);
                if (t.scan.lastShare() > t.best + 0.1) {
                    t.best = t.scan.lastShare();
                    SkyHubClient.LOGGER.info("[block scan] closest {} so far: {}% of its built blocks",
                            t.scan.name, Math.round(t.best * 100));
                }
                switch (verdict) {
                    case MATCH -> { matched(t, at); return true; }
                    case UNLOADED -> { if (t.waiting.size() < 2000) t.waiting.add(at); }
                    case NO -> t.waiting.remove(at);
                }
            }
        }
        return false;
    }

    /** Places that reached into unloaded chunks get another look. */
    private void recheck(ClientLevel level, long stop) {
        for (var it = targets.values().iterator(); it.hasNext(); ) {
            Target t = it.next();
            BlockScan.World world = world(level, t);
            var waiting = new ArrayList<>(t.waiting);
            for (Candidate at : waiting) {
                if (System.nanoTime() >= stop) return;
                t.waiting.remove(at);
                BlockScan.Verdict v = t.scan.verify(world, at.x(), at.y(), at.z(), at.turns());
                if (v == BlockScan.Verdict.MATCH) {
                    matched(t, at);
                    it.remove();
                    break;
                }
                if (v == BlockScan.Verdict.UNLOADED) t.waiting.add(at); // to the back of the line
            }
        }
    }

    private static BlockScan.World world(ClientLevel level, Target t) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        return (x, y, z) -> {
            if (!level.getChunkSource().hasChunk(x >> 4, z >> 4)) return BlockScan.UNLOADED;
            BlockState s = level.getBlockState(p.set(x, y, z));
            return s.isAir() ? 0 : t.codes.getOrDefault(s.getBlock(), BlockScan.OTHER);
        };
    }

    /** The blocks matched. It is only shown once the player has seen it. */
    private void matched(Target t, Candidate at) {
        unseen.add(new Unseen(t, at));
    }

    /** Counts which blocks of each hidden match are in view with nothing in the way, a few rays at a time. */
    private void look(Minecraft mc, ClientLevel level) {
        if (unseen.isEmpty()) return;
        Vec3 eye = mc.player.getEyePosition(), facing = mc.player.getViewVector(1);
        for (var it = unseen.iterator(); it.hasNext(); ) {
            Unseen u = it.next();
            int rays = 0;
            for (int tried = 0; tried < u.cells.size() && rays < RAYS_PER_CHECK; tried++) {
                BlockScan.Cell c = u.cells.get(u.next);
                u.next = (u.next + 1) % u.cells.size();
                BlockPos p = new BlockPos(u.at.x() + BlockScan.turnX(c.x(), c.z(), u.at.turns()), u.at.y() + c.y(),
                        u.at.z() + BlockScan.turnZ(c.x(), c.z(), u.at.turns()));
                Vec3 to = Vec3.atCenterOf(p), way = to.subtract(eye);
                double away = way.length();
                if (away > SEE_RANGE || away < 0.1 || way.scale(1 / away).dot(facing) < VIEW_CONE || u.seen.contains(p)
                        || level.getBlockState(p).isAir()) continue;
                rays++;
                var hit = level.clip(new ClipContext(eye, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
                if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(p)) u.seen.add(p);
            }
            if (u.seen.size() >= BLOCKS_TO_SEE) {
                it.remove();
                show(u.target, u.at);
            }
        }
    }

    private void show(Target t, Candidate at) {
        BlockPos pos = new BlockPos(at.x(), at.y(), at.z());
        found.put(t.scan.name, pos);
        Chat.say("Found the scan " + t.scan.name + " at " + pos.toShortString() + ".");
        SkyHubClient.LOGGER.info("[block scan] found {} at {} turned {}", t.scan.name, pos.toShortString(), at.turns() * 90);
    }

    private void render(WorldRender.Frame f) {
        if (found.isEmpty() || !state.inCrystalHollows() || !state.lobbyReady()) return;
        Vec3 cam = f.cameraPos();
        found.forEach((name, pos) -> {
            double away = Math.sqrt(pos.distToCenterSqr(cam));
            if (away < 80) f.blockBox(pos.getX(), pos.getY(), pos.getZ(), COLOR, 3);
            Vec3 at = Vec3.atCenterOf(pos).add(0, 3, 0);
            double d = cam.distanceTo(at);
            if (d > 32) at = cam.lerp(at, 32 / d); // far labels are pulled in and scaled up so they stay readable
            f.label(name + " " + Math.round(away) + "m", at, (float) Math.max(1, cam.distanceTo(at) / 12), COLOR);
        });
    }
}
