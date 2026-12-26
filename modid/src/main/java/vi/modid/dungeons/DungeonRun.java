package vi.modid.dungeons;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import vi.modid.client.SkyHubClient;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.TabList;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared state of the dungeon run you are in, read from Hypixel's own text. Every dungeon feature reads this
 * instead of parsing on its own:
 *  - floor: the sidebar's "⏣ The Catacombs (F7)" line;
 *  - run start: Mort's "Here, I found this map..." line, or the sidebar's "Time Elapsed" if you joined late;
 *  - blood / boss / end: the BLOOD DOOR line, The Watcher's lines, the first other "[BOSS]" line, "Defeated ... in";
 *  - run numbers: the tab list's Dungeon section (Secrets Found %, Crypts, Deaths, Puzzles) and sidebar "Cleared: N%";
 *  - party classes: tab list lines like "[312] Name (Mage XL)".
 * Everything resets when the world changes (entering or leaving a dungeon is always a new world).
 * Chat is read in an early phase so Chat Cleanup hiding a line can't break the trackers.
 */
public final class DungeonRun {
    private DungeonRun() {}

    private static final Pattern ICONS = Pattern.compile("[\\uE000-\\uF8FF] ?");

    // ---- patterns (wording from memory of the game; the Dungeon Debug toggle logs the real lines) ----
    private static final Pattern FLOOR = Pattern.compile("\\((E|F[1-7]|M[1-7])\\)");
    private static final Pattern MORT_START = Pattern.compile("^\\[NPC] Mort: Here, I found this map when I first entered the dungeon\\.?$");
    private static final Pattern BLOOD_OPEN = Pattern.compile("^The BLOOD DOOR has been opened!?$");
    private static final Pattern WATCHER_SPAWNED = Pattern.compile("^\\[BOSS] The Watcher: That will be enough for now\\.?$");
    private static final Pattern WATCHER_DONE = Pattern.compile("^\\[BOSS] The Watcher: You have proven yourself\\. You may pass\\.?$");
    private static final Pattern BOSS_LINE = Pattern.compile("^\\[BOSS] ([^:]+): .*$");
    private static final Pattern DEFEATED = Pattern.compile("^☠? ?Defeated (.+?) in (?:(\\d+)m )?(\\d+)s.*$");
    private static final Pattern EXTRA_STATS = Pattern.compile("^> EXTRA STATS <$");
    private static final Pattern TEAM_SCORE = Pattern.compile("^Team Score: (\\d+) \\((S\\+|S|A|B|C|D)\\).*$");
    private static final Pattern CORE_OPEN = Pattern.compile("^The Core entrance is opening!?$");
    private static final Pattern DEATH = Pattern.compile("^☠ (\\w{1,16}) (?:was killed by |were killed by )?(.+?) and became a ghost\\.?$");
    private static final Pattern BLESSING = Pattern.compile("^DUNGEON BUFF! .*?Blessing of (\\w+) ([IVX]+)!?.*$");

    // the whole message only, so a question like "mimic dead?" does not count
    private static final Pattern MIMIC = Pattern.compile("(?i)^(?:party > [^:]+: (?:\\[[^\\]]+] )?)?mimic (?:dead|killed|slain)[!.]*$");
    private static final Pattern PARTY_PRINCE = Pattern.compile("(?i)^party > .*\\bprince (dead|killed)!?$");
    private static final Pattern PARTY_BAT = Pattern.compile("(?i)^party > .*\\bbat (dead|killed)!?$");

