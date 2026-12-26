package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.Chat;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.TabList;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Crystal Hollows route. Locations come from HollowsPlaces (Skyblocker, chat, compass, NPCs) and are corrected by what you see yourself
 * (crystal pickups, areas you walk through), by Waypointer, and finally by the NPCs you have seen. Which crystals
 * you have comes from the tab list. While you are in a stop's area without its crystal the route stays there.
 * It draws straight lines between the stops in the order to do them, marks where to warp back, and tells you when to
 * warp. A walkable line to the next stop is optional; the first time it leads towards each crystal in a lobby that
 * line may dig through rock where that saves a lot. It never warps, mines or moves you by itself: /warp cn is only sent
 * when you press its key.
 */
public class CrystalPathFeature extends Feature implements CrystalHollowsState.Listener {
    private static final int LINE = 0xFF4FC3F7, LATER = 0x884FC3F7, STRAIGHT = 0xAAFFAA00,
            OUTLINE = 0xCC06222E, TELEPORT = 0xFFFFD84F;
    static final int DIG = 0xFFFF55DD; // the parts of a mining route that have to be dug
    private static final Vec3 NUCLEUS = new Vec3(513.5, 110, 513.5);
    private static final String KING = RoutePlanner.KING;
    /** Stop name to the crystal you get there; a stop is finished once you hold that crystal. */
    private static final Map<String, String> STOPS = new LinkedHashMap<>();
    static {
        STOPS.put(KING, "Amber");
        STOPS.put(RoutePlanner.QUEEN, "Amber");
        STOPS.put("Jungle Temple", "Amethyst");
        STOPS.put("Mines of Divan", "Jade");
        STOPS.put("Lost Precursor City", "Sapphire");
        STOPS.put("Khazad-dûm", "Topaz");
    }
    private static final String TEMPLE = "Jungle Temple", PRECURSOR = "Lost Precursor City";
    /** NPC name tags that mark the exact spot of a stop. The Jungle Temple's door guardians are handled apart. */
    private static final Map<String, String> NPCS = Map.of(
            "King Yolkar", KING,
            "Professor Robot", PRECURSOR);
    /** After a chat pickup the tab list gets this long to catch up before it is believed over the pickup. */
    private static final long TAB_CATCH_UP_MS = 10_000;
    private static final double DRAW_RANGE = 32;
    private static final long PATH_NANOS = 6_000_000; // search time allowed per tick
    private static final int OFF_PATH_TICKS = 6, SHORT_PATH_TICKS = 30;
    private static final long PARTIAL_NANOS = 250_000_000; // a long search shows what it has this often
    private static final long WARP_COOLDOWN_MS = 2_000;
    /** How many route updates in a row (two a second) must say you left an area before the route moves on. */
    private static final int LEAVE_AREA_UPDATES = 3;
    private static final double ARRIVED = 8;
    /** How long King's Scent lets you into the Goblin Queen's Den, unless the tab list still shows it after that. */
    private static final long SCENT_MS = 20 * 60_000;

    private final CrystalHollowsState state;
    private final HollowsPlaces places;
    private volatile Map<String, Vec3> known = Map.of(); // the last answer of locations()
    private final Map<String, Vec3> seen = new LinkedHashMap<>();      // exact spots: crystal pickups
    private final Map<String, Vec3> npcs = new LinkedHashMap<>();      // NPCs seen: these beat every other source
    private final Map<String, Boolean> tab = new LinkedHashMap<>();    // crystal to held, as the tab list says
    private final Map<String, Long> pickedUp = new LinkedHashMap<>();  // crystal to when chat reported the pickup
    private Set<String> held = Set.of();
    private boolean queenNext, templeOpen, replanNow, walkOnly, queenUnknownSaid;
    private String stayArea = "";
    private final Map<String, double[]> walked = new LinkedHashMap<>(); // x, y, z sums and count inside an area
    private final Map<String, Vec3> walkedSpot = new LinkedHashMap<>(); // that average, moved only in big steps
    private final Set<String> mineDone = new HashSet<>(); // crystals whose mining route has been used in this lobby
    private boolean pathMines; // whether the current line and search may dig
    private int outOfArea;
    private String nextName;
    private Vec3 nextPos;
    private long lastWarp, partialAt;
    private Map<String, Vec3> stops = new LinkedHashMap<>();
    private record Detected(Vec3 pos, ClientLevel level) {}
    private final Map<String, Detected> detected = new LinkedHashMap<>(); // Waypointer's finds
    private static final Pattern WAYPOINTER = Pattern.compile("^\\[WP\\] Detected (.+?) at (-?\\d+),? (-?\\d+),? (-?\\d+)");
    private RoutePlanner.Plan plan = RoutePlanner.Plan.NONE; // what the route leads to now
    private RoutePlanner.Plan run = RoutePlanner.Plan.NONE;  // the whole run from runStart, for the lines
    private Vec3 runStart = NUCLEUS; // the last stop you finished, so the order does not change as you walk about
    private Vec3 queenWaits; // the Queen's Den, while it can't be on the route because King Yolkar is not found yet
    private boolean kingDone; // you have King's Scent
    private long scentEnds, scentGoneAt; // scentGoneAt: 0 once the player has been told
    private boolean kingHidden; // in Goblin Holdout, but it isn't known where King Yolkar is

