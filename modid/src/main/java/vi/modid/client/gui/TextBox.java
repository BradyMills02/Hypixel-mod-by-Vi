package vi.modid.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The look shared by every search and text box, so it is obvious whether you are typing in it. */
final class TextBox {
    private static final int FOCUS = 0xFF4FC3F7, HOVER = 0xFF8888A8, IDLE = 0xFF44445C,
            FILL = 0xFF12121A, FILL_FOCUS = 0xFF1C2638, FILL_HOVER = 0xFF1E1E2C,
            WHITE = 0xFFFFFFFF, PLACEHOLDER = 0xFF77778C;

    private TextBox() {}

    static void draw(GuiGraphicsExtractor g, Font font, int x0, int y0, int x1, int y1, String text, String placeholder,
                     boolean focused, int mx, int my) {
        boolean hover = mx >= x0 && mx < x1 && my >= y0 && my < y1;
        g.fill(x0, y0, x1, y1, focused ? FOCUS : hover ? HOVER : IDLE);
        g.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, focused ? FILL_FOCUS : hover ? FILL_HOVER : FILL);
        int tx = x0 + 5, ty = y0 + (y1 - y0 - 8) / 2;
        String shown = text;
        while (!shown.isEmpty() && font.width(shown) > x1 - x0 - 12) shown = shown.substring(1); // keep the end in view
        if (text.isEmpty() && !focused) g.text(font, placeholder, tx, ty, PLACEHOLDER);
        else g.text(font, shown, tx, ty, WHITE);
        if (focused && (System.currentTimeMillis() / 500) % 2 == 0) {
            int cx = tx + font.width(shown);
            g.fill(cx, ty - 1, cx + 1, ty + 9, WHITE);
        }
    }
}