    private static final Pattern TAB_SECRETS = Pattern.compile("^Secrets Found: ([\\d.]+)%$");
    private static final Pattern TAB_CRYPTS = Pattern.compile("^Crypts: (\\d+)$");
    private static final Pattern TAB_DEATHS = Pattern.compile("^(?:Team )?Deaths: \\(?(\\d+)\\)?$");
    private static final Pattern TAB_PUZZLES = Pattern.compile("^Puzzles: \\((\\d+)\\)$");
    private static final Pattern TAB_ROOMS = Pattern.compile("^Completed Rooms: (\\d+)$");
    private static final Pattern TAB_MEMBER = Pattern.compile(
            "^\\[\\d+]\\s+(?:\\[[A-Z+]+]\\s+)?(\\w{1,16})\\b.*\\((Archer|Berserk|Healer|Mage|Tank|DEAD|EMPTY)(?:\\s+([IVXLC]+|\\d+))?\\)$");
    private static final Pattern SB_CLEARED = Pattern.compile("^Cleared: (\\d+)%.*$");
    private static final Pattern SB_TIME = Pattern.compile("^Time Elapsed: (?:(\\d+)h ?)?(?:(\\d+)m ?)?(\\d+)s$");

    /** One teammate from the tab list. cls is the last class seen (kept while they are dead). */
    public static final class Member {
        public final String name;
        public String cls = "";
        public String level = "";
        public boolean dead;
        Member(String name) { this.name = name; }
    }

    // ---- state ----
    private static Object lastLevel;
    private static int ticks;
    private static boolean debug;
    private static String lastTabLog = "";

    public static String floor = "";
    public static long start, bloodOpen, watcherSpawned, bloodDone, bossEntry, end;
    public static String bossName = "";
    /** True once Mort's start line was seen; false when the run clock only comes from the sidebar (joined late, reconnected). */
    public static boolean startSeen;
    /** True once the "Defeated ... in" line was seen, so the run was won. */
    public static boolean defeated;
    /** F7 / M7 phase start times (Maxor, Storm, Goldor, Core opened, Necron, Wither King). */
    public static final Map<String, Long> phases = new LinkedHashMap<>();
    public static double secretsPct = -1;
    public static int crypts = -1, deaths = -1, puzzles = -1, puzzlesFailed, puzzlesOpen, completedRooms = -1, clearedPct = -1;
    public static long sidebarElapsedMs = -1;
    public static int teamScore = -1;
    public static String rank = "";
    public static final Map<String, Member> party = new LinkedHashMap<>();
    public static final Map<String, Integer> blessings = new LinkedHashMap<>();
    public static boolean mimicDead, princeDead, batDead;
    /** Deaths this run per player (in the order they first died), and what killed them last. */
    public static final Map<String, Integer> deathsBy = new LinkedHashMap<>();
    public static final Map<String, String> deathCause = new LinkedHashMap<>();

    /** Called with every (non-action-bar) chat line while you are in a dungeon. Stripped of colour. */
    private static final List<Consumer<String>> chatListeners = new CopyOnWriteArrayList<>();
    /** Called once when the run ends (after Team Score or the Defeated line, whichever comes first). */
    private static final List<Runnable> endListeners = new CopyOnWriteArrayList<>();
    /** Called once when the boss room is entered. */
    private static final List<Runnable> bossListeners = new CopyOnWriteArrayList<>();

    public static void onChat(Consumer<String> l) { chatListeners.add(l); }
    public static void onEnd(Runnable r) { endListeners.add(r); }
    public static void onBossEntry(Runnable r) { bossListeners.add(r); }
    public static void setDebug(boolean d) { debug = d; }
    public static boolean debug() { return debug; }

    public static void register() {
        Identifier early = Identifier.fromNamespaceAndPath(SkyHubClient.MOD_ID, "dungeon_run");
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(early, Event.DEFAULT_PHASE);
        ClientReceiveMessageEvents.ALLOW_GAME.register(early, (message, overlay) -> {
            if (!overlay) {
                try { chat(clean(Text.strip(message.getString()))); }
                catch (RuntimeException e) { SkyHubClient.LOGGER.warn("[dungeon] chat handler failed", e); }
            }
            return true;
        });
        ClientTickEvents.END_CLIENT_TICK.register(DungeonRun::tick);
    }