    private PathFinder search;
    private PathFinder.Result path;
    private String pathTarget = "";
    private Vec3 pathGoal;
    private int ticks, pathAge;
    private long testUntil;
    private Vec3 testGoal;
    private String lastPlanLog = "", lastLocationLog = "";

    private static final String SHORTEST = "Shortest Run", CLOSEST = "Closest First";

    public final Setting.Bool runLines = add(new Setting.Bool("run_lines", "Lines Between Crystals In Run Order", true));
    public final Setting.Choice runOrder = add(new Setting.Choice("run_order", "Run Order",
            List.of(SHORTEST, CLOSEST), SHORTEST));
    public final Setting.Action compare = add(new Setting.Action("compare_orders", "Compare Both Orders In Chat", "Compare",
            this::compareOrders));
    public final Setting.Bool nucleus = add(new Setting.Bool("nucleus", "Route Ends At Nucleus", true));
    public final Setting.Bool warpHint = add(new Setting.Bool("warp_hint", "Show Warp Now Hint", true));
    public final Setting.Keybind warpKeybind = add(new Setting.Keybind("warp_key", "Warp Now Key"));
    public final Setting.Slider hintX = add(new Setting.Slider("hint_x", "Warp Hint X (%)", 50, 0, 100, 1));
    public final Setting.Slider hintY = add(new Setting.Slider("hint_y", "Warp Hint Y (%)", 20, 0, 100, 1));
    public final Setting.Slider hintScale = add(new Setting.Slider("hint_scale", "Warp Hint Size", 1.2, 0.5, 3.0, 0.1));
    public final Setting.Bool nextHint = add(new Setting.Bool("next_hint", "Show What Comes Next In An Area", true));
    public final Setting.Slider nextX = add(new Setting.Slider("next_x", "Next Stop X (%)", 50, 0, 100, 1));
    public final Setting.Slider nextY = add(new Setting.Slider("next_y", "Next Stop Y (%)", 26, 0, 100, 1));
    public final Setting.Slider nextScale = add(new Setting.Slider("next_scale", "Next Stop Size", 1.0, 0.5, 3.0, 0.1));
    // Off by default, by VirusFlicks's choice. Not the id "walkable": configs saved that one as on.
    public final Setting.Bool walkable = add(new Setting.Bool("walking_line", "Walking Line To Next Stop", false));
    private final Setting.Group walking = add(new Setting.Group("walking", "Walking Line Settings"));
    public final Setting.Bool mining = inWalking(new Setting.Bool("mining_route", "Mining Route The First Time", true));
    public final Setting.Action rearm = inWalking(new Setting.Action("mining_again", "Show Mining Routes Again", "Reset",
            this::rearmMining));
    public final Setting.Slider miningX = inWalking(new Setting.Slider("mining_x", "Mining Line X (%)", 50, 0, 100, 1));
    public final Setting.Slider miningY = inWalking(new Setting.Slider("mining_y", "Mining Line Y (%)", 32, 0, 100, 1));
    public final Setting.Slider miningScale = inWalking(new Setting.Slider("mining_scale", "Mining Line Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool markers = add(new Setting.Bool("markers", "Show Stop Labels", true));
    // New id on purpose: configs saved with the old "on" default must pick up the new one.
    public final Setting.Bool ignoreHeld = addDev(new Setting.Bool("test_show_held",
            "Show Places I Already Have", false));
    public final Setting.Slider width = add(new Setting.Slider("line_width", "Line Width", 8, 2, 16, 1));
    public final Setting.Action reset = add(new Setting.Action("reset", "Remembered Route", "Forget", this::forget));
    public final Setting.Action test = addDev(new Setting.Action("test", "Draw A Test Path For 30 Seconds", "Test", this::startTest));
    public final Setting.Bool debug = add(new Setting.Bool("route_log", "Log Route (debug)", true));

    public CrystalPathFeature(CrystalHollowsState state, HollowsPlaces places) {
        super("crystal_path", "Crystal Path Lines",
                "Lines between the Crystal Hollows locations in the best order to do them, with a warp hint and key.", Category.MINING);
        this.state = state;
        this.places = places;
        state.addListener(this);
        setEnabled(true);
        WorldRender.register(this::render);
    }

    private <S extends Setting<?>> S inWalking(S s) { s.setGroup(walking); return add(s); }

    private void forget() {
        state.forgetCrystals();
        pickedUp.clear();
        detected.clear();
        clear();
        Chat.say("Crystal route forgotten for this lobby.");
    }

    private void clear() {
        seen.clear();
        npcs.clear();
        tab.clear();
        pickedUp.clear();
        held = Set.of();
        queenNext = false;
        templeOpen = false;
        queenUnknownSaid = false;
        stayArea = "";
        walked.clear();
        walkedSpot.clear();
        known = Map.of();
        mineDone.clear();
        outOfArea = 0;
        run = RoutePlanner.Plan.NONE;
        runStart = NUCLEUS;
        queenWaits = null;
        nextName = null;
        nextPos = null;
        stops = new LinkedHashMap<>();
        plan = RoutePlanner.Plan.NONE;
        kingDone = false;
        kingHidden = false;
        scentGoneAt = 0;
        // a find made in the lobby we have just entered is still good
        detected.values().removeIf(d -> d.level() != Minecraft.getInstance().level);
        dropPath();
    }

    /** A message another mod printed locally, e.g. "[WP] Detected Lost Precursor City at 748 112 633. [Share]". */
    public void onLocalMessage(Component message) {
        String line = Text.strip(message.getString()).trim();
        if (!line.startsWith("[WP] Detected ")) return;
        Matcher m = WAYPOINTER.matcher(line);
        String name = m.find() ? stopFor(m.group(1)) : null;
        if (name == null) {
            log("Waypointer line not used: " + line);
            return;
        }
        Vec3 pos = new Vec3(Integer.parseInt(m.group(2)) + 0.5, Integer.parseInt(m.group(3)),
                Integer.parseInt(m.group(4)) + 0.5);
        detected.put(name, new Detected(pos, Minecraft.getInstance().level));
        log("Waypointer found " + name + " at " + BlockPos.containing(pos).toShortString());
    }

    /** Our stop name for whatever another mod calls the place. */
    private static String stopFor(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("queen")) return RoutePlanner.QUEEN;
        if (n.contains("king") || n.contains("yolkar")) return KING;
        if (n.contains("jungle temple")) return "Jungle Temple";
        if (n.contains("divan")) return "Mines of Divan";
        if (n.contains("precursor") || n.contains("lost city")) return "Lost Precursor City";
        if (n.contains("khazad") || n.contains("bal")) return "Khazad-dûm";
        return null;
    }

    private void dropPath() {
        search = null;
        path = null;
        pathTarget = "";
        pathGoal = null;
    }

    private void startTest() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Vec3 look = mc.player.getLookAngle();
        testGoal = mc.player.position().add(new Vec3(look.x, 0, look.z).normalize().scale(30));
        testUntil = System.currentTimeMillis() + 30_000;
        dropPath();
        Chat.say(isEnabled() ? "Test path to a spot 30 blocks ahead. Close the menu and look."
                : "Turn Crystal Path Lines on first to see the test path.");
    }

