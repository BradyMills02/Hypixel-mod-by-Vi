package vi.modid.crystalhollows;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.Chat;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Category;
import vi.modid.core.ConfigManager;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * After the Jungle Key is handed to a Kalhuiki door guardian, marks the three jungle "cheese" spots. Each spot is
 * a block offset from the reference guardian's feet (by default the right-hand one, seen facing the door from
 * outside). They stay until you pick up the Amethyst crystal, leave the Hollows or change lobby.
 */
public class JungleCheeseFeature extends Feature implements CrystalHollowsState.Listener {
    /** Offset (x, y, z, world axes) of each waypoint from the guardian's feet block. From the old Lodestone mod. */
    private static final int[][] OFFSETS = {
            {4, 10, 65},
            {29, -32, 65},
            {29, -32, 48},
    };

    private static final String RIGHT_HAND = "Right-hand Guard";
    private static final int[] COLORS = {0xFF55FF55, 0xFF55FFFF, 0xFFFF55FF};
    private static final int REF_COLOR = 0xFFFFAA00;

    private final CrystalHollowsState state;

    // New id on purpose: configs saved with the old "Lowest X" default must pick up the new one.
    public final Setting.Bool requireKey = add(new Setting.Bool("require_key", "Need Key Hand-In First", true));
    public final Setting.Choice reference = add(new Setting.Choice("reference_guard", "Reference Guardian",
            List.of(RIGHT_HAND, "Lowest X", "Highest X", "Lowest Z", "Highest Z"), RIGHT_HAND));
    private final Setting.Bool[] on = new Setting.Bool[OFFSETS.length];
    private final Setting.Slider[][] off = new Setting.Slider[OFFSETS.length][3];
    public final Setting.Bool beam;
    public final Setting.Bool showRef;
    public final Setting.Bool debug;

    private boolean active;
    private boolean cleared; // hidden again although the key isn't needed, until a new lobby, key or Show
    private boolean neededKey; // the setting's last value
    private Vec3 rightHand; // locked for the lobby once chosen
    private int ticks;

