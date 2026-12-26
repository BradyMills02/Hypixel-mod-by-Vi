package vi.modid.kuudra;

import java.util.Arrays;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Follows one Kuudra run from chat lines, the sidebar and the player's height. No Minecraft classes, so it can be
 * tested on its own. The wording is what IQ Addons (github.com/pehenrii/IQ) looks for; none of it is confirmed in
 * game with this mod, so the Debug Log setting records the lines that did not match.
 */
public final class KuudraLogic {
    public static final int SUPPLIES = 0, BUILD = 1, EATEN = 2, STUN = 3, DPS = 4, SKIP = 5, BOSS = 6;
    public static final String[] PHASES = {"Supplies", "Build", "Eaten", "Stun", "DPS", "Skip", "Boss"};
    private static final String[] GOALS = {
            "Collect 6 supplies",
            "Build the Ballista",
            "Wait for a player to get eaten",
            "Destroy a pod inside Kuudra",
            "Damage Kuudra",
            "Keep damaging Kuudra",
            "Finish Kuudra off"};
    private static final String[] TIERS = {"?", "Basic", "Hot", "Burning", "Fiery", "Infernal"};

    /** A blank or different sidebar for less than this is not leaving. */
    static final long LEAVE_MS = 5_000;
    private static final long BOSS_MS = 1_500;
    private long lowSince;
    static final long REMIND_MS = 20_000;

    private static final String ELLE = "[NPC] Elle: ";
    private static final Pattern TIER = Pattern.compile("\\(T([1-5])\\)");
    private static final Pattern SUPPLY = Pattern.compile("(.+?) recovered.*?\\(([0-6])/6\\)");

    public enum Outcome { COMPLETED, FAILED, LEFT }

    /**
     * One finished run. ms is 0 if the start was not seen. phaseMs holds only the parts whose start and end were
     * both seen (0 for the others), so they are safe to use as best times.
     */
    public record Result(String tier, long ms, Outcome outcome, long[] phaseMs) {}

    private final Consumer<Result> onEnd;

    private boolean active, ended, startSeen;
    private int phase = -1, supplies;
    private final long[] start = new long[PHASES.length];
    private long endAt;
    private long lastHollowAt, remindAt;
    private int hollowTier, runTier;
    private Result last;

    public KuudraLogic(Consumer<Result> onEnd) { this.onEnd = onEnd; }

    // ---- reading the game's text ----

    /** True for Kuudra's Hollow on a sidebar line (either apostrophe). */
    public static boolean isHollowLine(String line) {
        return line.replace('’', '\'').contains("Kuudra's Hollow");
    }

    /** 1 to 5 from "(T3)", 0 if the line has no tier. */
    public static int tierOf(String line) {
        Matcher m = TIER.matcher(line);
        return m.find() ? m.group(1).charAt(0) - '0' : 0;
    }

    /** Anything a player typed looks like "Name: text". NPC lines are the exception. */
    public static boolean isPlayerChat(String line) {
        return line.indexOf(": ") > 0 && !line.startsWith("[NPC] ");
    }

    private static boolean elle(String line, String words) { return line.startsWith(ELLE + words); }

    private static boolean chestLine(String line) {
        return line.contains("PAID CHEST REWARDS") || line.contains("FREE CHEST REWARDS");
    }

    /** True if this line could change the run, so the sidebar should be read again first. */
    public static boolean isTrigger(String raw) {
        String line = clean(raw);
        if (isPlayerChat(line)) return false;
        return line.startsWith(ELLE) || line.equals("KUUDRA DOWN!") || line.equals("DEFEAT")
                || line.contains("has been eaten by Kuudra!") || line.contains("destroyed one of Kuudra's pods!")
                || line.contains("/6)") || line.contains("Sending to server") || line.contains("Starting in 4 seconds...")
                || chestLine(line);
    }

    private static String clean(String line) { return line.replace('’', '\'').trim(); }

    /** One chat line without colour codes. Returns true if it meant something to the run. */
    public boolean chat(String raw, long now) {
        String line = clean(raw);
        if (line.isEmpty() || isPlayerChat(line)) return false;

        if (line.contains("Sending to server") || line.contains("Starting in 4 seconds...")) {
            newInstance(now);
            return true;
        }
        if (!inHollow(now)) return false;

        if (chestLine(line)) {
            remindAt = 0;
            return true;
        }
        if (line.equals("KUUDRA DOWN!")) return finish(Outcome.COMPLETED, now);
        if (line.equals("DEFEAT")) return finish(Outcome.FAILED, now);
        if (elle(line, "Okay adventurers, I will go and fish up Kuudra!")) return enter(SUPPLIES, now);
        if (elle(line, "OMG! Great work collecting my supplies!")) return enter(BUILD, now);
        if (elle(line, "Phew! The Ballista is finally ready! It should be strong enough to tank Kuudra's blows now!"))
            return enter(EATEN, now);
        if (elle(line, "POW! SURELY THAT'S IT! I don't think he has any more in him!")) return enter(SKIP, now);
        // these two repeat during a run, so they never start one for someone who joined late
        if (line.contains("has been eaten by Kuudra!") && !line.contains("Elle"))
            return active && phase == EATEN && enter(STUN, now);
        if (line.contains("destroyed one of Kuudra's pods!")) return active && enter(DPS, now);
        if (active && phase == SUPPLIES && line.contains("/6)")) {
            Matcher m = SUPPLY.matcher(line);
            if (m.find()) {
                supplies = Math.max(supplies, m.group(2).charAt(0) - '0');
                return true;
            }
        }
        return false;
    }

