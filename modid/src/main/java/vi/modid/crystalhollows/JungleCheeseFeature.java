package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.Chat;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * After the Jungle Key leaves your inventory (handed to the Kalhuiki door guardian), marks the
 * Jungle crystal "cheese" spot. The spot is the reference guardian's position plus an offset, and it
 * stays until you pick up the Amethyst crystal (or the lobby changes).
 */
public class JungleCheeseFeature extends Feature implements CrystalHollowsState.Listener {
    private static final int COLOR = 0xFF55FF55, REF_COLOR = 0xFFFFAA00;

    private final CrystalHollowsState state;

    public final Setting.Choice reference = add(new Setting.Choice("reference", "Reference Guardian",
            List.of("Lowest X", "Highest X", "Lowest Z", "Highest Z"), "Lowest X"));
    public final Setting.Slider offX = add(new Setting.Slider("off_x", "Offset X", 61, -128, 128, 1));
    public final Setting.Slider offY = add(new Setting.Slider("off_y", "Offset Y", -44, -128, 128, 1));
    public final Setting.Slider offZ = add(new Setting.Slider("off_z", "Offset Z", 18, -128, 128, 1));
    public final Setting.Bool beam = add(new Setting.Bool("beam", "Vertical Beam", true));
    public final Setting.Bool showRef = add(new Setting.Bool("show_ref", "Mark Reference Guardian", true));
    public final Setting.Action calibrate = add(new Setting.Action("calibrate", "Save My Position As Cheese Spot", "Calibrate", this::calibrate));
    public final Setting.Action test = add(new Setting.Action("test", "Show Waypoint Now (test)", "Show", () -> place(true)));
    public final Setting.Action clear = add(new Setting.Action("clear", "Waypoint", "Clear", this::clearWaypoint));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Guardian Chat (debug)", false));

    private Vec3 target, ref;

    public JungleCheeseFeature(CrystalHollowsState state) {
        super("jungle_cheese", "Jungle Crystal Cheese",
                "Waypoint to the jungle cheese spot after you give the Jungle Key to the guard.", Category.MINING);
        this.state = state;
        state.addListener(this);
        setEnabled(true);
        WorldRender.register(this::render);
    }

    public Vec3 target() { return target; }

    private Vec3 pickReference() {
        List<Vec3> g = state.guardians();
        if (g.isEmpty()) return null;
        Comparator<Vec3> cmp = switch (reference.get()) {
            case "Highest X" -> Comparator.comparingDouble((Vec3 v) -> -v.x);
            case "Lowest Z" -> Comparator.comparingDouble((Vec3 v) -> v.z);
            case "Highest Z" -> Comparator.comparingDouble((Vec3 v) -> -v.z);
            default -> Comparator.comparingDouble((Vec3 v) -> v.x);
        };
        return g.stream().min(cmp).orElse(null);
    }

    private void place(boolean manual) {
        Vec3 r = pickReference();
        if (r == null) {
            Chat.say("§cNo Kalhuiki Door Guardian seen yet in this lobby - walk near the guards first.");
            return;
        }
        ref = r;
        target = r.add(offX.get(), offY.get(), offZ.get());
        Chat.say(String.format(Locale.ROOT, "Jungle cheese waypoint set at %d, %d, %d%s",
                (int) Math.floor(target.x), (int) Math.floor(target.y), (int) Math.floor(target.z),
                manual ? " (test)" : ""));
    }

    private void calibrate() {
        Minecraft mc = Minecraft.getInstance();
        Vec3 r = pickReference();
        if (mc.player == null || r == null) {
            Chat.say("§cCan't calibrate: no guardian seen in this lobby yet.");
            return;
        }
        Vec3 d = mc.player.position().subtract(r);
        offX.set(Math.max(-128, Math.min(128, (double) Math.round(d.x - 0.5))));
        offY.set(Math.max(-128, Math.min(128, (double) Math.round(d.y))));
        offZ.set(Math.max(-128, Math.min(128, (double) Math.round(d.z - 0.5))));
        Chat.say(String.format(Locale.ROOT, "Cheese offset saved: %.0f, %.0f, %.0f from the reference guardian.",
                offX.get(), offY.get(), offZ.get()));
    }

    private void clearWaypoint() { target = null; ref = null; }

    @Override public void onKeyHandedIn() { if (isEnabled()) place(false); }

    @Override public void onCrystalCollected(String crystal, Vec3 pos) {
        if (target != null && "Amethyst".equals(crystal)) {
            clearWaypoint();
            Chat.say("Amethyst collected - jungle cheese waypoint cleared.");
        }
    }

    @Override public void onLobbyChange() { clearWaypoint(); }

    private void render(WorldRender.Frame f) {
        if (!isEnabled() || target == null || !state.inCrystalHollows()) return;
        int bx = (int) Math.floor(target.x), by = (int) Math.floor(target.y), bz = (int) Math.floor(target.z);
        f.blockBox(bx, by, bz, COLOR, 3f);
        if (beam.get()) f.beam(bx, by, bz, 40, COLOR, 2f);
        Vec3 cam = f.cameraPos();
        double dist = cam.distanceTo(new Vec3(bx + 0.5, by + 0.5, bz + 0.5));
        f.label(String.format(Locale.ROOT, "Jungle Cheese  %dm", Math.round(dist)),
                new Vec3(bx + 0.5, by + 1.8, bz + 0.5), 1.2f, COLOR);
        if (showRef.get() && ref != null) {
            f.label("Reference guard", ref.add(0, 2.6, 0), 0.9f, REF_COLOR);
        }
    }
}
