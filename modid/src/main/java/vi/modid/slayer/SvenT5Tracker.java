package vi.modid.slayer;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.Chat;
import vi.modid.client.SkyHubClient;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Watches the Packmaster Soul fight once per tick and decides which Alpha Chief to hit.
 * Entity names on Hypixel can change, so everything is matched loosely and the debug
 * toggle logs what is actually around the boss.
 */
public final class SvenT5Tracker {
    public enum Chief {
        WARRIOR("Warrior", 0xFFFF5555), RANGER("Ranger", 0xFF55FF55),
        HOWLING("Howling", 0xFFFFAA00), EXPLOSIVE("Explosive", 0xFFFF55FF);
        public final String label; public final int color;
        Chief(String label, int color) { this.label = label; this.color = color; }
    }

    public enum Phase { NONE, ONE, TWO, THREE }

    /** One tracked Alpha Chief. */
    public static final class Pup {
        final Chief type;
        Entity body;            // the mob itself (null if we only see its nametag)
        Entity tag;
        int tagId = -1, bodyId = -1; // locked entity ids, so another player's chief can't swap in
        final ArrayDeque<Vec3> trail = new ArrayDeque<>(); // last 40 ticks of positions
        int seenTicks, nearTicks, gluedTicks;
        double maxAvgSpeed;     // blocks/second, best 1s average this phase
        double lastSpeed;
        boolean jumped, teleported;
        Pup(Chief type) { this.type = type; }
        public Vec3 pos() { return body != null ? body.position() : tag.position().add(0, -1.5, 0); }
        public AABB box() {
            if (body != null) return body.getBoundingBox();
            Vec3 p = pos();
            return new AABB(p.x - 0.4, p.y, p.z - 0.4, p.x + 0.4, p.y + 0.9, p.z + 0.4);
        }
        public double speed() { return lastSpeed; }
        public Chief type() { return type; }
    }

    private static final Pattern HP = Pattern.compile("([\\d.,]+)\\s*([kKmMbB])?\\s*(?:/[\\d.,]+[kKmMbB]?)?\\s*❤");
    private static final String BOSS_KEY = "packmaster soul";

    private final SvenT5Feature f;
    private final Map<Chief, Pup> pups = new EnumMap<>(Chief.class);
    private final ArrayDeque<Vec3> bossTrail = new ArrayDeque<>();
    private Set<BlockPos> orangeBaseline;

    private Entity bossTag, bossBody;
    private int bossTagId = -1, bossLostTicks; // once we know which boss is ours, only ever follow that one
    private Vec3 bossLastPos;
    private double bossHp = -1, bossMaxHp = -1;
    private Phase phase = Phase.NONE;
    private int ticks, missingTicks;
    private boolean active;
    private boolean hiddenInTwo; // the boss's nametag vanished during phase 2 (it's inside a chief)
    private int shownAgainTicks;

    // results
    private Chief target;          // what to hit right now
    private boolean confirmed;     // phase 2: a strong tell was seen
    private String reason = "";
    private Chief possessed;       // remembered for phase 3 and for learning Warrior speed
    private final List<Double> warriorSamples = new ArrayList<>();

    public SvenT5Tracker(SvenT5Feature f) { this.f = f; }

    // ---- read by render / HUD ----
    public boolean active() { return active; }
    public Phase phase() { return phase; }
    public Chief target() { return target; }
    public boolean confirmed() { return confirmed; }
    public String reason() { return reason; }
    public Chief possessed() { return possessed; }
    public Map<Chief, Pup> pups() { return pups; }
    public Entity bossTag() { return bossTag; }
    public Entity bossBody() { return bossBody; }
    public double bossHpFraction() { return bossMaxHp > 0 && bossHp >= 0 ? bossHp / bossMaxHp : -1; }

    public void onChat(String plain) {
        String low = plain.toLowerCase(Locale.ROOT);
        if (low.contains("slayer quest complete") || low.contains("slayer quest failed")) endFight();
    }