    private boolean testing() { return System.currentTimeMillis() < testUntil; }

    /** A loot bundle ends a nucleus run, after which every crystal can be collected again. */
    public void onChatLine(String line) {
        if (CrystalText.kingSendsYouOn(line)) {
            kingDone = true;
            scentEnds = System.currentTimeMillis() + SCENT_MS;
            queenNext = true;
            queenUnknownSaid = false;
            Vec3 king = npcs.get(KING);
            var player = Minecraft.getInstance().player;
            if (king != null || player != null) runStart = king != null ? king : player.position();
            replanNow = true;
            dropPath();
            log("King Yolkar's message seen, Goblin Queen's Den is next");
            return;
        }
        if (CrystalText.scentGone(line)) {
            loseScent();
            return;
        }
        if (line.contains("CRYSTAL NUCLEUS LOOT BUNDLE")) {
            state.forgetCrystals();
            pickedUp.clear();
            kingDone = false;
            queenNext = false;
            templeOpen = false;
            runStart = NUCLEUS;
            replanNow = true;
            dropPath();
            log("nucleus run finished, stops reset");
        }
    }

    /** The Queen's Den is closed to you again until you have been back to the King. */
    private void loseScent() {
        if (!kingDone) return;
        kingDone = false;
        queenNext = false;
        replanNow = true;
        dropPath();
        scentGoneAt = System.currentTimeMillis();
        log("King's Scent is gone");
    }

    /** Taking the Amber crystal ends the scent too, so give that a moment to show up before sending anyone back. */
    private void tellScentGone() {
        if (scentGoneAt == 0 || System.currentTimeMillis() - scentGoneAt < 3_000) return;
        scentGoneAt = 0;
        if (!kingDone && !held.contains("Amber")) {
            Chat.say("King's Scent has run out. See King Yolkar again before you go to the Goblin Queen's Den.");
        }
    }

    public void tick(Minecraft mc) {
        if (!isEnabled() || mc.player == null || mc.level == null) return;
        ticks++;
        pathAge++;
        boolean inHollows = state.inCrystalHollows() && state.lobbyReady();
        if (testing()) {
            follow(mc, "test", testGoal);
            return;
        }
        if (!inHollows) { dropPath(); return; }
        if (ticks % 10 == 0 || replanNow) {
            replanNow = false;
            learn(mc);
            replan(mc);
        }
        String next = plan.order().isEmpty() ? null : plan.order().get(0);
        if (next == null) { dropPath(); return; }
        // if warping is shorter, show the walk from the nucleus side only once you are there
        if (walkable.get() && !plan.warpFirst()) follow(mc, next, stops.get(next));
        else dropPath();
    }

