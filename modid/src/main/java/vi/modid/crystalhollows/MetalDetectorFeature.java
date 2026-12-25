package vi.modid.crystalhollows;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import vi.modid.alerts.Alerts;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.Text;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Metal detector helper for the Mines of Divan. The treasure is always under one of 39 known spots, and the detector
 * shows how far away it is. Stand still in one to three places and only one spot fits. It never digs or moves you.
 * The list of spots is from SkyHanni's data (MIT, see assets/modbyvi/mining/SKYHANNI_REPO_LICENSE.txt).
 */
public class MetalDetectorFeature extends Feature implements CrystalHollowsState.Listener {
    private static final int COLOR = 0xFF55FFFF, MAYBE = 0xFFFFD54F;
    private static final long DETECTOR_MS = 3_000;
    private static final int MAX_BOXES = 8;
    private static final Set<String> TOOLS = Set.of("DWARVEN_LAPIS_SWORD", "DWARVEN_EMERALD_HAMMER",
            "DWARVEN_GOLD_HAMMER", "DWARVEN_DIAMOND_AXE");

    public final Setting.Bool line = add(new Setting.Bool("line", "Line To The Treasure", true));
    public final Setting.Bool tools = add(new Setting.Bool("tools", "Alert When You Have All Four Tools", true));
    public final Setting.Slider x = add(new Setting.Slider("x", "Hint X (%)", 50, 0, 100, 1));
    public final Setting.Slider y = add(new Setting.Slider("y", "Hint Y (%)", 65, 0, 100, 1));
    public final Setting.Slider scale = add(new Setting.Slider("scale", "Hint Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Metal Detector (debug)", false));

    private final CrystalHollowsState state;
    private final TreasureFinder finder = new TreasureFinder(load());
    private long lastReading;
    private boolean hadAllTools;
    private int ticks;

    public MetalDetectorFeature(CrystalHollowsState state) {
        super("metal_detector", "Metal Detector Helper",
                "Works out which spot in the Mines of Divan your metal detector points at. Stand still for a second in a few places.",
                Category.MINING);
        this.state = state;
        state.addListener(this);
        setEnabled(true);
        WorldRender.register(this::render);
    }

    private static List<String> load() {
        List<String> out = new ArrayList<>();
        try (Reader r = new InputStreamReader(Objects.requireNonNull(MetalDetectorFeature.class.getResourceAsStream(
                "/assets/modbyvi/mining/metal_detector_chests.json")), StandardCharsets.UTF_8)) {
            for (JsonElement e : JsonParser.parseReader(r).getAsJsonObject().getAsJsonArray("locations")) out.add(e.getAsString());
        } catch (Exception e) {
            SkyHubClient.LOGGER.warn("Could not read the metal detector spots", e);
        }
        return out;
    }

    private boolean detecting() { return System.currentTimeMillis() - lastReading < DETECTOR_MS; }

    void tick(Minecraft mc) {
        if (!isEnabled() || !state.inCrystalHollows() || mc.player == null || ++ticks % 10 != 0 || !detecting()) return;
        if (!finder.located()) {
            for (Entity e : mc.level.entitiesForRendering()) {
                if (!(e instanceof ArmorStand) || e.getCustomName() == null) continue;
                String gem = TreasureFinder.keeper(Text.strip(e.getCustomName().getString()));
                if (gem == null) continue;
                var b = e.blockPosition();
                finder.locate(gem, b.getX(), b.getY(), b.getZ());
                if (debug.get()) SkyHubClient.LOGGER.info("[metal detector] Keeper of {} at {}", gem, b.toShortString());
                break;
            }
        }
        if (tools.get()) {
            Set<String> have = new HashSet<>();
            var inv = mc.player.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                String id = Text.skyblockId(inv.getItem(i));
                if (TOOLS.contains(id)) have.add(id);
            }
            boolean all = have.size() == TOOLS.size();
            if (all && !hadAllTools) Alerts.show("You have all four tools", 0xFF55FF55, true);
            hadAllTools = all;
        }
    }

    void onActionBar(String text) {
        var player = Minecraft.getInstance().player;
        double d = HollowsText.treasure(text);
        if (d < 0 || player == null || !isEnabled() || !state.inCrystalHollows()) return;
        lastReading = System.currentTimeMillis();
        Vec3 p = player.position();
        if (finder.distance(d, p.x, p.y, p.z) && debug.get())
            SkyHubClient.LOGGER.info("[metal detector] {}m at {}, left: {}", d, p, finder.left());
    }

    void onChatLine(String text) {
        if (!HollowsText.treasureFound(text)) return;
        if (debug.get()) SkyHubClient.LOGGER.info("[metal detector] '{}'", text);
        finder.found();
    }

    /** What to do next, or null while the detector is not in use. */
    String hint() {
        var player = Minecraft.getInstance().player;
        if (!isEnabled() || player == null || !state.inCrystalHollows() || !detecting()) return null;
        if (!finder.located()) return "Walk past one of the four Keepers first";
        if (!finder.narrowed()) return "Stand still for a second";
        List<TreasureFinder.Spot> left = finder.left();
        if (left.size() > 1) return left.size() + " spots left, stand still somewhere else";
        return "Treasure: " + Math.round(player.position().distanceTo(top(left.get(0)))) + "m";
    }

    private static Vec3 top(TreasureFinder.Spot s) { return new Vec3(s.x() + 0.5, s.y() + 1, s.z() + 0.5); }

    private void render(WorldRender.Frame f) {
        if (!isEnabled() || !state.inCrystalHollows() || !detecting() || !finder.narrowed()) return;
        List<TreasureFinder.Spot> left = finder.left();
        if (left.size() > MAX_BOXES) return;
        boolean sure = left.size() == 1;
        for (TreasureFinder.Spot s : left) {
            f.blockBox(s.x(), s.y(), s.z(), sure ? COLOR : MAYBE, sure ? 4 : 2);
            HollowsClient.farLabel(f, sure ? "Treasure" : "Maybe", top(s).add(0, 1, 0), sure ? COLOR : MAYBE);
        }
        if (sure && line.get()) f.line(HollowsClient.lineStart(f), top(left.get(0)), COLOR, 3);
    }

    @Override public void onLobbyChange() { finder.forget(); lastReading = 0; }
}