    public void tick(Minecraft mc) {
        if (!f.isEnabled() || mc.player == null || mc.level == null) { if (active) endFight(); return; }
        ticks++;
        Player me = mc.player;
        String myName = me.getName().getString();

        // ---- 1. find nametags near us ----
        List<Entity> named = new ArrayList<>();
        List<Entity> owners = new ArrayList<>();    // "Spawned by: <you>"
        List<Entity> anyOwners = new ArrayList<>(); // "Spawned by: <anyone>"
        Entity foundBoss = null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == me || e.distanceToSqr(me) > 48 * 48) continue;
            String n = name(e);
            if (n == null) continue;
            String low = n.toLowerCase(Locale.ROOT);
            if (low.contains("spawned by")) {
                anyOwners.add(e);
                if (low.contains(myName.toLowerCase(Locale.ROOT))) owners.add(e);
            }
            else if (low.contains(BOSS_KEY)) named.add(0, e);
            else if (chiefOf(low) != null) named.add(e);
        }
        double bestD = Double.MAX_VALUE;
        for (Entity e : named) {
            if (!name(e).toLowerCase(Locale.ROOT).contains(BOSS_KEY)) continue;
            if (bossTagId != -1) { // already locked on
                if (e.getId() == bossTagId) { foundBoss = e; break; }
                continue;
            }
            // "Only My Boss": needs your "Spawned by: <you>" line right by it; others' bosses are skipped
            if (f.onlyMine.get() && !isMine(e, owners, anyOwners, me)) continue;
            double d = bossLastPos != null ? e.position().distanceToSqr(bossLastPos) : e.distanceToSqr(me);
            if (bossLastPos != null && d > 20 * 20) continue; // mid-fight re-lock: must be where ours was
            if (d < bestD) { bestD = d; foundBoss = e; }
        }
        // Hypixel sometimes replaces the boss's nametag (e.g. after a possession): let go and re-lock nearby
        if (foundBoss == null && bossTagId != -1 && pups.isEmpty() && ++bossLostTicks > 20) bossTagId = -1;
        if (foundBoss != null) bossLostTicks = 0;

        if (foundBoss == null && pups.isEmpty() && !active) return;
        if (foundBoss != null) {
            if (!active) startFight();
            if (bossTagId == -1) {
                bossTagId = foundBoss.getId();
                if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] locked onto boss '{}' (id {})", name(foundBoss), bossTagId);
            }
            missingTicks = 0;
            bossTag = foundBoss;
            bossBody = bodyFor(mc, foundBoss);
            double hp = parseHp(name(foundBoss));
            if (hp > 0) { bossHp = hp; bossMaxHp = Math.max(bossMaxHp, hp); }
        } else if (active && pups.isEmpty() && ++missingTicks > 20 * 30) { endFight(); return; }

        if (bossTag != null && !bossTag.isRemoved()) {
            Vec3 bp = bossBody != null ? bossBody.position() : bossTag.position();
            bossLastPos = bp;
            push(bossTrail, bp, 10);
        }

        // ---- 2. update chiefs ----
        if (!active || bossLastPos == null) { pups.clear(); return; } // never track chiefs without our own boss
        Map<Chief, Entity> chosen = new EnumMap<>(Chief.class);
        Map<Chief, Double> chosenD = new EnumMap<>(Chief.class);
        for (Entity tag : named) {
            String low = name(tag).toLowerCase(Locale.ROOT);
            if (low.contains(BOSS_KEY)) continue;
            Chief c = chiefOf(low);
            if (c == null) continue;
            Pup locked = pups.get(c);
            if (locked != null && locked.tagId == tag.getId()) { chosen.put(c, tag); chosenD.put(c, -1.0); continue; }
            if (chosenD.getOrDefault(c, 0.0) < 0) continue; // our locked one is already here
            // a new chief must spawn close to OUR boss; pick the closest one of each type
            double d = tag.position().distanceToSqr(bossLastPos);
            if (d > 15 * 15) continue;
            if (d < chosenD.getOrDefault(c, Double.MAX_VALUE)) { chosen.put(c, tag); chosenD.put(c, d); }
        }
        for (var en : chosen.entrySet()) {
            Chief c = en.getKey(); Entity tag = en.getValue();
            Pup p = pups.get(c);
            if (p == null || p.tagId != tag.getId()) {
                p = new Pup(c);
                p.tagId = tag.getId();
                pups.put(c, p);
                if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] locked {} chief (id {})", c, tag.getId());
            }
            p.tag = tag;
            Entity body = p.body != null && p.bodyId != -1 && !p.body.isRemoved() && stillUnder(p.body, tag)
                    ? p.body : bodyFor(mc, tag);
            int newId = body == null ? -1 : body.getId();
            if (newId != p.bodyId) { p.trail.clear(); p.seenTicks = 0; p.bodyId = newId; } // a new body is not a teleport
            p.body = body;
            updatePup(p, me);
        }
        pups.keySet().removeIf(c -> !chosen.containsKey(c));

        // ---- 3. phase ----
        // Follow the boss: while its nametag is gone and chiefs are up, it's inside one of them (phase 2).
        // Once it shows up again after that (the leap out), it's phase 3 for the rest of the fight.
        Phase old = phase;
        double frac = bossHpFraction();
        boolean bossShown = foundBoss != null;
        shownAgainTicks = bossShown ? shownAgainTicks + 1 : 0;
        if (phase == Phase.THREE) {
            // stays 3
        } else if (!bossShown && !pups.isEmpty()) {
            phase = Phase.TWO;
            hiddenInTwo = true;
        } else if (bossShown && (frac >= 0 && frac <= 1.0 / 3 || hiddenInTwo && shownAgainTicks > 5)) {
            phase = Phase.THREE;
        } else if (bossShown && frac >= 0 && frac <= 2.0 / 3 && !pups.isEmpty()) {
            phase = Phase.TWO;
        } else if (bossShown && phase == Phase.NONE) {
            phase = Phase.ONE;
        }
        if (phase != old) onPhaseChange(old, mc);

        // ---- 4. decide ----
        target = null; confirmed = false; reason = "";
        if (phase == Phase.ONE && f.phase1.get()) decidePhase1();
        else if (phase == Phase.TWO && f.phase2.get()) decidePhase2(mc, me);
        else if (phase == Phase.THREE && possessed != null) reason = tip(possessed);

        if (f.debug.get() && ticks % 20 == 0) debugDump(mc);
    }

    // ---------------- per-chief signals ----------------

    private void updatePup(Pup p, Player me) {
        Vec3 now = p.pos();
        p.seenTicks++;
        push(p.trail, now, 40);
        if (p.seenTicks < 6) return; // ignore the spawn-in jitter

        Vec3[] t = p.trail.toArray(new Vec3[0]);
        int n = t.length;
        // teleport: big horizontal jump over the last 4 ticks (positions are smoothed over ~3 ticks)
        if (n >= 5) {
            Vec3 a = t[n - 5], b = t[n - 1];
            double d = Math.hypot(b.x - a.x, b.z - a.z);
            if (d > f.teleportDist.get() && !p.teleported) {
                p.teleported = true;
                if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] {} moved {} blocks in 4 ticks", p.type, String.format(Locale.ROOT, "%.1f", d));
            }
        }
        // jump: rose more than X within the last 10 ticks
        if (n >= 10) {
            double minY = Double.MAX_VALUE;
            for (int i = n - 10; i < n; i++) minY = Math.min(minY, t[i].y);
            if (now.y - minY > f.jumpHeight.get() && !p.jumped) {
                p.jumped = true;
                if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] {} rose {} blocks", p.type, String.format(Locale.ROOT, "%.1f", now.y - minY));
            }
        }
        // speed: blocks per second over the last 20 ticks
        if (n >= 21) {
            Vec3 a = t[n - 21];
            p.lastSpeed = Math.hypot(now.x - a.x, now.z - a.z);
            p.maxAvgSpeed = Math.max(p.maxAvgSpeed, p.lastSpeed);
        }
        // glued: stays within 3 blocks of you
        double dist = now.distanceTo(me.position());
        p.gluedTicks = dist < 3.0 ? p.gluedTicks + 1 : 0;
        p.nearTicks = dist < 6.0 ? p.nearTicks + 1 : p.nearTicks;
    }

    // ---------------- decisions ----------------

    /** Phase 1: the chief the boss is floating towards. */
    private void decidePhase1() {
        if (bossTrail.size() < 6 || pups.isEmpty()) return;
        Vec3[] t = bossTrail.toArray(new Vec3[0]);
        Vec3 from = t[0], to = t[t.length - 1];
        double vx = to.x - from.x, vz = to.z - from.z;
        double len = Math.hypot(vx, vz);
        if (len < 0.25) { reason = "Sven isn't moving yet"; return; }
        double best = 0.6;
        for (Pup p : pups.values()) {
            Vec3 pp = p.pos();
            double dx = pp.x - to.x, dz = pp.z - to.z, dl = Math.hypot(dx, dz);
            if (dl < 0.01) { best = 2; target = p.type; continue; }
            double cos = (vx * dx + vz * dz) / (len * dl);
            if (cos > best) { best = cos; target = p.type; }
        }
        if (target != null) { confirmed = true; reason = "Sven is floating towards it"; }
    }

    /** Phase 2: the possessed chief. Strong tells confirm; otherwise a best guess. */
    private void decidePhase2(Minecraft mc, Player me) {
        Chief hit = null; String why = null;
        Pup ranger = pups.get(Chief.RANGER), explosive = pups.get(Chief.EXPLOSIVE),
            warrior = pups.get(Chief.WARRIOR), howling = pups.get(Chief.HOWLING);

        if (explosive != null && explosive.teleported) { hit = Chief.EXPLOSIVE; why = "Explosive teleported"; }
        else if (ranger != null && ranger.jumped) { hit = Chief.RANGER; why = "Ranger jumped"; }
        else if (howling != null && orangeBlocksAppeared(mc, me)) { hit = Chief.HOWLING; why = "orange blocks appeared"; }
        else if (warrior != null && f.warriorNormal.get() > 0
                && warrior.lastSpeed > f.warriorNormal.get() * f.warriorFactor.get()) {
            hit = Chief.WARRIOR; why = String.format(Locale.ROOT, "Warrior is fast (%.1f b/s)", warrior.lastSpeed);
        } else if (howling != null && howling.gluedTicks > f.gluedTime.get() * 20) {
            hit = Chief.HOWLING; why = "Howling is glued to you";
        }

        if (hit != null) {
            boolean isNew = possessed != hit || !confirmed;
            possessed = hit; target = hit; confirmed = true; reason = why;
            if (isNew && !announced) announce(mc, hit, why);
            return;
        }
        if (possessed != null && announced) { target = possessed; confirmed = true; reason = lastWhy; return; }

        // no strong tell yet: eliminate
        if (!f.showLikely.get()) { reason = "Watching for tells..."; return; }
        boolean rangerClear = ranger == null || ranger.nearTicks > 20;   // you went near it and it didn't jump
        boolean warriorClear = warrior == null || (f.warriorNormal.get() > 0 && warrior.seenTicks > 60);
        if (rangerClear && warriorClear && howling != null) {
            target = Chief.HOWLING;
            reason = "Likely Howling (Ranger didn't jump" + (warrior != null ? ", Warrior normal speed" : "") + ")";
        } else if (ranger != null && !rangerClear) {
            reason = "Walk up to Ranger (south) - if it jumps away, it's possessed";
        } else {
            reason = "Watching Warrior speed / Explosive teleports...";
        }
    }

    private boolean announced;
    private String lastWhy = "";

    private void announce(Minecraft mc, Chief c, String why) {
        announced = true; lastWhy = why;
        if (!f.alert.get()) return;
        Chat.say("§aSven possessed §l" + c.label + "§r§a (" + why + ")");
        try { mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1f, 1.5f); } catch (RuntimeException ignored) {}
    }

    // ---------------- orange blocks (Howling) ----------------

    private Set<BlockPos> scanOrange(Minecraft mc, Vec3 centre, int r) {
        Set<BlockPos> out = new HashSet<>();
        BlockPos c = BlockPos.containing(centre);
        for (int x = -r; x <= r; x++) for (int y = -3; y <= 3; y++) for (int z = -r; z <= r; z++) {
            BlockPos p = c.offset(x, y, z);
            String id = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock()).getPath();
            if (id.contains("orange")) out.add(p.immutable());
        }
        return out;
    }

    private Set<BlockPos> lastOrange = Set.of();

    private boolean orangeBlocksAppeared(Minecraft mc, Player me) {
        if (ticks % 5 != 0) return !lastOrange.isEmpty();
        Set<BlockPos> now = scanOrange(mc, me.position(), 8);
        if (orangeBaseline == null) { orangeBaseline = now; return false; }
        now.removeAll(orangeBaseline);
        if (!now.isEmpty() && f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] new orange blocks: {}", now.size());
        lastOrange = now;
        return !now.isEmpty();
    }

    // ---------------- lifecycle ----------------

    private void startFight() {
        active = true; phase = Phase.NONE; bossMaxHp = -1; bossHp = -1;
        possessed = null; announced = false; orangeBaseline = null; lastOrange = Set.of();
        hiddenInTwo = false; shownAgainTicks = 0;
        pups.clear(); bossTrail.clear(); bossLastPos = null; bossTagId = -1;
        if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] fight started");
    }

    private void onPhaseChange(Phase old, Minecraft mc) {
        if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] phase {} -> {} (hp {}/{})", old, phase, bossHp, bossMaxHp);
        if (phase == Phase.TWO) {
            possessed = null; announced = false; lastOrange = Set.of();
            orangeBaseline = mc.player != null ? scanOrange(mc, mc.player.position(), 8) : null;
            for (Pup p : pups.values()) { p.jumped = p.teleported = false; p.maxAvgSpeed = 0; p.nearTicks = 0; p.gluedTicks = 0; }
        }
        if (old == Phase.TWO && phase == Phase.THREE) learnWarriorSpeed();
    }

    private void endFight() {
        if (phase == Phase.TWO) learnWarriorSpeed();
        active = false; phase = Phase.NONE; target = null; reason = "";
        bossTag = bossBody = null; pups.clear(); bossTrail.clear(); bossTagId = -1; bossLastPos = null;
    }

    /** If Warrior wasn't the possessed one, its top speed this phase was "normal": remember it. */
    private void learnWarriorSpeed() {
        Pup w = pups.get(Chief.WARRIOR);
        if (possessed == null || possessed == Chief.WARRIOR || w == null || w.maxAvgSpeed <= 0) return;
        warriorSamples.add(w.maxAvgSpeed);
        double sum = 0;
        for (double v : warriorSamples) sum += v;
        double avg = sum / warriorSamples.size();
        double old = f.warriorNormal.get();
        f.warriorNormal.set(old <= 0 ? avg : old * 0.7 + avg * 0.3);
        if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] learned normal Warrior speed {} b/s", f.warriorNormal.get());
    }

    // ---------------- helpers ----------------

    static String tip(Chief c) {
        return switch (c) {
            case HOWLING -> "Howling pattern: Sven drifts down - stay close and keep hitting";
            case RANGER -> "Ranger pattern: Sven jumps back + shoots, mostly stays still";
            case EXPLOSIVE -> "Explosive pattern: Sven teleports behind you - turn around";
            case WARRIOR -> "Warrior pattern: Sven drops to the ground - keep hitting";
        };
    }

    private static Chief chiefOf(String low) {
        boolean pupish = low.contains("chief") || low.contains("pup") || low.contains("alpha") || low.contains("wolf");
        if (!pupish) return null;
        if (low.contains("warrior")) return Chief.WARRIOR;
        if (low.contains("ranger")) return Chief.RANGER;
        if (low.contains("howling")) return Chief.HOWLING;
        if (low.contains("explosive")) return Chief.EXPLOSIVE;
        return null;
    }

    /** The mob a floating nametag belongs to: the tag itself if it's a visible mob, else the nearest mob just below it. */
    private static Entity bodyFor(Minecraft mc, Entity tag) {
        if (tag instanceof LivingEntity le && !le.isInvisible() && !(tag instanceof Player)) return tag;
        Vec3 t = tag.position();
        Entity best = null; double bestD = Double.MAX_VALUE;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == tag || !(e instanceof LivingEntity) || e instanceof Player || e.isInvisible()) continue;
            Vec3 p = e.position();
            double dy = t.y - p.y;
            if (dy < -0.5 || dy > 4.0) continue;
            double dh = Math.hypot(p.x - t.x, p.z - t.z);
            if (dh > 1.5) continue;
            double d = dh + Math.abs(dy) * 0.25;
            if (d < bestD) { bestD = d; best = e; }
        }
        return best;
    }

    /**
     * Yours if your "Spawned by" line is next to it. If there's no "Spawned by" line next to it at all
     * (Hypixel didn't send one, or it's a different kind of entity), it counts as yours when it's close to you;
     * a boss with someone else's name under it is never yours.
     */
    private boolean isMine(Entity boss, List<Entity> owners, List<Entity> anyOwners, Player me) {
        if (near(boss, owners, 5)) return true;
        boolean someoneElses = near(boss, anyOwners, 5);
        boolean mine = !someoneElses && boss.distanceToSqr(me) < 12 * 12;
        if (f.debug.get() && ticks % 40 == 0) {
            SkyHubClient.LOGGER.info("[sven t5] boss '{}' {}: spawned-by lines nearby={}, mine={}, distance to you={}",
                    name(boss), mine ? "accepted" : "skipped", anyOwners.stream()
                            .filter(o -> o.distanceToSqr(boss) < 25).map(SvenT5Tracker::name).toList(),
                    owners.size(), String.format(Locale.ROOT, "%.1f", Math.sqrt(boss.distanceToSqr(me))));
        }
        return mine;
    }

    private static boolean stillUnder(Entity body, Entity tag) {
        if (body == tag) return true;
        Vec3 b = body.position(), t = tag.position();
        double dy = t.y - b.y;
        return dy > -0.5 && dy < 4.0 && Math.hypot(b.x - t.x, b.z - t.z) < 2.0;
    }

    private static boolean near(Entity e, List<Entity> others, double r) {
        for (Entity o : others) if (o.distanceToSqr(e) < r * r) return true;
        return false;
    }

    static String name(Entity e) {
        try {
            if (e.getCustomName() == null) return null;
            return e.getCustomName().getString().replaceAll("§.", "").trim();
        } catch (RuntimeException ex) { return null; }
    }

    static double parseHp(String n) {
        if (n == null) return -1;
        Matcher m = HP.matcher(n);
        if (!m.find()) return -1;
        try {
            double v = Double.parseDouble(m.group(1).replace(",", ""));
            String s = m.group(2);
            if (s != null) v *= switch (s.toLowerCase(Locale.ROOT)) { case "k" -> 1e3; case "m" -> 1e6; case "b" -> 1e9; default -> 1; };
            return v;
        } catch (NumberFormatException ex) { return -1; }
    }

    private static void push(ArrayDeque<Vec3> q, Vec3 v, int max) {
        q.addLast(v);
        while (q.size() > max) q.removeFirst();
    }

    private void debugDump(Minecraft mc) {
        Vec3 c = bossLastPos != null ? bossLastPos : mc.player.position();
        StringBuilder sb = new StringBuilder("[sven t5] phase=" + phase + " hp=" + bossHp + "/" + bossMaxHp);
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.position().distanceToSqr(c) > 20 * 20 || e == mc.player) continue;
            String n = name(e);
            if (n == null && !EntityType.getKey(e.getType()).getPath().contains("wolf")) continue;
            sb.append(String.format(Locale.ROOT, "%n  %s '%s' inv=%s at %.1f %.1f %.1f",
                    EntityType.getKey(e.getType()), n, e.isInvisible(), e.getX(), e.getY(), e.getZ()));
        }
        for (Pup p : pups.values()) {
            sb.append(String.format(Locale.ROOT, "%n  %s speed=%.2f max=%.2f jumped=%s tp=%s glued=%d near=%d body=%s",
                    p.type, p.lastSpeed, p.maxAvgSpeed, p.jumped, p.teleported, p.gluedTicks, p.nearTicks,
                    p.body == null ? "none" : EntityType.getKey(p.body.getType())));
        }
        SkyHubClient.LOGGER.info(sb.toString());
    }
}
