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
        // tells: the tick each was last seen (-1 = never). Strong = teleport / jump / orange blocks /
        // Sven went into it; weak = Warrior fast / Howling glued. The most recent strong tell wins.
        int strongTick = -1, weakTick = -1;
        String strongWhy = "", weakWhy = "";
        double jumpBaseY = Double.NaN, jumpApexY; // a jump only counts once it comes back down (not a step up)
        int jumpStartTick;
        double speedEma;        // smoothed blocks/second (~1.5 s), to compare Warrior with Explosive
        final ArrayDeque<Integer> leapTicks = new ArrayDeque<>(); // Warrior: recent leaps at you
        final ArrayDeque<Integer> tpTicks = new ArrayDeque<>();   // Explosive: recent teleports
        Pup(Chief type) { this.type = type; }
        /** True if you can see the chief (or its nametag, when no body is known). */
        public boolean visibleTo(net.minecraft.world.entity.player.Player me) {
            Entity seen = body != null ? body : tag;
            return seen != null && me.hasLineOfSight(seen);
        }
        public Vec3 pos() { return body != null ? body.position() : tag.position().add(0, -1.5, 0); }
        public AABB box() {
            if (body != null) return body.getBoundingBox();
            Vec3 p = pos();
            return new AABB(p.x - 0.4, p.y, p.z - 0.4, p.x + 0.4, p.y + 0.9, p.z + 0.4);
        }
        public double speed() { return lastSpeed; }
        public Chief type() { return type; }
    }

    private static final Pattern HP = Pattern.compile("([\\d.,]+)\\s*([kKmMbB])?\\s*(?:/[\\d.,]+[kKmMbB]?)?\\s*[❤\\uE010]");
    private static final Pattern COLOUR = Pattern.compile("§.");
    private static final String BOSS_KEY = "packmaster soul";

    private final SvenT5Feature f;
    private final Map<Chief, Pup> pups = new EnumMap<>(Chief.class);
    private final ArrayDeque<Vec3> bossTrail = new ArrayDeque<>();

    private Entity bossTag, bossBody;
    private int bossTagId = -1, bossLostTicks; // once we know which boss is ours, only ever follow that one
    private Vec3 bossLastPos;
    private double bossHp = -1, bossMaxHp = -1;
    private Phase phase = Phase.NONE;
    private int ticks, missingTicks;
    private boolean active;
    private int hiddenTicks;       // ticks the boss has been out of sight (nametag gone or body invisible)
    private boolean hidden;        // debounced: Sven is inside a chief
    private boolean everHidden, bodyEverSeen;
    private int roundStart;        // tick the current possession started; tells before it don't count
    private int rounds;

    // results
    private Chief target;          // what to hit right now
    private boolean confirmed;     // phase 2: a strong tell was seen
    private String reason = "";
    private Chief seenInto;        // the chief we saw Sven vanish into this possession (locks the answer)
    private Chief possessed;       // this possession's answer; remembered for phase 3 and for learning Warrior speed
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
    public boolean bossHidden() { return hidden; }
    public double bossHpFraction() { return bossMaxHp > 0 && bossHp >= 0 ? bossHp / bossMaxHp : -1; }

    public void onChat(String plain) {
        String low = plain.toLowerCase(Locale.ROOT);
        if (low.contains("slayer quest complete") || low.contains("slayer quest failed")) endFight();
        // Hypixel's possession messages aren't known yet: log anything that looks related so they can be added
        if (active && f.debug.get() && (low.contains("possess") || low.contains("chief") || low.contains("sven")
                || low.contains("alpha") || low.contains("packmaster")))
            SkyHubClient.LOGGER.info("[sven t5] chat: {}", plain);
    }

    public void tick(Minecraft mc) {
        if (!f.isEnabled() || mc.player == null || mc.level == null) { if (active) endFight(); return; }
        ticks++;
        bodies = null;
        Player me = mc.player;
        String myName = me.getName().getString().toLowerCase(Locale.ROOT);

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
                if (low.contains(myName)) owners.add(e);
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

        // ---- 3. where is Sven? ----
        // Sven possesses a chief, gets forced out (1M damage, ~5 s out), then possesses another one, so the
        // answer has to be re-worked out every time it goes back in. "Hidden" = its nametag is gone, or its
        // body went invisible; debounced so a teleport or a dropped packet doesn't count.
        boolean outOfSight = foundBoss == null || (bodyEverSeen && bossBody == null);
        if (bossBody != null) bodyEverSeen = true;
        hiddenTicks = outOfSight ? hiddenTicks + 1 : 0;
        boolean wasHidden = hidden;
        hidden = !pups.isEmpty() && hiddenTicks > HIDE_DEBOUNCE;
        if (hidden && !wasHidden) onWentIn(mc);
        else if (!hidden && wasHidden) onCameOut();

        // ---- 4. phase (from the boss's health when we can read it) ----
        Phase old = phase;
        double frac = bossHpFraction();
        Phase byHp = frac < 0 ? null : frac <= 1.0 / 3 + 0.01 ? Phase.THREE : frac <= 2.0 / 3 + 0.01 ? Phase.TWO : Phase.ONE;
        if (byHp != null && byHp.ordinal() > phase.ordinal()) phase = byHp;
        else if (byHp == null && phase == Phase.NONE && foundBoss != null) phase = Phase.ONE;
        else if (byHp == null && phase == Phase.ONE && hidden) phase = Phase.TWO; // no HP: first possession
        if (phase != old) onPhaseChange(old, mc);

        // ---- 5. fight-wide tells (Howling's pits) ----
        if (phase != Phase.THREE || frac < 0) detectHowlingPits(mc, me);

        // ---- 6. decide ----
        // The possessed-only behaviours (from the chiefs' own descriptions) are checked all fight, so the
        // possessed pup gets outlined even if we can't see Sven hide or read its HP.
        target = null; confirmed = false; reason = "";
        boolean tellsOnly = !everHidden && f.phase2.get() && freshTell() != null;
        if (phase == Phase.THREE && frac >= 0) { if (possessed != null) reason = tip(possessed); } // after the leap: boss only
        else if (hidden || tellsOnly || phase == Phase.TWO && !everHidden) { if (f.phase2.get()) decidePossessed(mc, me); }
        else if (phase == Phase.ONE && f.phase1.get()) decidePhase1();
        else if (everHidden) reason = "Sven is out - hit it";

        if (f.debug.get() && ticks % 20 == 0) debugDump(mc);
    }

    private static final int HIDE_DEBOUNCE = 10;          // ticks out of sight before it counts as "inside a chief"
    private static final int WEAK_TELL_TICKS = 5 * 20;    // weak tells only count while they're recent
    private static final int STRONG_FRESH_TICKS = 8 * 20; // without a seen possession start, strong tells expire
                                                          // (possessed chiefs repeat them every 2-5 s)

    // ---------------- per-chief signals ----------------

    private void updatePup(Pup p, Player me) {
        Vec3 now = p.pos();
        p.seenTicks++;
        push(p.trail, now, 40);
        if (p.seenTicks < 6) return; // ignore the spawn-in jitter

        Vec3[] t = p.trail.toArray(new Vec3[0]);
        int n = t.length;
        // teleport: big horizontal jump over the last 4 ticks (positions are smoothed over ~3 ticks)
        if (n >= 5 && p.type == Chief.EXPLOSIVE) {
            Vec3 a = t[n - 5], b = t[n - 1];
            double d = Math.hypot(b.x - a.x, b.z - a.z);
            if (d > f.teleportDist.get() && (p.tpTicks.isEmpty() || ticks - p.tpTicks.peekLast() > 10)) {
                p.tpTicks.addLast(ticks);
                if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] {} moved {} blocks in 4 ticks", p.type, String.format(Locale.ROOT, "%.1f", d));
            }
            while (!p.tpTicks.isEmpty() && ticks - p.tpTicks.peekFirst() > 100) p.tpTicks.removeFirst();
            // possessed Explosive "teleports 3 times every 3-5 s": one hop on its own can be normal
            // movement or lag, so it takes two within 5 s to count
            if (p.tpTicks.size() >= 2 && ticks - p.strongTick > 10) strongTell(p, "Explosive teleported");
        }
        // jump: rose more than X within 10 ticks AND came back down near where it started within 1.5 s.
        // Climbing a step or a slope ends higher up, so it doesn't count.
        if (n >= 10 && p.type == Chief.RANGER) {
            if (Double.isNaN(p.jumpBaseY)) {
                double minY = Double.MAX_VALUE;
                for (int i = n - 10; i < n; i++) minY = Math.min(minY, t[i].y);
                if (now.y - minY > f.jumpHeight.get()) { p.jumpBaseY = minY; p.jumpApexY = now.y; p.jumpStartTick = ticks; }
            } else {
                p.jumpApexY = Math.max(p.jumpApexY, now.y);
                if (now.y - p.jumpBaseY < 0.5) { // landed back at its old height: a real jump
                    strongTell(p, "Ranger jumped");
                    if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] RANGER jumped {} blocks and came back down",
                            String.format(Locale.ROOT, "%.1f", p.jumpApexY - p.jumpBaseY));
                    p.jumpBaseY = Double.NaN;
                } else if (ticks - p.jumpStartTick > 30) {
                    if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] RANGER rose {} blocks but stayed up (step/slope, ignored)",
                            String.format(Locale.ROOT, "%.1f", now.y - p.jumpBaseY));
                    p.jumpBaseY = Double.NaN;
                }
            }
        }
        // speed: blocks per second over the last 20 ticks
        if (n >= 21) {
            Vec3 a = t[n - 21];
            p.lastSpeed = Math.hypot(now.x - a.x, now.z - a.z);
            p.maxAvgSpeed = Math.max(p.maxAvgSpeed, p.lastSpeed);
            p.speedEma = p.speedEma * 0.97 + p.lastSpeed * 0.03;
        }
        // Warrior possessed: "every 3-5s, leaps towards you 3 times". A leap = rose over 0.7 blocks within
        // 8 ticks while closing in on you by 2+ blocks. Two leaps within 4 s count (one could be a terrain hop).
        if (p.type == Chief.WARRIOR && n >= 9) {
            Vec3 a = t[n - 9];
            double minY = Double.MAX_VALUE;
            for (int i = n - 9; i < n; i++) minY = Math.min(minY, t[i].y);
            double closed = a.distanceTo(me.position()) - now.distanceTo(me.position());
            boolean leap = now.y - minY > 0.7 && closed > 2.0;
            if (leap && (p.leapTicks.isEmpty() || ticks - p.leapTicks.peekLast() > 10)) {
                p.leapTicks.addLast(ticks);
                if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] WARRIOR leap? rose {} closed {}",
                        String.format(Locale.ROOT, "%.1f", now.y - minY), String.format(Locale.ROOT, "%.1f", closed));
            }
            while (!p.leapTicks.isEmpty() && ticks - p.leapTicks.peekFirst() > 80) p.leapTicks.removeFirst();
            if (p.leapTicks.size() >= 2 && ticks - p.strongTick > 10) strongTell(p, "Warrior leaped at you");
        }
        // glued: stays within 3 blocks of you
        double dist = now.distanceTo(me.position());
        p.gluedTicks = dist < 3.0 ? p.gluedTicks + 1 : 0;
        p.nearTicks = dist < 6.0 ? p.nearTicks + 1 : p.nearTicks;

        if (p.type == Chief.WARRIOR && f.warriorNormal.get() > 0 && p.lastSpeed > f.warriorNormal.get() * f.warriorFactor.get())
            weakTell(p, String.format(Locale.ROOT, "Warrior is fast (%.1f b/s)", p.lastSpeed));
        // Warrior and Explosive both just circle you when normal, so a possessed Warrior (+50% speed)
        // shows up as running clearly faster than Explosive, no learning needed.
        Pup ex = pups.get(Chief.EXPLOSIVE);
        if (p.type == Chief.WARRIOR && ex != null && ex.seenTicks > 40 && p.seenTicks > 40 && ex.speedEma > 1.0
                && p.speedEma > ex.speedEma * f.warriorFactor.get() && ticks - ex.strongTick > STRONG_FRESH_TICKS)
            weakTell(p, String.format(Locale.ROOT, "Warrior faster than Explosive (%.1f vs %.1f b/s)", p.speedEma, ex.speedEma));
        if (p.type == Chief.HOWLING && p.gluedTicks > f.gluedTime.get() * 20) weakTell(p, "Howling is glued to you");
    }

    private void strongTell(Pup p, String why) { p.strongTick = ticks; p.strongWhy = why; }
    private void weakTell(Pup p, String why) { p.weakTick = ticks; p.weakWhy = why; }

    // ---------------- possession rounds ----------------

    /** Sven just disappeared with chiefs up: a new possession. Forget the last one's tells. */
    private void onWentIn(Minecraft mc) {
        if (possessed != null) learnWarriorSpeed();
        everHidden = true; rounds++;
        roundStart = ticks;
        possessed = null; announced = null; lastOrange = Set.of(); prevOrange = null; seenInto = null;
        for (Pup p : pups.values()) { p.maxAvgSpeed = 0; p.nearTicks = 0; p.gluedTicks = 0; p.jumpBaseY = Double.NaN; p.leapTicks.clear(); p.tpTicks.clear(); }
        // If we saw Sven right next to one chief as it vanished, it went into that one.
        if (bossLastPos != null) {
            Pup into = null; double best = 2.5;
            for (Pup p : pups.values()) {
                Vec3 pp = p.pos();
                double d = Math.hypot(pp.x - bossLastPos.x, pp.z - bossLastPos.z);
                if (d < best) { best = d; into = p; }
            }
            if (into != null) { strongTell(into, "Sven went into it"); seenInto = into.type; }
        }
        if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] Sven went in (possession #{}), last seen at {}", rounds, bossLastPos);
    }

    /** Sven is back out (forced out by damage, or the leap). */
    private void onCameOut() {
        seenInto = null;
        if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] Sven came out after possession #{} (answer was {})", rounds, possessed);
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

    /**
     * Sven is inside a chief. The chief with the most recent strong tell this possession wins, so if Sven
     * switches chiefs without us seeing it come out, the new chief's tell still takes over. Weak tells only
     * count when there's no strong one and only while they're fresh.
     */
    private void decidePossessed(Minecraft mc, Player me) {
        Pup howling = pups.get(Chief.HOWLING);
        // We watched Sven go into this one: nothing else can override that until it comes back out.
        Pup best = hidden && seenInto != null ? pups.get(seenInto) : null;
        String why = best != null ? "Sven went into it" : null;
        if (best == null) { best = freshTell(); why = best != null ? best.strongWhy : null; }
        if (best == null) {
            for (Pup p : pups.values())
                if (p.weakTick >= roundStart && p.weakTick >= 0 && ticks - p.weakTick <= WEAK_TELL_TICKS
                        && (best == null || p.weakTick > best.weakTick)) best = p;
            if (best != null) why = best.weakWhy;
        }

        if (best != null) {
            possessed = best.type; target = best.type; confirmed = true; reason = why;
            if (announced != best.type) announce(mc, best.type, why);
            return;
        }

        // no tell yet: eliminate
        if (!f.showLikely.get()) { reason = "Watching for tells..."; return; }
        Pup ranger = pups.get(Chief.RANGER), warrior = pups.get(Chief.WARRIOR);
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

    /** The chief with the most recent strong tell that still counts (whole possession if we saw it start). */
    private Pup freshTell() {
        Pup best = null;
        for (Pup p : pups.values()) {
            if (p.strongTick < 0 || p.strongTick < roundStart) continue;
            if (!hidden && ticks - p.strongTick > STRONG_FRESH_TICKS) continue;
            if (best == null || p.strongTick > best.strongTick) best = p;
        }
        return best;
    }

    /** Howling possessed: pits around it (orange blocks) that turn into Evoker Fangs 2 s later. */
    private void detectHowlingPits(Minecraft mc, Player me) {
        Pup howling = pups.get(Chief.HOWLING);
        if (howling == null) return;
        if (orangeBlocksAppeared(mc, me) && ticks - howling.strongTick > 20) strongTell(howling, "orange blocks appeared");
        if (ticks % 5 != 0) return;
        Vec3 hp = howling.pos();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!"evoker_fangs".equals(EntityType.getKey(e.getType()).getPath())) continue;
            if (e.position().distanceToSqr(hp) > 9 * 9 && e.distanceToSqr(me) > 6 * 6) continue;
            if (ticks - howling.strongTick > 20) {
                strongTell(howling, "Evoker Fangs appeared");
                if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] evoker fangs near Howling/you");
            }
            break;
        }
    }

    private Chief announced;

    private void announce(Minecraft mc, Chief c, String why) {
        if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] answer for possession #{}: {} ({})", rounds, c, why);
        boolean changed = announced != null;
        announced = c;
        if (!f.alert.get()) return;
        Chat.say("§aSven possessed §l" + c.label + "§r§a (" + why + ")" + (changed ? " §7- changed" : ""));
        try { mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1f, 1.5f); } catch (RuntimeException ignored) {}
    }

    // ---------------- orange blocks (Howling) ----------------

    private Set<BlockPos> scanOrange(Minecraft mc, BlockPos c, int r) {
        Set<BlockPos> out = new HashSet<>();
        for (int x = -r; x <= r; x++) for (int y = -3; y <= 3; y++) for (int z = -r; z <= r; z++) {
            BlockPos p = c.offset(x, y, z);
            String id = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock()).getPath();
            if (id.contains("orange")) out.add(p.immutable());
        }
        return out;
    }

    private static final int ORANGE_R = 8;
    private Set<BlockPos> lastOrange = Set.of();
    private Set<BlockPos> prevOrange;   // last scan's orange blocks
    private BlockPos prevCentre;        // and where that scan was centred

    /**
     * True when an orange block appeared in a spot we had already scanned and that wasn't orange then.
     * Orange blocks that were already there just coming into range as you walk around don't count.
     */
    private boolean orangeBlocksAppeared(Minecraft mc, Player me) {
        if (ticks % 5 != 0) return false;
        BlockPos c = BlockPos.containing(me.position());
        Set<BlockPos> now = scanOrange(mc, c, ORANGE_R);
        Set<BlockPos> fresh = new HashSet<>();
        if (prevOrange != null) {
            for (BlockPos p : now) {
                if (prevOrange.contains(p)) continue;
                if (Math.abs(p.getX() - prevCentre.getX()) <= ORANGE_R && Math.abs(p.getY() - prevCentre.getY()) <= 3
                        && Math.abs(p.getZ() - prevCentre.getZ()) <= ORANGE_R) fresh.add(p);
            }
        }
        prevOrange = now; prevCentre = c;
        if (!fresh.isEmpty() && f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] new orange blocks: {}", fresh.size());
        lastOrange = fresh;
        return !fresh.isEmpty();
    }

    // ---------------- lifecycle ----------------

    private void startFight() {
        active = true; phase = Phase.NONE; bossMaxHp = -1; bossHp = -1;
        possessed = null; announced = null; lastOrange = Set.of(); prevOrange = null; seenInto = null;
        hidden = false; hiddenTicks = 0; everHidden = false; bodyEverSeen = false; roundStart = 0; rounds = 0;
        pups.clear(); bossTrail.clear(); bossLastPos = null; bossTagId = -1;
        if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] fight started");
    }

    private void onPhaseChange(Phase old, Minecraft mc) {
        if (f.debug.get()) SkyHubClient.LOGGER.info("[sven t5] phase {} -> {} (hp {}/{})", old, phase, bossHp, bossMaxHp);
    }

    private void endFight() {
        if (possessed != null) learnWarriorSpeed();
        active = false; phase = Phase.NONE; target = null; reason = ""; hidden = false;
        bossTag = bossBody = null; pups.clear(); bossTrail.clear(); bossTagId = -1; bossLastPos = null;
    }

    /** If Warrior wasn't the possessed one, its top speed this possession was "normal": remember it. */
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

    /** Visible mobs that can be under a nametag, collected once per tick when first needed. */
    private List<Entity> bodies;

    /** The mob a floating nametag belongs to: the tag itself if it's a visible mob, else the nearest mob just below it. */
    private Entity bodyFor(Minecraft mc, Entity tag) {
        if (tag instanceof LivingEntity le && !le.isInvisible() && !(tag instanceof Player)) return tag;
        Vec3 t = tag.position();
        Entity best = null; double bestD = Double.MAX_VALUE;
        if (bodies == null) {
            bodies = new ArrayList<>();
            for (Entity e : mc.level.entitiesForRendering())
                if (e instanceof LivingEntity && !(e instanceof Player) && !e.isInvisible()) bodies.add(e);
        }
        for (Entity e : bodies) {
            if (e == tag) continue;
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
            String s = e.getCustomName().getString();
            return (s.indexOf('§') < 0 ? s : COLOUR.matcher(s).replaceAll("")).trim();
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
        StringBuilder sb = new StringBuilder("[sven t5] phase=" + phase + " hidden=" + hidden + " possession=" + rounds
                + " target=" + target + " hp=" + bossHp + "/" + bossMaxHp);
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.position().distanceToSqr(c) > 20 * 20 || e == mc.player) continue;
            String n = name(e);
            if (n == null && !EntityType.getKey(e.getType()).getPath().contains("wolf")) continue;
            sb.append(String.format(Locale.ROOT, "%n  %s '%s' inv=%s at %.1f %.1f %.1f",
                    EntityType.getKey(e.getType()), n, e.isInvisible(), e.getX(), e.getY(), e.getZ()));
        }
        for (Pup p : pups.values()) {
            sb.append(String.format(Locale.ROOT, "%n  %s speed=%.2f max=%.2f strong=%s weak=%s glued=%d near=%d body=%s",
                    p.type, p.lastSpeed, p.maxAvgSpeed, p.strongTick >= roundStart && p.strongTick >= 0 ? p.strongWhy : "-",
                    p.weakTick >= roundStart && p.weakTick >= 0 ? p.weakWhy : "-", p.gluedTicks, p.nearTicks,
                    p.body == null ? "none" : EntityType.getKey(p.body.getType())));
        }
        SkyHubClient.LOGGER.info(sb.toString());
    }
}