    /** What you have seen yourself. */
    private void learn(Minecraft mc) {
        Vec3 p = mc.player.position();
        for (String line : Sidebar.lines(mc)) {
            for (String name : STOPS.keySet()) {
                if (name.equals(KING) || !line.contains(name)) continue;
                double[] s = walked.computeIfAbsent(name, k -> new double[4]);
                s[0] += p.x; s[1] += p.y; s[2] += p.z; s[3]++;
            }
        }
        for (var e : mc.level.entitiesForRendering()) {
            var tag = e.getCustomName();
            if (tag == null) continue;
            String name = Text.strip(tag.getString()).toLowerCase(Locale.ROOT);
            NPCS.forEach((npc, stop) -> {
                if (!name.contains(npc.toLowerCase(Locale.ROOT))) return;
                if (npcs.put(stop, e.position()) == null) log("saw " + npc + " at " + e.blockPosition().toShortString());
            });
        }
    }

    /** The exact spot of a stop's NPC, or null. For the Jungle Temple it is the middle of the two door guardians. */
    private Vec3 npc(String stop) {
        if (!stop.equals(TEMPLE)) return npcs.get(stop);
        List<Vec3> guards = state.guardians();
        if (templeOpen || guards.size() < 2) return null; // once the door is open there is no reason to go back
        Vec3 a = null, b = null;
        for (int i = 0; i < guards.size(); i++) {
            for (int j = i + 1; j < guards.size(); j++) {
                if (a == null || guards.get(i).distanceTo(guards.get(j)) < a.distanceTo(b)) {
                    a = guards.get(i);
                    b = guards.get(j);
                }
            }
        }
        return a.distanceTo(b) > 12 ? null : a.lerp(b, 0.5);
    }

    /** Crystals held: the tab list decides, chat pickups count until it has had time to catch up. */
    private void readCrystals(Minecraft mc) {
        Map<String, Boolean> now = CrystalText.tabCrystals(TabList.lines(mc));
        if (!now.equals(tab)) {
            log("tab list crystals (true is held): " + now);
            tab.clear();
            tab.putAll(now);
        }
        Set<String> out = new LinkedHashSet<>();
        for (String crystal : CrystalHollowsState.CRYSTALS) {
            boolean picked = state.crystalPositions().containsKey(crystal);
            Boolean listed = tab.get(crystal);
            Long at = pickedUp.get(crystal);
            boolean fresh = picked && at != null && System.currentTimeMillis() - at < TAB_CATCH_UP_MS;
            if (listed == null ? picked : listed || fresh) out.add(crystal);
        }
        if (ignoreHeld.get()) out.clear(); // testing: every place stays on the route
        if (!out.equals(held)) {
            log("crystals held: " + out);
            held = out;
        }
    }

    /** The stop whose area you are standing in and still have something to do at, or null. */
    private String areaStop(List<String> sidebar) {
        for (String line : sidebar) {
            String found = null;
            if (line.contains("Goblin Holdout")) found = kingDone ? null : KING;
            else for (String name : STOPS.keySet()) {
                if (name.equals(KING) || name.equals(RoutePlanner.QUEEN) && !kingDone && !queenNext) continue;
                if (line.contains(name)) found = name;
            }
            if (found != null && !held.contains(STOPS.get(found))) return found;
        }
        return null;
    }

    /** Best first: NPC, Waypointer, a spot you saw, the shared list of places, then the middle of where you walked. */
    private Map<String, Vec3> locations() {
        Map<String, Vec3> out = new LinkedHashMap<>();
        Map<String, Vec3> shared = places.positions();
        Map<String, String> source = new LinkedHashMap<>();
        for (String name : STOPS.keySet()) {
            Vec3 pos = shared.get(name);
            if (pos != null) source.put(name, "shared");
            double[] w = walked.get(name);
            if (w != null && pos == null) {
                // the average creeps with every step you take; following it would make the line wobble
                Vec3 average = new Vec3(w[0] / w[3], w[1] / w[3], w[2] / w[3]);
                pos = walkedSpot.merge(name, average, (old, now) -> old.distanceTo(now) > 12 ? now : old);
                source.put(name, "walked");
            }
            Vec3 exact = seen.get(name);
            if (exact != null) { pos = exact; source.put(name, "seen"); }
            Detected wp = detected.get(name);
            if (wp != null) { pos = wp.pos(); source.put(name, "waypointer"); }
            Vec3 npc = npc(name);
            if (npc != null) { pos = npc; source.put(name, "npc"); }
            if (pos != null) out.put(name, pos);
        }
        StringBuilder sb = new StringBuilder();
        out.forEach((n, v) -> sb.append(n).append(" [").append(source.get(n)).append("] ")
                .append(BlockPos.containing(v).toShortString()).append("; "));
        // only log when a location appears, changes source or moves noticeably
        String key = out.keySet().stream().map(n -> n + source.get(n)).reduce("", String::concat);
        if (!key.equals(lastLocationLog)) { lastLocationLog = key; log("locations: " + sb + "(shared list has " + shared.keySet() + ")"); }
        known = Map.copyOf(out);
        return out;
    }

