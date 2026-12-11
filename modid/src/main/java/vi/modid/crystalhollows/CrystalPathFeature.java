package vi.modid.crystalhollows;

import net.minecraft.world.phys.Vec3;
import vi.modid.client.Chat;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Remembers where you picked up each crystal in this lobby. Once you have one of each, draws lines
 * between them (the shortest route by default) so later runs in the same lobby can follow a faster path.
 */
public class CrystalPathFeature extends Feature implements CrystalHollowsState.Listener {
    private static final int LINE = 0xFF4FC3F7;
    private static final Vec3 NUCLEUS = new Vec3(513.5, 110, 513.5);

    private final CrystalHollowsState state;
    private List<String> route; // cached best order of crystal names; null = recompute

    public final Setting.Choice mode = add(new Setting.Choice("mode", "Line Mode",
            List.of("Best Route", "All Pairs"), "Best Route"));
    public final Setting.Bool nucleus = add(new Setting.Bool("nucleus", "Route Starts/Ends At Nucleus", true));
    public final Setting.Bool markers = add(new Setting.Bool("markers", "Show Crystals Found So Far", true));
    public final Setting.Slider width = add(new Setting.Slider("width", "Line Width", 3, 1, 8, 1));
    public final Setting.Action reset = add(new Setting.Action("reset", "Remembered Crystals", "Forget", this::forget));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Crystal Chat (debug)", false));

    public CrystalPathFeature(CrystalHollowsState state) {
        super("crystal_path", "Crystal Path Lines",
                "Draws lines between the crystals you've collected in this lobby to plan faster runs.", Category.MINING);
        this.state = state;
        state.addListener(this);
        setEnabled(true);
        WorldRender.register(this::render);
    }

    private void forget() {
        state.forgetCrystals();
        route = null;
        Chat.say("Crystal positions forgotten for this lobby.");
    }

    @Override public void onKeyHandedIn() {}

    @Override public void onCrystalCollected(String crystal, Vec3 pos) {
        route = null;
        if (isEnabled()) {
            Chat.say(String.format(Locale.ROOT, "Recorded %s crystal spot (%d/%d).", crystal,
                    state.crystalPositions().size(), CrystalHollowsState.CRYSTALS.length));
        }
    }

    @Override public void onLobbyChange() { route = null; }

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
        if (!isEnabled() || !state.inCrystalHollows()) return;
        Map<String, Vec3> pos = state.crystalPositions();
        if (pos.isEmpty()) return;

        boolean all = state.allCrystalsKnown();
        if (markers.get() || all) {
            for (var e : pos.entrySet()) {
                Vec3 p = e.getValue();
                f.label(e.getKey() + " " + Math.round(f.cameraPos().distanceTo(p)) + "m",
                        p.add(0, 1.2, 0), 1.0f, colorOf(e.getKey()));
                f.blockBox((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z), colorOf(e.getKey()), 2f);
            }
        }
        if (!all) return;

        float w = width.get().floatValue();
        if ("All Pairs".equals(mode.get())) {
            List<Vec3> pts = new ArrayList<>(pos.values());
            for (int i = 0; i < pts.size(); i++)
                for (int j = i + 1; j < pts.size(); j++) f.line(pts.get(i), pts.get(j), LINE, w);
            return;
        }
        if (route == null) route = computeRoute(pos);
        List<Vec3> path = new ArrayList<>();
        if (nucleus.get()) path.add(NUCLEUS);
        int order = 1;
        for (String n : route) {
            Vec3 p = pos.get(n);
            path.add(p);
            f.label("#" + order++, p.add(0, 2.4, 0), 1.2f, 0xFFFFFFFF);
        }
        if (nucleus.get()) path.add(NUCLEUS);
        f.line(path, LINE, w);
    }
}
