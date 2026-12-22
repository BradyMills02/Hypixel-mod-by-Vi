package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.Chat;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Remembers where you picked up each crystal in this lobby. From the second one on, draws lines between
 * the known spots (the shortest route by default) so later runs in the same lobby can follow a faster path.
 */
public class CrystalPathFeature extends Feature implements CrystalHollowsState.Listener {
    private static final int LINE = 0xFF4FC3F7;
    private static final Vec3 NUCLEUS = new Vec3(513.5, 110, 513.5);

    private final CrystalHollowsState state;
    /** Lines are drawn no further than this from the camera (same place on screen, see drawLine). */
    private static final double DRAW_RANGE = 32;
    private static final long TEST_MILLIS = 30_000;

    private List<String> route; // cached best order of crystal names
    private String routeKey = "";
    private Map<String, Vec3> testSpots;
    private long testUntil;

    public final Setting.Choice mode = add(new Setting.Choice("mode", "Line Mode",
            List.of("Best Route", "All Pairs"), "Best Route"));
    public final Setting.Bool nucleus = add(new Setting.Bool("nucleus", "Route Starts/Ends At Nucleus", true));
    public final Setting.Bool markers = add(new Setting.Bool("markers", "Show Crystals Found So Far", true));
    public final Setting.Slider width = add(new Setting.Slider("width", "Line Width", 3, 1, 8, 1));
    public final Setting.Action reset = add(new Setting.Action("reset", "Remembered Crystals", "Forget", this::forget));
    public final Setting.Action test = add(new Setting.Action("test", "Draw Sample Lines For 30 Seconds", "Test", this::startTest));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Crystal Chat (debug)", false));

    public CrystalPathFeature(CrystalHollowsState state) {
        super("crystal_path", "Crystal Path Lines",
                "Draws lines between the crystals you've found in this lobby to plan faster runs.", Category.MINING);
        this.state = state;
        state.addListener(this);
        setEnabled(true);
        WorldRender.register(this::render);
    }

    private void forget() {
        state.forgetCrystals();
        testSpots = null;
        Chat.say("Crystal positions forgotten for this lobby.");
    }

    /** Fake crystal spots around the player, some close, some far and some behind, to check the drawing. */
    private void startTest() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Vec3 p = mc.player.position();
        testSpots = new LinkedHashMap<>();
        testSpots.put("Jade", p.add(12, 1, 6));
        testSpots.put("Amber", p.add(-60, 8, 40));
        testSpots.put("Sapphire", p.add(180, -10, -30));
        testSpots.put("Topaz", p.add(-20, 4, -250));
        testSpots.put("Amethyst", p.add(3, 20, -15));
        testUntil = System.currentTimeMillis() + TEST_MILLIS;
        Chat.say(isEnabled() ? "Sample crystal lines shown for 30 seconds. Close the menu and look around."
                : "Turn Crystal Path Lines on first to see the sample lines.");
    }

    @Override public void onKeyHandedIn() {}

    @Override public void onCrystalCollected(String crystal, Vec3 pos) {
        // Only announce the find that was actually stored (the first one in this lobby).
        if (isEnabled() && state.crystalPositions().get(crystal) == pos) {
            Chat.say(String.format(Locale.ROOT, "Recorded %s crystal spot (%d/%d).", crystal,
                    state.crystalPositions().size(), CrystalHollowsState.CRYSTALS.length));
        }
    }

    @Override public void onLobbyChange() { testSpots = null; }

    private static int colorOf(String crystal) {
        return switch (crystal) {
            case "Amethyst" -> 0xFFC77DFF;
            case "Jade" -> 0xFF55FF55;
            case "Amber" -> 0xFFFFAA00;
            case "Sapphire" -> 0xFF5599FF;
            default -> 0xFFFFFF55; // Topaz
        };
    }

    /** Brute-forces all 120 visiting orders (5 crystals) and returns the shortest. */
    private List<String> computeRoute(Map<String, Vec3> pos) {
        List<String> names = new ArrayList<>(pos.keySet());
        List<String> best = null;
        double bestLen = Double.MAX_VALUE;
        for (List<String> perm : permutations(names)) {
            double len = 0;
            Vec3 prev = nucleus.get() ? NUCLEUS : null;
            for (String n : perm) {
                Vec3 p = pos.get(n);
                if (prev != null) len += prev.distanceTo(p);
                prev = p;
            }
            if (nucleus.get() && prev != null) len += prev.distanceTo(NUCLEUS);
            if (len < bestLen) { bestLen = len; best = perm; }
        }
        return best;
    }

    private static List<List<String>> permutations(List<String> items) {
        if (items.size() <= 1) return List.of(new ArrayList<>(items));
        List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            List<String> rest = new ArrayList<>(items);
            String head = rest.remove(i);
            for (List<String> tail : permutations(rest)) {
                List<String> p = new ArrayList<>();
                p.add(head);
                p.addAll(tail);
                out.add(p);
            }
        }
        return out;
    }

    private void render(WorldRender.Frame f) {
        if (!isEnabled()) return;
        if (testSpots != null && System.currentTimeMillis() < testUntil) {
            draw(f, testSpots, true);
            return;
        }
        if (!state.inCrystalHollows()) return;
        Map<String, Vec3> pos = state.crystalPositions();
        draw(f, pos, markers.get() || pos.size() == CrystalHollowsState.CRYSTALS.length);
    }

    private void draw(WorldRender.Frame f, Map<String, Vec3> pos, boolean showMarkers) {
        if (pos.isEmpty()) return;
        if (showMarkers) {
            for (var e : pos.entrySet()) {
                Vec3 p = e.getValue();
                label(f, e.getKey() + " " + Math.round(f.cameraPos().distanceTo(p)) + "m",
                        p.add(0, 1.2, 0), 1.0f, colorOf(e.getKey()));
                f.blockBox((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z), colorOf(e.getKey()), 2f);
            }
        }
        if (pos.size() < 2) return;

        float w = width.get().floatValue();
        if ("All Pairs".equals(mode.get())) {
            List<Vec3> pts = new ArrayList<>(pos.values());
            for (int i = 0; i < pts.size(); i++)
                for (int j = i + 1; j < pts.size(); j++) drawLine(f, pts.get(i), pts.get(j), w);
            return;
        }
        String key = nucleus.get() + " " + pos;
        if (!key.equals(routeKey)) { route = computeRoute(pos); routeKey = key; }
        List<Vec3> path = new ArrayList<>();
        if (nucleus.get()) path.add(NUCLEUS);
        int order = 1;
        for (String n : route) {
            Vec3 p = pos.get(n);
            path.add(p);
            label(f, "#" + order++, p.add(0, 2.4, 0), 1.2f, 0xFFFFFFFF);
        }
        if (nucleus.get()) path.add(NUCLEUS);
        for (int i = 0; i + 1 < path.size(); i++) drawLine(f, path.get(i), path.get(i + 1), w);
    }

    /**
     * Long lines are cut into short pieces and each point is pulled in towards the camera. Seen through walls this
     * lands on the same pixels, but avoids the line shader's fog, the far clip plane and the twisting it does when
     * one end of a long piece is behind the camera.
     */
    private static void drawLine(WorldRender.Frame f, Vec3 a, Vec3 b, float width) {
        Vec3 cam = f.cameraPos();
        int pieces = Math.max(1, (int) Math.ceil(a.distanceTo(b) / 4));
        List<Vec3> pts = new ArrayList<>(pieces + 1);
        for (int i = 0; i <= pieces; i++) pts.add(pull(cam, a.lerp(b, (double) i / pieces)));
        f.line(pts, LINE, width);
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