    /** Where the route thinks its stops are, for the map. Empty while the route is off. */
    Map<String, Vec3> knownStops() { return isEnabled() ? known : Map.of(); }

    /** True while King Yolkar's scent lets you into the Goblin Queen's Den. */
    boolean hasKingsScent() { return kingDone; }

    private void replan(Minecraft mc) {
        readCrystals(mc);
        if (kingDone && System.currentTimeMillis() > scentEnds
                && TabList.lines(mc).stream().noneMatch(l -> l.contains("King's Scent"))) loseScent();
        tellScentGone();
        if (held.contains("Amber")) queenNext = false;
        List<String> sidebar = Sidebar.lines(mc);
        boolean inTemple = sidebar.stream().anyMatch(l -> l.contains(TEMPLE));
        if (inTemple != walkOnly) {
            walkOnly = inTemple;
            dropPath();
            log(inTemple ? "in the Jungle Temple: walking and jumping only" : "teleport paths allowed again");
        }
        Map<String, Vec3> todo = locations();
        todo.keySet().removeIf(name -> held.contains(STOPS.get(name)) || (name.equals(KING) && kingDone));
        // you cannot do the Queen without the King, so while he isn't found she is only marked
        queenWaits = kingDone || queenNext || todo.containsKey(KING) ? null : todo.remove(RoutePlanner.QUEEN);
        Vec3 at = mc.player.position();
        String current = plan.order().isEmpty() ? null : plan.order().get(0);
        String here = areaStop(sidebar);
        if (here != null) outOfArea = 0;
        else if (!stayArea.isEmpty() && !held.contains(STOPS.get(stayArea)) && !(stayArea.equals(KING) && kingDone)
                && ++outOfArea < LEAVE_AREA_UPDATES) here = stayArea; // walking along an edge must not flip the route
        boolean warping = plan.warpFirst();
        String area = here == null ? "" : here;
        if (!area.equals(stayArea)) {
            stayArea = area;
            log(here == null ? "no longer staying in an area" : "staying in the area of " + here);
        }
        kingHidden = KING.equals(here) && !todo.containsKey(KING);
        stops = todo;
        // in a stop's area that stop comes first, wherever it would be in the order
        run = RoutePlanner.plan(runStart, NUCLEUS, todo, nucleus.get(), here, closestFirst());
        String start = run.order().isEmpty() ? null : run.order().get(0);
        if (here != null) {
            // stay put: only ever lead to something in this area (its NPC, else where it was last reported)
            plan = here.equals(start) ? new RoutePlanner.Plan(run.order(), run.length(), run.warps(), false)
                    : RoutePlanner.Plan.NONE;
        } else if (queenNext && !todo.containsKey(RoutePlanner.QUEEN)) {
            plan = RoutePlanner.Plan.NONE;
            if (!queenUnknownSaid) {
                queenUnknownSaid = true;
                Chat.say("Next is the Goblin Queen's Den, but its location is not known yet.");
            }
        } else if (start != null) {
            plan = new RoutePlanner.Plan(run.order(), run.length(), run.warps(),
                    RoutePlanner.warpShorter(at, NUCLEUS, todo.get(start)));
        } else if (nucleus.get() && !held.isEmpty()) { // nothing left but to go back
            stops = new LinkedHashMap<>(Map.of("Crystal Nucleus", NUCLEUS));
            plan = new RoutePlanner.Plan(List.of("Crystal Nucleus"), 0, 0,
                    RoutePlanner.warpShorter(at, NUCLEUS, NUCLEUS));
        } else {
            plan = RoutePlanner.Plan.NONE;
        }
        String first = plan.order().isEmpty() ? null : plan.order().get(0);
        if (here == null && warping && !plan.warpFirst() && first != null && first.equals(current)
                && RoutePlanner.warpStillShorter(at, NUCLEUS, stops.get(first))) {
            plan = new RoutePlanner.Plan(plan.order(), plan.length(), plan.warps(), true);
        }
        // arriving, at the stop or in its area, is the end of that crystal's mining route
        if (first != null && STOPS.containsKey(first) && (first.equals(here) || at.distanceTo(stops.get(first)) < ARRIVED)
                && mineDone.add(STOPS.get(first))) {
            log("arrived for " + STOPS.get(first) + ", walking routes only from here");
        }
        comingNext(here);
        String text = String.join(" -> ", plan.order()) + (plan.warpFirst() ? " (warp first)" : "");
        if (!text.equals(lastPlanLog)) {
            lastPlanLog = text;
            log("route from " + mc.player.blockPosition().toShortString() + ": " + text
                    + ", " + runOrder.get() + ", about " + Math.round(plan.walked()) + " blocks and " + plan.warps()
                    + " warps, have " + held);
        }
    }

