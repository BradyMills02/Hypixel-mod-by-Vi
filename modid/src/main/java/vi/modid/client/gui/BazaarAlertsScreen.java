package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.bazaar.AlertLogic;
import vi.modid.bazaar.AlertStore;
import vi.modid.bazaar.BazaarItems;
import vi.modid.bazaar.PriceAlert;
import vi.modid.client.BazaarAlertClient;
import vi.modid.mining.BazaarPrices;
import vi.modid.skyblock.ItemPricer;

import java.util.ArrayList;
import java.util.List;

/** The saved Bazaar price alerts: switch them on and off, delete them, add more. */
public class BazaarAlertsScreen extends Screen {
    private static final int BG = 0xF0101018, HEADER_BG = 0xFF181822, ROW = 0xFF1E1E2A, ACCENT = 0xFF4FC3F7,
            WHITE = 0xFFFFFFFF, GRAY = 0xFFAAAAAA, ON = 0xFF3DDC84, OFF = 0xFF55556A, DIVIDER = 0xFF33334A,
            BTN = 0xFF2E2E42, BTN_HOVER = 0xFF3A3A55, RED = 0xFFFF7070;
    private static final int ROW_H = 26;

    private record Button(int x1, int y1, int x2, int y2, Runnable action) {
        boolean contains(double x, double y) { return x >= x1 && x < x2 && y >= y1 && y < y2; }
    }

    private final Screen parent;
    private final List<Button> buttons = new ArrayList<>();
    private int scroll, maxScroll;

    public BazaarAlertsScreen(Screen parent) {
        super(Component.literal("My Price Alerts"));
        this.parent = parent;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() { Minecraft.getInstance().setScreenAndShow(parent); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ItemPricer.tickShared();
        buttons.clear();

        int pw = Math.min(width - 20, 440), ph = Math.min(height - 20, 260);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        g.fill(px, py, px + pw, py + ph, BG);
        g.fill(px, py, px + pw, py + 26, HEADER_BG);
        g.text(font, "My Price Alerts", px + 10, py + 9, ACCENT);
        button(g, mx, my, px + pw - 58, py + 6, 50, "Back", WHITE, this::onClose);
        button(g, mx, my, px + pw - 112, py + 6, 50, "Add", WHITE,
                () -> Minecraft.getInstance().setScreenAndShow(new BazaarPickerScreen(this)));

        BazaarPrices bz = ItemPricer.bazaar();
        int top = py + 30, bottom = py + ph - 6;
        if (!BazaarAlertClient.feature().isEnabled()) {
            g.text(font, "Turn on Bazaar Price Alerts in the menu to use these.", px + 10, top, RED);
            top += 14;
        }
        if (!bz.isLoaded()) {
            g.text(font, bz.status(), px + 10, top, GRAY);
            top += 14;
        }

        List<PriceAlert> alerts = List.copyOf(AlertStore.alerts());
        if (alerts.isEmpty()) g.text(font, "No alerts yet. Click Add.", px + 10, top + 4, GRAY);
        maxScroll = Math.max(0, alerts.size() * ROW_H - (bottom - top));
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        g.enableScissor(px, top, px + pw, bottom);
        int y = top - scroll;
        for (PriceAlert a : alerts) {
            if (y + ROW_H > top && y < bottom) {
                g.fill(px + 6, y, px + pw - 8, y + ROW_H - 2, ROW);
                g.item(BazaarItems.icon(a.id), px + 10, y + 4);
                int textW = a.firing ? pw - 188 : pw - 130;
                g.text(font, fit(BazaarItems.name(a.id), textW), px + 32, y + 3, a.enabled ? WHITE : GRAY);
                String now = "Now: " + AlertLogic.formatPrice(bz.price(a.id, a.instantBuy));
                g.text(font, fit(a.condition() + "  " + now, textW), px + 32, y + 14, GRAY);
                // only rows fully inside the list take clicks
                if (y >= top && y + ROW_H - 2 <= bottom) {
                    if (a.firing) {
                        button(g, mx, my, px + pw - 148, y + 5, 52, "Dismiss", ACCENT,
                                () -> BazaarAlertClient.dismiss(a.key));
                    }
                    toggle(g, px + pw - 90, y + 6, a);
                    button(g, mx, my, px + pw - 58, y + 5, 46, "Delete", RED, () -> AlertStore.remove(a));
                }
            }
            y += ROW_H;
        }
        g.disableScissor();

        if (maxScroll > 0) {
            int view = bottom - top, barH = Math.max(12, view * view / (view + maxScroll));
            int barY = top + (view - barH) * scroll / maxScroll;
            g.fill(px + pw - 5, barY, px + pw - 2, barY + barH, DIVIDER);
        }
    }

    private void toggle(GuiGraphicsExtractor g, int x, int y, PriceAlert a) {
        g.fill(x, y, x + 26, y + 12, a.enabled ? ON : OFF);
        int kx = a.enabled ? x + 15 : x + 1;
        g.fill(kx, y + 1, kx + 10, y + 11, WHITE);
        buttons.add(new Button(x, y, x + 26, y + 12, () -> {
            a.enabled = !a.enabled;
            AlertLogic.reset(a);
            AlertStore.save();
            BazaarAlertClient.checkSoon();
        }));
    }

    private void button(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, String label, int color,
                        Runnable action) {
        Button b = new Button(x, y, x + w, y + 14, action);
        g.fill(x, y, x + w, y + 14, b.contains(mx, my) ? BTN_HOVER : BTN);
        g.text(font, label, x + (w - font.width(label)) / 2, y + 3, color);
        buttons.add(b);
    }

    private String fit(String s, int maxW) {
        if (font.width(s) <= maxW) return s;
        while (!s.isEmpty() && font.width(s + "...") > maxW) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (Button b : buttons) {
                if (b.contains(event.x(), event.y())) { b.action().run(); return true; }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 14)));
        return true;
    }
}
