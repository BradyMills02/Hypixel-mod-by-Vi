package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Features;
import vi.modid.core.Setting;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.render.WorldRender;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small map of the Crystal Hollows: the coloured areas, an arrow for you and a dot for every place known in this
 * lobby (see {@link HollowsPlaces}). It only shows places somebody has found, nothing is searched for.
 */
public class HollowsMapFeature extends Feature {
    private static final int SIZE = 110, BACK = 0xB0101014, EDGE = 0xFF2A2A30;
    private static final float NAME_SCALE = 0.5f;

    public final Setting.Bool names = add(new Setting.Bool("names", "Show Place Names On The Map", true));
    public final Setting.Bool hideDone = add(new Setting.Bool("hide_done", "Fade Places You Have The Crystal From", true));
    public final Setting.Bool world = add(new Setting.Bool("world", "Also Show Places In The World", false));
    public final Setting.Bool chatPlaces = add(new Setting.Bool("chat_places", "Use Coordinates Players Share In Chat", true));
    public final Setting.Group layout = add(new Setting.Group("layout", "Map Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Map X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Map Y (%)", 0, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Map Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Found Places (debug)", false));

    private final HollowsPlaces places;

    public HollowsMapFeature(HollowsPlaces places) {
        super("hollows_map", "Crystal Hollows Map",
                "A small map with the areas, you, and every place found in this lobby. Also uses what Skyblocker knows, if you have it.",
                Category.MINING);
        this.places = places;
        setEnabled(true);
        WorldRender.register(this::render);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    void install() {
        HudManager.register(new HudWidget("Crystal Hollows Map", x, y, scale,
                () -> isEnabled() && Features.CH_STATE.inCrystalHollows(), this::content)
                .where(HudWidget.Where.MINING).when(HudWidget.When.ALWAYS));
    }

    /** What the route has seen for itself is better than the shared list, so it goes on top. */
    private Map<String, Vec3> known() {
        Map<String, Vec3> out = new LinkedHashMap<>(places.positions());
        out.putAll(Features.CRYSTAL_PATH.knownStops());
        return out;
    }

    private static Map<String, Vec3> sample() {
        Map<String, Vec3> m = new LinkedHashMap<>();
        m.put(HollowsText.TEMPLE, new Vec3(300, 100, 330));
        m.put(HollowsText.DIVAN, new Vec3(690, 100, 280));
        m.put(HollowsText.KING, new Vec3(380, 100, 660));
        m.put(HollowsText.CITY, new Vec3(700, 100, 720));
        return m;
    }

    private HudWidget.Content content(boolean preview) {
        var player = Minecraft.getInstance().player;
        boolean live = Features.CH_STATE.inCrystalHollows() && player != null;
        if (!live && !preview) return null;
        Map<String, Vec3> shown = live ? known() : sample();
        Vec3 me = live ? player.position() : new Vec3(560, 100, 480);
        float yaw = live ? player.getYRot() : 150;
        return new HudWidget.Content() {
            public int width() { return SIZE; }
            public int height() { return SIZE; }
            public void draw(GuiGraphicsExtractor g) { HollowsMapFeature.this.draw(g, shown, me, yaw); }
        };
    }

    private static int map(double v) {
        double t = (v - HollowsZone.MIN) / (HollowsZone.MAX - HollowsZone.MIN);
        return (int) Math.round(Math.max(0, Math.min(1, t)) * (SIZE - 2)) + 1;
    }

    private void draw(GuiGraphicsExtractor g, Map<String, Vec3> shown, Vec3 me, float yaw) {
        Font font = Minecraft.getInstance().font;
        int mid = map(HollowsZone.MIDDLE), end = SIZE - 1;
        boolean deep = me.y < HollowsZone.HEAT;
        g.fill(0, 0, SIZE, SIZE, EDGE);
        g.fill(1, 1, end, end, BACK | 0xFF000000);
        area(g, HollowsZone.JUNGLE, 1, 1, mid, mid, deep);
        area(g, HollowsZone.MITHRIL, mid, 1, end, mid, deep);
        area(g, HollowsZone.GOBLIN, 1, mid, mid, end, deep);
        area(g, HollowsZone.PRECURSOR, mid, mid, end, end, deep);
        if (!deep) {
            int x0 = map(HollowsZone.CORE_X0), z0 = map(HollowsZone.CORE_Z0), x1 = map(HollowsZone.CORE_X1), z1 = map(HollowsZone.CORE_Z1);
            g.fill(x0, z0, x1, z1, EDGE);
            g.fill(x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0xFF8A8A94);
        }
        List<float[]> taken = new ArrayList<>(); // where names are already written
        shown.forEach((name, pos) -> {
            HollowsText.Place place = HollowsText.PLACES.get(name);
            if (place == null) return;
            int alpha = hideDone.get() && done(name, pos) ? 0x55000000 : 0xFF000000;
            int px = map(pos.x), pz = map(pos.z), color = place.color() & 0xFFFFFF | alpha;
            g.fill(px - 2, pz - 2, px + 3, pz + 3, alpha);
            g.fill(px - 1, pz - 1, px + 2, pz + 2, color);
            if (!names.get()) return;
            float w = font.width(place.label()) * NAME_SCALE;
            float tx = Math.max(2, Math.min(SIZE - 2 - w, px + 0.5f - w / 2));
            float ty = pz + 9 > SIZE || clash(taken, tx, pz + 4, w) ? pz - 7 : pz + 4;
            if (ty < 1 || clash(taken, tx, ty, w)) return; // no room, the dot alone has to do
            taken.add(new float[]{tx, ty, w});
            g.pose().pushMatrix();
            g.pose().translate(tx, ty);
            g.pose().scale(NAME_SCALE, NAME_SCALE);
            g.text(font, place.label(), 0, 0, color);
            g.pose().popMatrix();
        });
        // the arrow points up when it is not turned, and the top of the map is north
        g.pose().pushMatrix();
        g.pose().translate(map(me.x) + 0.5f, map(me.z) + 0.5f);
        g.pose().rotate((float) Math.toRadians(yaw + 180));
        arrow(g, 5, 0xFF000000);
        arrow(g, 4, 0xFFFFFFFF);
        g.pose().popMatrix();
    }

    private static boolean clash(List<float[]> taken, float x, float y, float w) {
        for (float[] t : taken) if (x < t[0] + t[2] && t[0] < x + w && Math.abs(y - t[1]) < 5) return true;
        return false;
    }

    private static void area(GuiGraphicsExtractor g, HollowsZone zone, int x0, int y0, int x1, int y1, boolean deep) {
        int alpha = deep ? 0x30000000 : 0x60000000; // in the Magma Fields all four are below ground level
        g.fill(x0, y0, x1, y1, zone.color & 0xFFFFFF | alpha);
        if (deep) g.fill(x0, y0, x1, y1, HollowsZone.MAGMA.color & 0xFFFFFF | 0x40000000);
    }

    private static void arrow(GuiGraphicsExtractor g, int size, int color) {
        for (int i = 0; i < size; i++) {
            int half = i / 2;
            g.fill(-half - (size > 4 ? 1 : 0), i - size / 2 - 1, half + (size > 4 ? 2 : 1), i - size / 2, color);
        }
    }

    private boolean done(String name, Vec3 pos) {
        String crystal = switch (name) {
            case HollowsText.TEMPLE, HollowsText.ODAWA, HollowsText.KEY_GUARDIAN -> "Amethyst";
            case HollowsText.DIVAN -> "Jade";
            case HollowsText.CITY -> "Sapphire";
            case HollowsText.KHAZAD -> "Topaz";
            default -> name.equals(HollowsText.KING) || name.equals(HollowsText.QUEEN) ? "Amber" : null;
        };
        return places.holds(crystal);
    }

    private void render(WorldRender.Frame f) {
        if (!isEnabled() || !world.get() || !places.ready()) return;
        known().forEach((name, pos) -> {
            HollowsText.Place place = HollowsText.PLACES.get(name);
            if (place != null && !(hideDone.get() && done(name, pos))) HollowsClient.farLabel(f, name, pos.add(0, 2, 0), place.color());
        });
    }
}