    /** True in the Catacombs: the tab list says so, or Hypixel's own location info does (some setups show no location in tab). */
    public static boolean inDungeon() {
        return HypixelLocation.isInDungeon() || SkyBlockLocation.island().toLowerCase(Locale.ROOT).contains("catacombs");
    }

    /** Takes out Hypixel's private-use icon characters (U+E0xx) so patterns still match lines, names and lore. */
    public static String clean(String s) { return ICONS.matcher(s).replaceAll("").trim(); }

    public static boolean isFloor7() { return floor.equals("F7") || floor.equals("M7"); }

    public static boolean running() { return start > 0 && end == 0; }

    /**
     * Blood and boss rooms that count for score although not done yet: the run will finish them anyway.
     * Both before blood is cleared, the boss room until you are in it (the Entrance floor only counts one).
     */
    public static int roomsAhead() {
        if (bossEntry > 0) return 0;
        if (bloodDone > 0) return 1;
        return floor.equals("E") ? 1 : 2;
    }

    /** Cleared part (0..1) used by the score estimate, with the rooms ahead counted. */
    public static double clearedForScore() {
        double shown = Math.max(0, clearedPct) / 100.0;
        if (completedRooms <= 0 || clearedPct <= 0) return shown;
        double total = Math.round(completedRooms * 100.0 / clearedPct);
        return Math.min(1, (completedRooms + roomsAhead()) / total);
    }

    /**
     * True if we were there when a part that began at {@code from} started: Mort's line was seen, or something else
     * happened before it in this world. After a reconnect mid-boss the first boss line is not the start of anything.
     */
    public static boolean sawStart(long from) {
        if (startSeen) return true;
        for (long t : new long[]{bloodOpen, watcherSpawned, bloodDone, bossEntry}) if (t > 0 && t < from) return true;
        for (long t : phases.values()) if (t < from) return true;
        return false;
    }

    /** Run time so far (or the final time once it ended). Uses the sidebar clock when we missed the start line. */
    public static long elapsed() {
        if (start == 0) return Math.max(0, sidebarElapsedMs);
        return (end > 0 ? end : System.currentTimeMillis()) - start;
    }

    /** Secrets % needed for full explore score on this floor. */
    public static double requiredSecretsPct() {
        return switch (floor) {
            case "E", "F1" -> 30;
            case "F2" -> 40;
            case "F3" -> 50;
            case "F4" -> 60;
            case "F5" -> 70;
            case "F6" -> 85;
            default -> 100;
        };
    }

    private static void reset() {
        floor = "";
        start = bloodOpen = watcherSpawned = bloodDone = bossEntry = end = 0;
        bossName = "";
        startSeen = false;
        defeated = false;
        phases.clear();
        secretsPct = -1;
        crypts = deaths = puzzles = completedRooms = clearedPct = -1;
        puzzlesFailed = puzzlesOpen = 0;
        sidebarElapsedMs = -1;
        teamScore = -1;
        rank = "";
        party.clear();
        blessings.clear();
        mimicDead = princeDead = batDead = false;
        deathsBy.clear();
        deathCause.clear();
    }