    /** While the route stays in an area: what it will lead to once you have that area's crystal. */
    private void comingNext(String here) {
        nextName = null;
        nextPos = null;
        if (here == null) return;
        int after = run.order().indexOf(here) + 1;
        if (after < run.order().size()) nextName = run.order().get(after);
        else if (nucleus.get()) nextName = "Crystal Nucleus";
        if (nextName != null) nextPos = stops.getOrDefault(nextName, NUCLEUS);
    }

    private boolean closestFirst() { return runOrder.get().equals(CLOSEST); }

    /** Both orders for what is left of this run, so they can be compared. Only you see it. */
    private void compareOrders() {
        if (!isEnabled() || !state.inCrystalHollows() || run.order().isEmpty()) {
            Chat.say("No run to compare yet. It needs to know at least one crystal place in this lobby.");
            return;
        }
        for (String mode : List.of(SHORTEST, CLOSEST)) {
            RoutePlanner.Plan p = RoutePlanner.plan(runStart, NUCLEUS, stops, nucleus.get(), null, mode.equals(CLOSEST));
            Chat.say(mode + ": " + String.join(", ", p.order()) + ". About " + Math.round(p.walked()) + " blocks in straight lines and "
                    + p.warps() + (p.warps() == 1 ? " warp." : " warps."));
        }
    }

    /** The line about the stop after this one, or why there is no line to King Yolkar, or null. */
    public String nextText() {
        var player = Minecraft.getInstance().player;
        if (!isEnabled() || player == null || !state.inCrystalHollows()) return null;
        if (kingHidden) return "Look for King Yolkar. The line comes back when he is near.";
        if (!nextHint.get() || nextName == null) return null;
        return "Next: " + nextName + " (" + Math.round(player.position().distanceTo(nextPos)) + "m)";
    }

    /** The line that says the route on screen is a mining route, or null. */
    public String miningText() {
        if (!isEnabled() || !walkable.get() || !pathMines || path == null || path.dig().isEmpty() || testing() || !state.inCrystalHollows()) return null;
        return "Mining route to " + pathTarget + ", dig the pink parts";
    }

    private void rearmMining() {
        mineDone.clear();
        dropPath();
        Chat.say("Mining routes will be shown again.");
    }

    /** The first trip towards each crystal in a lobby may dig. Never inside the Jungle Temple. */
    private boolean wantsMining(String target) {
        String crystal = STOPS.get(target);
        return mining.get() && !walkOnly && crystal != null && !held.contains(crystal) && !mineDone.contains(crystal);
    }

    /** Keeps a walkable path to the target, searching a little each tick. */
    private void follow(Minecraft mc, String target, Vec3 goal) {
        Vec3 p = mc.player.position();
        boolean middle = target.equals(TEMPLE) && npc(TEMPLE) != null; // end right between the guardians
        boolean digging = wantsMining(target);
        if (digging != pathMines) { // a mined line and a walked one are not to be compared with each other
            dropPath();
            pathMines = digging;
        }
        boolean changed = !target.equals(pathTarget) || pathGoal == null || pathGoal.distanceTo(goal) > (middle ? 1 : 4);
        // a new destination clears the line; a destination that only shifted keeps it up while searching again
        if (!target.equals(pathTarget)) path = null;
        if (changed) search = null;
        boolean stale = path == null || pathAge > OFF_PATH_TICKS && strayed(p)
                || pathAge > SHORT_PATH_TICKS && !path.reachedGoal();
        if (search == null && (changed || stale)) {
            pathTarget = target;
            pathGoal = goal;
            // with no line yet the first slice of the search is shown at once, else after a quarter of a second
            partialAt = System.nanoTime() + (path == null ? 0 : PARTIAL_NANOS);
            Vec3 temple = stops.get(TEMPLE);
            search = new PathFinder(mc.level, mc.player.blockPosition(), p.y, BlockPos.containing(goal), !walkOnly,
                    middle ? 1.5 : 3, digging, temple == null ? null : BlockPos.containing(temple));
        }
        if (search == null) return;
        PathFinder.Result r = search.step(PATH_NANOS);
        if (r == null) {
            if (System.nanoTime() - partialAt < 0) return;
            partialAt = System.nanoTime() + PARTIAL_NANOS;
            PathFinder.Result soFar = search.partial();
            if (soFar.points().size() > 1 && (path == null || strayed(p))) {
                path = soFar;
                pathAge = 0;
            }
            return;
        }
        search = null;
        pathAge = 0;
        log((digging ? "mining path to " : "path to ") + pathTarget + ": " + r.points().size() + " steps, searched "
                + r.searched() + (r.reachedGoal() ? ", reached" : ", stops short (walls or unloaded)"));
        if (path == null || r.reachedGoal() || strayed(p) || closer(r, path)) {
            path = r;
        } else if (path.reachedGoal() && end(path).distanceTo(pathGoal) > 4) {
            // the line we keep was for where the goal used to be, so it no longer counts as arriving
            path = new PathFinder.Result(path.points(), false, path.searched(), path.dig());
        }
    }

