package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import vi.modid.alerts.Alerts;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.Text;

/**
 * The Golden or Diamond Goblin you spawned: it glows while you can see it, so you can follow it. Goblins of other
 * players are left alone.
 */
public class GoldenGoblinFeature extends Feature implements CrystalHollowsState.Listener {
    private static final int GOLD = 0xFFAA00, DIAMOND = 0x55FFFF;
    private static final long LOOK_MS = 10_000;
    private static final double RANGE = 25;

    public final Setting.Bool alert = add(new Setting.Bool("alert", "Alert When One Spawns", true));
    public final Setting.Bool line = add(new Setting.Bool("line", "Line To The Goblin", false));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Goblins (debug)", false));

    private final CrystalHollowsState state;
    private String kind;
    private long spawnedAt;
    private Entity tag;
    private volatile Entity goblin;
    private volatile boolean visible;
    private int ticks;

    public GoldenGoblinFeature(CrystalHollowsState state) {
        super("golden_goblin", "Golden Goblin Highlight",
                "The Golden or Diamond Goblin you spawned glows while you can see it.", Category.MINING);
        this.state = state;
        state.addListener(this);
        setEnabled(true);
        WorldRender.register(this::render);
    }

    void onChatLine(String text) {
        String spawned = HollowsText.goblinSpawns(text);
        if (spawned == null || !isEnabled()) return;
        clear();
        kind = spawned;
        spawnedAt = System.currentTimeMillis();
        if (alert.get()) Alerts.show(spawned + " Goblin!", 0xFF000000 | color(), true);
        if (debug.get()) SkyHubClient.LOGGER.info("[goblin] '{}'", text);
    }

    private int color() { return "Diamond".equals(kind) ? DIAMOND : GOLD; }

    void tick(Minecraft mc) {
        if (kind == null) return;
        if (mc.player == null || mc.level == null || !isEnabled()) { clear(); return; }
        if (tag != null) {
            if (tag.isRemoved()) { clear(); return; }
            if (goblin == null || goblin.isRemoved()) goblin = CrystalHollowsState.bodyOf(mc, tag);
            visible = goblin != null && mc.player.hasLineOfSight(goblin); // the glow would otherwise show through walls
            return;
        }
        long since = System.currentTimeMillis() - spawnedAt;
        if (since > LOOK_MS) { clear(); return; }
        if (++ticks % 2 != 0) return;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getCustomName() == null || e.distanceTo(mc.player) > RANGE) continue;
            String name = Text.strip(e.getCustomName().getString());
            if (!kind.equals(HollowsText.goblin(name)) || !HollowsClient.newSince(e, since)) continue;
            if (tag == null || e.distanceTo(mc.player) < tag.distanceTo(mc.player)) tag = e;
        }
        if (tag != null && debug.get())
            SkyHubClient.LOGGER.info("[goblin] tag '{}', body {}", tag.getCustomName().getString(), CrystalHollowsState.bodyOf(mc, tag));
    }

    private void clear() {
        kind = null;
        tag = null;
        goblin = null;
        visible = false;
    }

    /** The outline colour for this entity, or null if it is not your goblin. */
    public Integer glowColour(Entity e) {
        return e == goblin && visible && isEnabled() ? color() : null;
    }

    private void render(WorldRender.Frame f) {
        Entity g = goblin;
        if (!line.get() || g == null || !visible || !isEnabled()) return;
        f.line(HollowsClient.lineStart(f), g.position().add(0, g.getBbHeight() / 2, 0), 0xFF000000 | color(), 3);
    }

    @Override public void onLobbyChange() { clear(); }
}
