package vi.modid.alerts;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Big text in the middle of the screen for a few seconds, plus an optional ding. Shared by every feature that
 * wants to grab your attention. Alerts that come close together are listed under each other. Display and sound only.
 */
public final class Alerts {
    private static final int MAX_LINES = 4, LINE_H = 12;

    private record Line(String text, int color, long until) {}

    private static AlertsFeature feature;
    private static HudWidget widget;
    private static final List<Line> LINES = new CopyOnWriteArrayList<>(); // oldest first

    private Alerts() {}

    public static void register(AlertsFeature f) {
        feature = f;
        widget = new HudWidget("On-Screen Alerts", f.x, f.y, f.scale, Alerts::showing, Alerts::content).alert()
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.POPUP);
        HudManager.register(widget);
    }

    /** Shows the alert now, under any alert still on screen. The same text again only restarts its time. */
    public static synchronized void show(String message, int argb, boolean sound) {
        LINES.removeIf(l -> l.text().equals(message));
        if (LINES.size() >= MAX_LINES) LINES.remove(0);
        LINES.add(new Line(message, argb, System.currentTimeMillis() + (long) ((feature == null ? 3 : feature.seconds.get()) * 1000)));
        if (sound) ding(1.0f);
    }

    private static synchronized boolean showing() {
        long now = System.currentTimeMillis();
        LINES.removeIf(l -> now >= l.until());
        return !LINES.isEmpty();
    }

    /** A short UI sound at the shared alert volume. pitch ~0.5-2. */
    public static void ding(float pitch) {
        double vol = feature == null ? 1.0 : feature.volume.get();
        if (vol <= 0) return;
        try {
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), pitch, (float) vol));
        } catch (RuntimeException ignored) {}
    }

    private static HudWidget.Content content(boolean preview) {
        Font font = Minecraft.getInstance().font;
        List<Line> lines = preview ? List.of(new Line("Thunder!", 0xFFFF5555, 0)) : List.copyOf(LINES);
        if (lines.isEmpty()) return null;
        double room = HudManager.room(widget) - 6; // a line longer than this is drawn smaller, so all of it can be read
        int w = 6 + (int) Math.min(room, lines.stream().mapToInt(l -> font.width(l.text())).max().orElse(0)), h = lines.size() * LINE_H;
        return new HudWidget.Content() {
            public int width() { return w; }
            public int height() { return h; }
            public void draw(GuiGraphicsExtractor g) {
                float y = 2;
                for (Line l : lines) {
                    int tw = font.width(l.text());
                    float k = (float) Math.min(1, room / Math.max(1, tw));
                    g.pose().pushMatrix();
                    g.pose().translate((w - tw * k) / 2, y + (font.lineHeight - font.lineHeight * k) / 2);
                    g.pose().scale(k, k);
                    g.text(font, l.text(), 0, 0, l.color());
                    g.pose().popMatrix();
                    y += LINE_H;
                }
            }
        };
    }
}