    /** Phases only move forward; lower tiers may skip some. */
    private boolean enter(int next, long now) {
        if (!active) {
            // after a run has ended, only a fresh Supplies line starts another one
            if (ended && next != SUPPLIES) return false;
            clearRun();
            active = true;
            ended = false;
            startSeen = next == SUPPLIES;
            runTier = hollowTier;
        } else if (next <= phase) {
            return false;
        }
        phase = next;
        start[next] = now;
        return true;
    }

    private boolean finish(Outcome outcome, long now) {
        if (!active) {
            if (ended || outcome == Outcome.LEFT) return false;
            clearRun(); // joined so late that no phase was seen: the result still counts
            runTier = hollowTier;
        }
        if (runTier == 0) runTier = hollowTier;
        endAt = now;
        long ms = startSeen ? Math.max(1, now - start[SUPPLIES]) : 0;
        long[] phases = new long[PHASES.length];
        for (int i = 0; i < PHASES.length; i++) phases[i] = counted(i, outcome, now);
        active = false;
        ended = true;
        remindAt = outcome == Outcome.COMPLETED ? now + REMIND_MS : 0;
        last = new Result(TIERS[runTier], ms, outcome, phases);
        onEnd.accept(last);
        return true;
    }

    private long counted(int i, Outcome outcome, long now) {
        if (start[i] == 0) return 0;
        long to = 0;
        if (i < BOSS && start[i + 1] > 0) to = start[i + 1];
        // only the top tier has Elle's skip line, so below it DPS runs straight into the boss
        else if (i == DPS && start[SKIP] == 0 && start[BOSS] > 0 && runTier >= 1 && runTier <= 4) to = start[BOSS];
        else if (i == phase && i >= DPS && outcome == Outcome.COMPLETED) to = now;
        return to == 0 ? 0 : Math.max(1, to - start[i]);
    }

    // ---- where you are ----

    /**
     * Call often. hollow: the sidebar shows Kuudra's Hollow right now; tier: 1 to 5 or 0; playerY: NaN if unknown.
     * Returns true once when the reward chest has not been opened 20 seconds after a finished run.
     */
    public boolean tick(boolean hollow, int tier, double playerY, long now) {
        if (hollow) {
            lastHollowAt = now;
            if (tier >= 1 && tier <= 5) {
                hollowTier = tier;
                if (active && runTier == 0) runTier = tier;
            }
            // Kuudra's last stand has no chat line: the fall below the island is the sign
            // and staying down there, so one knock or fall does not end the DPS split early
            if (!(playerY < 10)) lowSince = 0;
            else if (lowSince == 0) lowSince = now;
            if (active && (phase == DPS || phase == SKIP) && lowSince > 0 && now - lowSince >= BOSS_MS) enter(BOSS, lowSince);
        } else if (lastHollowAt > 0 && now - lastHollowAt >= LEAVE_MS) {
            newInstance(now);
        }
        if (remindAt > 0 && now >= remindAt) {
            remindAt = 0;
            return inHollow(now);
        }
        return false;
    }

    /** You changed server or left: a run still going counts as left, and the next one starts clean. */
    public void newInstance(long now) {
        if (active) finish(Outcome.LEFT, now);
        ended = false;
        lastHollowAt = 0;
        remindAt = 0;
        hollowTier = 0;
        clearRun();
    }

    private void clearRun() {
        active = false;
        startSeen = false;
        phase = -1;
        supplies = 0;
        runTier = 0;
        endAt = 0;
        Arrays.fill(start, 0);
    }

    // ---- for the panel ----

    public boolean inHollow(long now) { return lastHollowAt > 0 && now - lastHollowAt < LEAVE_MS; }
    public boolean active() { return active; }
    public boolean startSeen() { return startSeen; }
    public int phase() { return phase; }
    public int supplies() { return supplies; }
    public String tier() { return TIERS[active || endAt > 0 ? runTier : hollowTier]; }
    /** The last run that ended, or null. */
    public Result last() { return last; }
    /** True when a run is being shown: still going, or just ended and you have not left yet. */
    public boolean hasRun() { return active || (ended && phase >= 0); }

    public String goal() { return active && phase >= 0 ? GOALS[phase] : ""; }

    /** Run clock, or 0 if the start was not seen. */
    public long totalMs(long now) {
        if (!startSeen) return 0;
        return (active ? now : endAt) - start[SUPPLIES];
    }

    /** Time shown for a phase so far (0 if it was not reached). */
    public long phaseMs(int i, long now) {
        if (start[i] == 0) return 0;
        long to = active ? now : endAt;
        for (int j = i + 1; j < PHASES.length; j++) {
            if (start[j] > 0) { to = start[j]; break; }
        }
        return Math.max(1, to - start[i]);
    }

    /** "1:05.3" */
    public static String time(long ms) {
        long tenths = Math.max(0, ms) / 100;
        return tenths / 600 + ":" + (tenths / 100 % 6) + (tenths / 10 % 10) + "." + tenths % 10;
    }
}