    private static Vec3 end(PathFinder.Result r) {
        return r.points().get(r.points().size() - 1);
    }

    /** Is the new path meaningfully better? Without this, near equal answers take turns and the line flickers. */
    private boolean closer(PathFinder.Result now, PathFinder.Result old) {
        return end(now).distanceTo(pathGoal) < end(old).distanceTo(pathGoal) - 3;
    }

    /** True when the player has left the drawn path. */
    private boolean strayed(Vec3 p) {
        if (path == null || path.points().isEmpty()) return true;
        for (Vec3 point : path.points()) if (point.distanceToSqr(p) < 9) return false;
        return true;
    }

    /** The warp hint to show on screen, or null. */
    public String warpText() {
        if (!isEnabled() || !warpHint.get() || !plan.warpFirst() || plan.order().isEmpty()
                || !state.inCrystalHollows()) return null;
        return "Warp now";
    }

    /** The warp key was pressed: one command for one press, anywhere in the Crystal Hollows. */
    public void warpKey(Minecraft mc) {
        String why = null;
        long now = System.currentTimeMillis();
        if (mc.player == null) why = "no player";
        else if (!isEnabled()) why = "Crystal Path Lines is off";
        else if (!state.inCrystalHollows()) why = "not in the Crystal Hollows";
        else if (now - lastWarp < WARP_COOLDOWN_MS) why = "pressed again within two seconds";
        if (why != null) {
            SkyHubClient.LOGGER.info("[crystal route] warp key pressed, ignored: {}", why);
            return;
        }
        lastWarp = now;
        SkyHubClient.LOGGER.info("[crystal route] warp key pressed, sending /warp cn");
        mc.player.connection.sendCommand("warp cn");
    }

    private void log(String message) {
        if (debug.get()) SkyHubClient.LOGGER.info("[crystal route] {}", message);
    }

    @Override public void onKeyHandedIn() {
        templeOpen = true;
        replanNow = true;
    }

    @Override public void onCrystalCollected(String crystal, Vec3 pos) {
        STOPS.forEach((stop, c) -> { if (c.equals(crystal) && !stop.equals(KING)) seen.put(stop, pos); });
        pickedUp.put(crystal, System.currentTimeMillis());
        plan = RoutePlanner.Plan.NONE; // forget the old destination so the line moves on at once
        runStart = pos;
        replanNow = true;
        dropPath();
        log("collected " + crystal + " at " + BlockPos.containing(pos).toShortString());
    }

    @Override public void onLobbyChange() { clear(); }

    private void render(WorldRender.Frame f) {
        if (!isEnabled()) return;
        boolean test = testing();
        if (!test && (!state.inCrystalHollows() || !state.lobbyReady())) return;
        float w = width.get().floatValue();

        if ((test || walkable.get()) && path != null && path.points().size() > 1) {
            List<Vec3> ahead = ahead(path.points());
            drawNear(f, ahead, OUTLINE, w + 4); // dark edge first so the line stands out on any background
            drawRoute(f, ahead, path.dig(), w);
            if (!path.reachedGoal()) { // the rest of the way cannot be walked from here (yet)
                drawLine(f, path.points().get(path.points().size() - 1), pathGoal, STRAIGHT, Math.max(1, w - 2));
            }
        }
        if (test) return;

        if (queenWaits != null && markers.get()) mark(f, RoutePlanner.QUEEN, queenWaits, " (find King Yolkar first)");
        if (runLines.get() && !run.order().isEmpty()) {
            drawRun(f, w);
            return;
        }
        if (plan.order().isEmpty()) return;
        String next = plan.order().get(0);
        Vec3 p = stops.get(next);
        // with no walkable line (switched off, warping, or still searching) point straight at the next stop
        if (!walkable.get() || path == null) drawLine(f, f.cameraPos().add(0, -1.2, 0), p, LATER, Math.max(1, w - 2));
        if (markers.get()) mark(f, "1. " + next, p, "");
    }

