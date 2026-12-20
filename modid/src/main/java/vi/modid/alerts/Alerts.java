package vi.modid.alerts;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;

/**
 * Big text in the middle of the screen for a few seconds, plus an optional ding. Shared by every feature that
 * wants to grab your attention. Display and sound only.
 */
public final class Alerts {
    private static AlertsFeature feature;
    private static String text = "";
    private static int color = 0xFFFFFFFF;
    private static long until;

    private Alerts() {}

    public static void register(AlertsFeature f) {
        feature = f;
        HudManager.register(new HudWidget("On-Screen Alerts", f.x, f.y, f.scale,
                () -> System.currentTimeMillis() < until, Alerts::content)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.POPUP));
    }

    /** Shows the alert now (replacing any alert still on screen). */
    public static void show(String message, int argb, boolean sound) {
        text = message;
        color = argb;
        until = System.currentTimeMillis() + (long) ((feature == null ? 3 : feature.seconds.get()) * 1000);
        if (sound) ding(1.0f);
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
        String s = preview ? "Thunder!" : text;
        int c = preview ? 0xFFFF5555 : color;
        if (s.isEmpty()) return null;
        int w = font.width(s) + 6, h = 12;
        return new HudWidget.Content() {
            public int width() { return w; }
            public int height() { return h; }
            public void draw(GuiGraphicsExtractor g) {
                g.fill(0, 0, w, h, 0x80000000);
                g.text(font, s, 3, 2, c);
            }
        };
    }
}