    public JungleCheeseFeature(CrystalHollowsState state) {
        super("jungle_cheese", "Jungle Crystal Cheese",
                "Three waypoints to the jungle cheese spots after you give the Jungle Key to the guard.", Category.MINING);
        this.state = state;
        for (int i = 0; i < OFFSETS.length; i++) addSpot(i);
        beam = add(new Setting.Bool("beam", "Vertical Beam", true));
        showRef = add(new Setting.Bool("show_ref", "Mark Reference Guardian", true));
        add(new Setting.Action("test", "Show Waypoints Now (test)", "Show", () -> place(true)));
        add(new Setting.Action("clear", "Waypoints", "Clear", this::clearWaypoints));
        debug = add(new Setting.Bool("debug", "Log Guardian Chat (debug)", false));
        state.addListener(this);
        setEnabled(true);
        WorldRender.register(this::render);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private static String label(int i) { return "Jungle " + (i + 1); }

    private void addSpot(int i) {
        int[] def = OFFSETS[i];
        Setting.Group group = add(new Setting.Group("jungle" + (i + 1), label(i)));
        // The ids include the built-in offset, so an edit to OFFSETS takes effect even though settings are saved.
        String id = "jungle" + (i + 1) + "_" + def[0] + "_" + def[1] + "_" + def[2];
        on[i] = inGroup(new Setting.Bool(id + "_on", "Show This Waypoint", true), group);
        String[] axis = {"x", "y", "z"};
        for (int a = 0; a < 3; a++) {
            off[i][a] = inGroup(new Setting.Slider(id + "_" + axis[a], "Offset " + axis[a].toUpperCase(Locale.ROOT),
                    def[a], -128, 128, 1), group);
        }
        inGroup(new Setting.Action(id + "_calibrate", "Save My Position As This Spot", "Calibrate",
                () -> calibrate(i)), group);
    }

    private <S extends Setting<?>> S inGroup(S setting, Setting.Group group) {
        setting.setGroup(group);
        return add(setting);
    }

    private void tick(Minecraft mc) {
        if (requireKey.get() != neededKey) { neededKey = !neededKey; cleared = false; } // switching it off shows them
        if (mc.player == null) { active = false; return; }
        if (++ticks % 5 != 0) return;
        if (!state.inCrystalHollows()) { // left the Hollows
            active = false;
            return;
        }
        if (rightHand != null || !isEnabled() || !state.lobbyReady()) return;
        // Lock in the right-hand guard as soon as the player has a clear view of the door from outside.
        Vec3 p = mc.player.position(), look = mc.player.getLookAngle();
        Vec3[] pair = guardPair(p);
        if (pair == null || Math.abs(p.y - pair[0].y) > 8) return;
        if (RightHand.goodSample(pair[0].x, pair[0].z, pair[1].x, pair[1].z, p.x, p.z, look.x, look.z)) lock(pair, p);
    }

    private void lock(Vec3[] pair, Vec3 p) {
        int i = RightHand.pick(pair[0].x, pair[0].z, pair[1].x, pair[1].z, p.x, p.z);
        if (i < 0) return;
        rightHand = pair[i];
        if (debug.get()) {
            SkyHubClient.LOGGER.info("[jungle cheese] right-hand guard {} (other {}, player {})", pair[i], pair[1 - i], p);
        }
    }

    /** The two guardians nearest the player that stand close enough to each other to flank one door. */
    private Vec3[] guardPair(Vec3 player) {
        List<Vec3> g = new ArrayList<>(state.guardians());
        g.sort(Comparator.comparingDouble(player::distanceToSqr));
        for (int i = 1; i < g.size(); i++) {
            if (g.get(0).distanceTo(g.get(i)) <= 16) return new Vec3[] {g.get(0), g.get(i)};
        }
        return null;
    }

    private Vec3 pickReference() {
        if (RIGHT_HAND.equals(reference.get())) {
            Minecraft mc = Minecraft.getInstance();
            // Not locked yet: only trust the current view when standing right by the guards.
            if (rightHand == null && mc.player != null && state.nearGuardian(mc.player.position())) {
                Vec3[] pair = guardPair(mc.player.position());
                if (pair != null) lock(pair, mc.player.position());
            }
            // The guard's NPC body can load after its name tag, so take the newest height for the locked guard.
            if (rightHand != null) rightHand = latest(rightHand);
            return rightHand;
        }
        Comparator<Vec3> cmp = switch (reference.get()) {
            case "Highest X" -> Comparator.comparingDouble((Vec3 v) -> -v.x);
            case "Lowest Z" -> Comparator.comparingDouble((Vec3 v) -> v.z);
            case "Highest Z" -> Comparator.comparingDouble((Vec3 v) -> -v.z);
            default -> Comparator.comparingDouble((Vec3 v) -> v.x);
        };
        return state.guardians().stream().min(cmp).orElse(null);
    }

    private Vec3 latest(Vec3 locked) {
        for (Vec3 g : state.guardians()) {
            if (Math.hypot(g.x - locked.x, g.z - locked.z) < 1.5) return g;
        }
        return locked;
    }

    private static String noReference() {
        return "§cDoor guard not picked yet. Stand a few blocks outside the Jungle Temple door and face it.";
    }

    /** The guardian's feet block. */
    private static int[] block(Vec3 v) {
        return new int[] {(int) Math.floor(v.x), (int) Math.floor(v.y + 0.01), (int) Math.floor(v.z)};
    }

    private int[] spot(Vec3 ref, int i) {
        int[] b = block(ref);
        for (int a = 0; a < 3; a++) b[a] += off[i][a].get().intValue();
        return b;
    }

    private void place(boolean manual) {
        active = true; // if the guard is not picked yet, the waypoints appear once it is
        cleared = false;
        Vec3 ref = pickReference();
        if (ref == null) {
            Chat.say(noReference());
            return;
        }
        if (debug.get()) SkyHubClient.LOGGER.info("[jungle cheese] placing from guard {}", ref);
        for (int i = 0; i < OFFSETS.length; i++) {
            if (!on[i].get()) continue;
            int[] t = spot(ref, i);
            if (debug.get()) SkyHubClient.LOGGER.info("[jungle cheese] {} at {}, {}, {}", label(i), t[0], t[1], t[2]);
            Chat.say(String.format(Locale.ROOT, "%s waypoint set at %d, %d, %d%s", label(i), t[0], t[1], t[2],
                    manual ? " (test)" : ""));
        }
    }

    private void calibrate(int i) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 r = pickReference();
        if (mc.player == null || r == null) {
            Chat.say(noReference());
            return;
        }
        int[] guard = block(r), me = block(mc.player.position());
        for (int a = 0; a < 3; a++) {
            if (Math.abs(me[a] - guard[a]) > 128) {
                Chat.say("§cToo far from the reference guard (more than 128 blocks). Nothing saved.");
                return;
            }
        }
        for (int a = 0; a < 3; a++) off[i][a].set((double) (me[a] - guard[a]));
        on[i].set(true);
        Chat.say(String.format(Locale.ROOT, "%s saved: offset %d, %d, %d from the reference guard.", label(i),
                me[0] - guard[0], me[1] - guard[1], me[2] - guard[2]));
    }