    private static void chat(String s) {
        if (s.isEmpty() || !inDungeon()) return;
        long now = System.currentTimeMillis();
        boolean known = true;
        Matcher m;
        if (MORT_START.matcher(s).matches()) {
            if (start == 0) start = now;
            startSeen = true;
        } else if (BLOOD_OPEN.matcher(s).matches()) {
            if (bloodOpen == 0) bloodOpen = now;
        } else if (WATCHER_SPAWNED.matcher(s).matches()) {
            if (watcherSpawned == 0) watcherSpawned = now;
        } else if (WATCHER_DONE.matcher(s).matches()) {
            if (bloodDone == 0) bloodDone = now;
        } else if ((m = BOSS_LINE.matcher(s)).matches()) {
            String who = m.group(1).trim();
            if (!who.equals("The Watcher")) {
                if (bossEntry == 0 && start > 0 && end == 0) {
                    bossEntry = now;
                    bossName = who;
                    for (Runnable r : bossListeners) r.run();
                }
                if (isFloor7() || who.equals("Maxor")) {
                    String phase = switch (who) {
                        case "Maxor" -> "Maxor";
                        case "Storm" -> "Storm";
                        case "Goldor" -> "Goldor";
                        case "Necron" -> "Necron";
                        case "Wither King" -> "Wither King";
                        default -> null;
                    };
                    if (phase != null && !phases.containsKey(phase) && end == 0) phases.put(phase, now);
                }
            }
        } else if (CORE_OPEN.matcher(s).matches()) {
            if (!phases.containsKey("Core")) phases.put("Core", now);
        } else if ((m = DEFEATED.matcher(s)).matches()) {
            defeated = true;
            finish(now);
        } else if (EXTRA_STATS.matcher(s).matches()) {
            finish(now);
        } else if ((m = TEAM_SCORE.matcher(s)).matches()) {
            teamScore = Integer.parseInt(m.group(1));
            rank = m.group(2);
            finish(now);
        } else if ((m = DEATH.matcher(s)).matches()) {
            String who = m.group(1);
            if (who.equals("You")) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) who = mc.player.getName().getString();
            }
            deathsBy.merge(who, 1, Integer::sum);
            deathCause.put(who, m.group(2).trim());
        } else if ((m = BLESSING.matcher(s)).matches()) {
            blessings.put(Text.titleCase(m.group(1)), roman(m.group(2)) + blessings.getOrDefault(Text.titleCase(m.group(1)), 0));
        } else if (MIMIC.matcher(s).matches()) {
            mimicDead = true;
        } else if (s.equals("A Prince falls. +1 Bonus Score") || PARTY_PRINCE.matcher(s).matches()) {
            princeDead = true;
        } else if (s.equals("A Bat has been slain. +1 Bonus Score") || PARTY_BAT.matcher(s).matches()) {
            batDead = true;
        } else {
            known = false;
        }
        if (debug && (known || s.startsWith("[BOSS]") || s.startsWith("[NPC]") || s.contains("☠") || s.contains("Key")
                || s.contains("DUNGEON") || s.contains("Score") || s.contains("door") || s.contains("terminal")
                || s.contains("device") || s.contains("lever") || s.contains("saved"))) {
            SkyHubClient.LOGGER.info("[dungeon] chat '{}' -> {}", s, known ? "used" : "not matched");
        }
        for (Consumer<String> l : chatListeners) {
            try { l.accept(s); }
            catch (RuntimeException e) { SkyHubClient.LOGGER.warn("[dungeon] listener failed on '{}'", s, e); }
        }
    }

    /** Called by the score line, the Defeated line and EXTRA STATS. Runs end listeners once (after a short wait for the score). */
    private static void finish(long now) {
        if (end == 0) {
            end = now;
            if (start == 0 && sidebarElapsedMs > 0) start = now - sidebarElapsedMs;
            pendingEndAt = now + 1500; // let the Team Score line arrive first
        }
    }

    private static long pendingEndAt;

    private static void tick(Minecraft mc) {
        if (mc.level != lastLevel) { lastLevel = mc.level; reset(); pendingEndAt = 0; }
        if (mc.player == null) return;
        if (pendingEndAt > 0 && System.currentTimeMillis() >= pendingEndAt) {
            pendingEndAt = 0;
            for (Runnable r : endListeners) {
                try { r.run(); } catch (RuntimeException e) { SkyHubClient.LOGGER.warn("[dungeon] end listener failed", e); }
            }
        }
        if (++ticks % 10 != 0 || !inDungeon()) return;
        readSidebar(mc);
        readTab(mc);
    }

    private static void readSidebar(Minecraft mc) {
        Matcher fm = FLOOR.matcher(SkyBlockLocation.subArea());
        if (fm.find()) floor = fm.group(1);
        for (String l : Sidebar.lines(mc)) {
            Matcher m;
            if (floor.isEmpty() && (m = FLOOR.matcher(l)).find()) floor = m.group(1);
            if ((m = SB_CLEARED.matcher(l)).matches()) clearedPct = Integer.parseInt(m.group(1));
            else if ((m = SB_TIME.matcher(l)).matches()) {
                long h = m.group(1) == null ? 0 : Long.parseLong(m.group(1));
                long mi = m.group(2) == null ? 0 : Long.parseLong(m.group(2));
                sidebarElapsedMs = ((h * 60 + mi) * 60 + Long.parseLong(m.group(3))) * 1000;
                // joined late or missed Mort's line: start from the sidebar clock
                if (start == 0 && sidebarElapsedMs > 0 && end == 0) start = System.currentTimeMillis() - sidebarElapsedMs;
            }
        }
    }

    private static void readTab(Minecraft mc) {
        List<String> lines = TabList.lines(mc);
        int failed = 0, open = 0;
        boolean inPuzzles = false;
        List<String> logged = debug ? new ArrayList<>() : null;
        for (String raw : lines) {
            String l = clean(raw);
            if (l.isEmpty()) { inPuzzles = false; continue; }
            Matcher m;
            if ((m = TAB_SECRETS.matcher(l)).matches()) { secretsPct = parse(m.group(1)); log(logged, l); }
            else if ((m = TAB_CRYPTS.matcher(l)).matches()) { crypts = Integer.parseInt(m.group(1)); log(logged, l); }
            else if ((m = TAB_DEATHS.matcher(l)).matches()) { deaths = Integer.parseInt(m.group(1)); log(logged, l); }
            else if ((m = TAB_ROOMS.matcher(l)).matches()) { completedRooms = Integer.parseInt(m.group(1)); log(logged, l); }
            else if ((m = TAB_PUZZLES.matcher(l)).matches()) { puzzles = Integer.parseInt(m.group(1)); inPuzzles = true; log(logged, l); }
            else if (inPuzzles && l.contains("[")) {
                if (l.contains("✖")) failed++;
                else if (!l.contains("✔")) open++;
                log(logged, l);
            } else if ((m = TAB_MEMBER.matcher(l)).matches()) {
                Member mem = party.computeIfAbsent(m.group(1), Member::new);
                String c = m.group(2);
                if (c.equals("DEAD")) mem.dead = true;
                else if (!c.equals("EMPTY")) { mem.cls = c; mem.dead = false; if (m.group(3) != null) mem.level = m.group(3); }
                log(logged, l);
            } else if (l.endsWith(":")) {
                inPuzzles = false;
            }
        }
        puzzlesFailed = failed;
        puzzlesOpen = open;
        if (logged != null) {
            String joined = String.join(" | ", logged);
            if (!joined.equals(lastTabLog)) {
                lastTabLog = joined;
                SkyHubClient.LOGGER.info("[dungeon] tab floor={} {}", floor, joined);
            }
        }
    }

    private static void log(List<String> logged, String l) { if (logged != null) logged.add(l); }

    private static double parse(String s) {
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return -1; }
    }

    public static int roman(String r) {
        int total = 0, prev = 0;
        for (int i = r.length() - 1; i >= 0; i--) {
            int v = switch (r.charAt(i)) {
                case 'I' -> 1; case 'V' -> 5; case 'X' -> 10; case 'L' -> 50; case 'C' -> 100; default -> 0;
            };
            total += v < prev ? -v : v;
            prev = Math.max(prev, v);
        }
        return total;
    }

    /** "05:12" style run clock. */
    public static String clock(long ms) {
        long s = Math.max(0, ms) / 1000;
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /** "1:05.3" style split time. */
    public static String splitTime(long ms) {
        long t = Math.max(0, ms);
        return String.format(Locale.ROOT, "%d:%04.1f", t / 60000, (t % 60000) / 1000.0);
    }
}
