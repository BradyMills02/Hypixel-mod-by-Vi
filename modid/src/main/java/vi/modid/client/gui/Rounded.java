package vi.modid.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Smooth rounded rectangles, shared by the screens that use them. */
public final class Rounded {
    private Rounded() {}

    /**
     * A rounded rectangle drawn in real screen pixels, not the chunky GUI ones, with softened edge pixels so the
     * curve has no visible steps.
     */
    public static void fill(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
        int s = Math.max(1, (int) Minecraft.getInstance().getWindow().getGuiScale());
        int left = x * s, top = y * s, pw = w * s, ph = h * s;
        int r = Math.min(radius * s, Math.min(pw, ph) / 2);
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        g.fill(left, top + r, left + pw, top + ph - r, color);
        for (int row = 0; row < r; row++) {
            double dy = r - row - 0.5, inset = r - Math.sqrt(r * r - dy * dy);
            int whole = (int) Math.ceil(inset);
            int edge = (int) Math.round((whole - inset) * (color >>> 24)) << 24 | color & 0xFFFFFF;
            for (int line : new int[] {top + row, top + ph - 1 - row}) {
                g.fill(left + whole, line, left + pw - whole, line + 1, color);
                if (whole > 0) {
                    g.fill(left + whole - 1, line, left + whole, line + 1, edge);
                    g.fill(left + pw - whole, line, left + pw - whole + 1, line + 1, edge);
                }
            }
        }
        g.pose().popMatrix();
    }
}
