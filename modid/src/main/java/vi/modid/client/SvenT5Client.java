package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.render.WorldRender;
import vi.modid.slayer.SvenGlowHighlight;
import vi.modid.slayer.SvenT5Feature;
import vi.modid.slayer.SvenT5Tracker;
import vi.modid.slayer.SvenT5Tracker.Chief;
import vi.modid.slayer.SvenT5Tracker.Phase;
import vi.modid.slayer.SvenT5Tracker.Pup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Tick, chat, world outlines and the HUD panel for {@link SvenT5Feature}. */
public final class SvenT5Client {
    private static final int AQUA = 0xFF55FFFF;
    private static final int GREEN = 0xFF55FF55, YELLOW = 0xFFFFFF55, GRAY = 0xFFAAAAAA, WHITE = 0xFFFFFFFF;
    private static final int BG = 0x00000000;

    private static SvenT5Feature feature;
    private static SvenT5Tracker tracker;

    private SvenT5Client() {}

    public static void register(SvenT5Feature f) {
        feature = f;
        tracker = new SvenT5Tracker(f);
        ClientTickEvents.END_CLIENT_TICK.register(tracker::tick);
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (!overlay) tracker.onChat(message.getString().replaceAll("§.", ""));
        });
        SvenGlowHighlight.register(f, tracker);
        WorldRender.register(SvenT5Client::render);
        HudManager.register(new HudWidget("Sven T5", f.hudX, f.hudY, f.hudScale,
                () -> f.isEnabled() && f.hud.get() && tracker.active(), SvenT5Client::panel)
                .where(HudWidget.Where.SLAYER).when(HudWidget.When.SLAYER));
    }

    /** Never through walls: nothing is drawn for a target you can't see, and blocks hide what is drawn. */
    private static void render(WorldRender.Frame frame) {
        var me = Minecraft.getInstance().player;
        if (me == null || !feature.isEnabled() || !tracker.active()) return;
        WorldRender.Frame fr = frame.occluded();
        // the boss itself whenever it's out; never while it's inside a chief
        if (feature.showBoss.get() && !tracker.bossHidden() && tracker.bossTag() != null && !tracker.bossTag().isRemoved()
                && me.hasLineOfSight(tracker.bossBody() != null ? tracker.bossBody() : tracker.bossTag())) {
            var body = tracker.bossBody();
            Vec3 tp = tracker.bossTag().position();
            AABB b = body != null ? body.getBoundingBox().inflate(0.25)
                    : new AABB(tp.x - 0.6, tp.y - 2.2, tp.z - 0.6, tp.x + 0.6, tp.y - 0.4, tp.z + 0.6);
            fr.box(b, AQUA, 4f);
            Vec3 top = new Vec3((b.minX + b.maxX) / 2, b.maxY + 0.6, (b.minZ + b.maxZ) / 2);
            fr.label("Sven", top, 1.6f, AQUA);
            if (feature.tracer.get()) tracer(fr, top.add(0, -0.6, 0), AQUA);
        }

        // Only the chief Sven is actually inside gets outlined. While Sven is out, it's the only thing
        // highlighted (the panel still shows phase 1's "floating towards" pick and any best guess).
        Chief t = tracker.bossHidden() ? tracker.target() : null;
        for (Pup p : tracker.pups().values()) {
            boolean isTarget = p.type() == t;
            if (!isTarget || !p.visibleTo(me)) continue;
            // the box outline itself now comes from SvenGlowHighlight's real vanilla glow
            // (yellow likely, green confirmed) instead of being drawn here
            int col = tracker.confirmed() ? GREEN : YELLOW;
            AABB b = p.box().inflate(0.25);
            Vec3 top = new Vec3((b.minX + b.maxX) / 2, b.maxY + 0.6, (b.minZ + b.maxZ) / 2);
            fr.label((tracker.confirmed() ? "HIT " : "Likely ") + p.type().label, top, 1.6f, col);
            fr.line(new Vec3(top.x, b.maxY, top.z), top.add(0, 25, 0), col, 3f);
            if (feature.tracer.get()) tracer(fr, new Vec3(top.x, (b.minY + b.maxY) / 2, top.z), col);
        }
    }

    private static void tracer(WorldRender.Frame fr, Vec3 to, int col) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 eye = mc.player.getEyePosition().add(mc.player.getLookAngle().scale(0.6));
        fr.line(eye, to, col, 2f);
    }

    private static HudWidget.Content cached;
    private static long cachedAt;

    private static HudWidget.Content panel(boolean preview) {
        if (preview) return build(true);
        long now = System.currentTimeMillis();
        if (cached == null || now - cachedAt >= 50) { cached = build(false); cachedAt = now; } // one tick
        return cached;
    }

    private static HudWidget.Content build(boolean preview) {
        List<String> lines = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        if (preview) {
            lines.add("Sven T5 - Phase 2"); colors.add(WHITE);
            lines.add("HIT: Explosive"); colors.add(GREEN);
            lines.add("Explosive teleported"); colors.add(GRAY);
        } else {
            Phase ph = tracker.phase();
            double frac = tracker.bossHpFraction();
            String hp = frac >= 0 ? String.format(Locale.ROOT, "  (%.0f%%)", frac * 100) : "";
            lines.add("Sven T5 - " + switch (ph) {
                case ONE -> "Phase 1"; case TWO -> "Phase 2"; case THREE -> "Phase 3"; default -> "Spawned";
            } + hp);
            colors.add(WHITE);
            Chief t = tracker.target();
            if (t != null) {
                lines.add((tracker.confirmed() ? "HIT: " : "Likely: ") + t.label);
                colors.add(tracker.confirmed() ? GREEN : YELLOW);
            } else if (ph == Phase.THREE && tracker.possessed() != null) {
                lines.add("Copied: " + tracker.possessed().label);
                colors.add(tracker.possessed().color);
            }
            if (!tracker.reason().isEmpty()) { lines.add(tracker.reason()); colors.add(GRAY); }
            Pup w = tracker.pups().get(Chief.WARRIOR);
            if (ph == Phase.TWO && w != null) {
                double normal = feature.warriorNormal.get();
                lines.add(String.format(Locale.ROOT, "Warrior %.1f b/s%s", w.speed(),
                        normal > 0 ? String.format(Locale.ROOT, " (normal %.1f)", normal) : " (learning)"));
                colors.add(GRAY);
            }
        }
        Font font = Minecraft.getInstance().font;
        int w = 0;
        for (String l : lines) w = Math.max(w, font.width(l));
        final int width = w + 8, height = lines.size() * 11 + 5;
        return new HudWidget.Content() {
            @Override public int width() { return width; }
            @Override public int height() { return height; }
            @Override public void draw(GuiGraphicsExtractor g) {
                g.fill(0, 0, width, height, BG);
                for (int i = 0; i < lines.size(); i++) g.text(font, lines.get(i), 4, 4 + i * 11, colors.get(i));
            }
        };
    }
}