    private void clearWaypoints() { active = false; cleared = true; }

    private boolean showing() { return isEnabled() && (active || !requireKey.get() && !cleared); }

    /** Testing switch: with the key requirement off, the waypoints show as soon as the door guard is picked. */
    public void toggleRequireKey() {
        requireKey.toggle();
        cleared = false;
        ConfigManager.save();
        if (requireKey.get()) {
            Chat.say("Jungle waypoints need the key hand-in again.");
            return;
        }
        Chat.say("Jungle waypoints now show without the key. Stand outside the Jungle Temple door and face it.");
        if (!isEnabled()) Chat.say("§cJungle Crystal Cheese is switched off, turn it on to see them.");
    }

    @Override public void onKeyHandedIn() {
        if (isEnabled() && !active) place(false); // chat line and inventory can both report the hand-in
    }

    @Override public void onCrystalCollected(String crystal, Vec3 pos) {
        if (!"Amethyst".equals(crystal)) return;
        boolean onScreen = showing() && pickReference() != null;
        clearWaypoints();
        if (onScreen) Chat.say("Amethyst collected, jungle cheese waypoints cleared.");
    }

    @Override public void onLobbyChange() { active = false; cleared = false; rightHand = null; }

    private void render(WorldRender.Frame f) {
        if (!showing() || !state.inCrystalHollows() || !state.lobbyReady()) return;
        Vec3 ref = pickReference();
        if (ref == null) return;
        Vec3 cam = f.cameraPos();
        for (int i = 0; i < OFFSETS.length; i++) {
            if (!on[i].get()) continue;
            int[] t = spot(ref, i);
            f.blockBox(t[0], t[1], t[2], COLORS[i], 3f);
            if (beam.get()) f.beam(t[0], t[1], t[2], 40, COLORS[i], 2f);
            double dist = cam.distanceTo(new Vec3(t[0] + 0.5, t[1] + 0.5, t[2] + 0.5));
            f.label(String.format(Locale.ROOT, "%s  %dm", label(i), Math.round(dist)),
                    new Vec3(t[0] + 0.5, t[1] + 1.8, t[2] + 0.5), 1.2f, COLORS[i]);
        }
        if (showRef.get()) f.label("Reference guard", ref.add(0, 2.6, 0), 0.9f, REF_COLOR);
    }
}