    /** The whole run: a line for each leg, from the nucleus (yellow) where warping there first is shorter. */
    private void drawRun(WorldRender.Frame f, float w) {
        List<String> order = run.order();
        Vec3 from = runStart;
        for (int i = 0; i < order.size(); i++) {
            Vec3 p = stops.get(order.get(i));
            if (p == null) return;
            boolean warp = RoutePlanner.warpShorter(from, NUCLEUS, p);
            int color = warp ? TELEPORT : LINE;
            // the leg you are on is the bright one
            drawLine(f, warp ? NUCLEUS : from, p, i == 0 ? color : color & 0xFFFFFF | 0x99000000, Math.max(1, i == 0 ? w : w - 2));
            if (markers.get()) {
                Vec3 to = i + 1 < order.size() ? stops.get(order.get(i + 1)) : nucleus.get() ? NUCLEUS : null;
                mark(f, i + 1 + ". " + order.get(i), p, to != null && RoutePlanner.warpShorter(p, NUCLEUS, to) ? ", then warp here" : "");
            }
            from = p;
        }
        if (markers.get() && runStart.equals(NUCLEUS) && f.cameraPos().distanceTo(NUCLEUS) > 20) mark(f, "Start", NUCLEUS, "");
    }

    private static void mark(WorldRender.Frame f, String name, Vec3 p, String note) {
        label(f, name + " " + Math.round(f.cameraPos().distanceTo(p)) + "m" + note, p.add(0, 1.6, 0), 1.8f, 0xFFFFFFFF);
    }

    /** The path from the player onwards: what has already been walked is left off. */
    private static List<Vec3> ahead(List<Vec3> pts) {
        var player = Minecraft.getInstance().player;
        if (player == null) return pts;
        Vec3 feet = player.position().add(0, 0.25, 0);
        int nearest = 0;
        for (int i = 1; i < pts.size(); i++) {
            if (pts.get(i).distanceToSqr(feet) < pts.get(nearest).distanceToSqr(feet)) nearest = i;
        }
        if (pts.get(nearest).distanceToSqr(feet) > 36) return pts; // off the path, show all of it
        List<Vec3> out = new ArrayList<>();
        out.add(feet);
        out.addAll(pts.subList(Math.min(pts.size() - 1, nearest + 1), pts.size()));
        return out;
    }

    /** The line itself, in the mining colour wherever there is rock to get through. */
    private static void drawRoute(WorldRender.Frame f, List<Vec3> pts, Set<BlockPos> dig, float width) {
        if (dig.isEmpty()) {
            drawNear(f, pts, LINE, width);
            return;
        }
        int from = 0;
        for (int i = 2; i <= pts.size(); i++) {
            boolean digging = dig.contains(BlockPos.containing(pts.get(from + 1)));
            if (i < pts.size() && dig.contains(BlockPos.containing(pts.get(i))) == digging) continue;
            drawNear(f, pts.subList(from, i), digging ? DIG : LINE, width);
            from = i - 1;
        }
    }

    /** The part of the walkable path close enough to see properly. */
    private static void drawNear(WorldRender.Frame f, List<Vec3> pts, int color, float width) {
        Vec3 cam = f.cameraPos();
        List<Vec3> run = new ArrayList<>();
        Vec3 last = null;
        for (Vec3 p : pts) {
            boolean near = p.distanceTo(cam) < 80;
            // ordinary steps are half a block, so a long gap between two points is a teleport
            boolean hop = last != null && last.distanceTo(p) > 3;
            if (hop || !near) {
                if (run.size() > 1) f.line(run, color, width);
                run = new ArrayList<>();
                if (hop && near) dotted(f, last, p, color == OUTLINE ? OUTLINE : TELEPORT, width);
            }
            if (near) run.add(p);
            last = p;
        }
        if (run.size() > 1) f.line(run, color, width);
    }

    private static void dotted(WorldRender.Frame f, Vec3 a, Vec3 b, int color, float width) {
        int pieces = Math.max(2, (int) Math.round(a.distanceTo(b)));
        for (int i = 0; i < pieces; i++) {
            f.line(a.lerp(b, (double) i / pieces), a.lerp(b, (i + 0.5) / pieces), color, width);
        }
    }

    /**
     * Long lines are cut into short pieces and each point is pulled in towards the camera. Seen through walls this
     * lands on the same pixels, but avoids the line shader's fog, the far clip plane and the twisting it does when
     * one end of a long piece is behind the camera.
     */
    private static void drawLine(WorldRender.Frame f, Vec3 a, Vec3 b, int color, float width) {
        Vec3 cam = f.cameraPos();
        int pieces = Math.max(1, (int) Math.ceil(a.distanceTo(b) / 4));
        List<Vec3> pts = new ArrayList<>(pieces + 1);
        for (int i = 0; i <= pieces; i++) pts.add(pull(cam, a.lerp(b, (double) i / pieces)));
        f.line(pts, color, width);
    }

    private static Vec3 pull(Vec3 cam, Vec3 p) {
        double d = cam.distanceTo(p);
        return d <= DRAW_RANGE ? p : cam.lerp(p, DRAW_RANGE / d);
    }

    /** Far labels are pulled in too and scaled up so they stay readable. */
    private static void label(WorldRender.Frame f, String text, Vec3 p, float scale, int argb) {
        Vec3 at = pull(f.cameraPos(), p);
        float grow = (float) Math.max(1, f.cameraPos().distanceTo(at) / 12);
        f.label(text, at, scale * grow, argb);
    }
}
