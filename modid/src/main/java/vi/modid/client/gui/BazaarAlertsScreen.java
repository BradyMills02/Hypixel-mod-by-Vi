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

import java.util.List;

/** The saved Bazaar price alerts: switch them on and off, delete them, add more. */
public class BazaarAlertsScreen extends Screen {
    private static final int SWITCH_W = 24, SWITCH_H = 12, ROW_GAP = 2;

    private final Screen parent;
    private final Ui ui = new Ui();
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
        ui.begin();

        int pw = Math.min(width - 12, 460), ph = Math.min(height - 12, 300);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        int left = px + Ui.PAD, right = px + pw - Ui.PAD, rowRight = right - 7;
        ui.title(g, "My Price Alerts", left + 2, py + 9);
        int bx = ui.chipRight(g, mx, my, right, py + 5, "Back", this::onClose);
        ui.chipRight(g, mx, my, bx - Ui.GAP, py + 5, "Add",
                () -> Minecraft.getInstance().setScreenAndShow(new BazaarPickerScreen(this)));

        int top = py + 23;
        g.fill(left, top, right, top + 1, Ui.DIVIDER);
        top += 4;
        if (!BazaarAlertClient.feature().isEnabled()) {
            ui.whole(g, "Turn on Bazaar Price Alerts in the menu to use these.", left + 2, top, right - left - 4, Ui.RED);
            top += ui.lineH() + 1;
        }

        BazaarPrices bz = ItemPricer.bazaar();
        List<PriceAlert> alerts = List.copyOf(AlertStore.alerts());

        // columns: icon, name over condition, price now, then Dismiss, the switch and Delete
        int deleteW = ui.chipWidth("Delete"), dismissW = ui.chipWidth("Dismiss");
        int deleteX = rowRight - 4 - deleteW, switchX = deleteX - 6 - SWITCH_W, dismissX = switchX - 6 - dismissW;
        int priceW = Math.max(ui.width("999,999,999"), ui.width("Price now"));
        int priceRight = dismissX - 8, nameX = left + 24, nameW = Math.max(1, priceRight - priceW - 8 - nameX);

        int bottom = py + ph - 5 - ui.lineH();
        if (alerts.isEmpty()) {
            ui.text(g, "No alerts yet. Click Add.", left + 2, top + 4, Ui.LIGHT);
        } else {
            ui.text(g, "Item and alert", nameX, top, Ui.GRAY);
            ui.textRight(g, "Price now", priceRight, top, Ui.GRAY);
            ui.textRight(g, "On / Delete", rowRight - 4, top, Ui.GRAY);
            top += ui.lineH() + 1;
        }

        int rowH = ui.lineH() * 2 + 4, step = rowH + ROW_GAP;
        int view = Math.max(0, bottom - top), total = Math.max(0, alerts.size() * step - ROW_GAP);
        maxScroll = Math.max(0, total - view);
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        g.enableScissor(left, top, right, bottom);
        ui.clip(top, bottom); // the part of a row scrolled out of sight takes no clicks
        boolean inList = my >= top && my < bottom;
        int hy = inList ? my : -1000;
        int y = top - scroll;
        for (PriceAlert a : alerts) {
            if (y + rowH > top && y < bottom) {
                ui.card(g, left, y, rowRight - left, rowH, mx >= left && mx < rowRight && hy >= y && hy < y + rowH);
                g.item(BazaarItems.icon(a.id), left + 4, y + (rowH - 16) / 2);
                int line1 = y + 3, line2 = line1 + ui.lineH();
                ui.whole(g, BazaarItems.name(a.id), nameX, line1, nameW, a.enabled ? Ui.WHITE : Ui.GRAY);
                ui.whole(g, a.condition(), nameX, line2, nameW, Ui.GRAY);
                ui.textRight(g, AlertLogic.formatPrice(bz.price(a.id, a.instantBuy)), priceRight, ui.textY(y, rowH),
                        a.firing ? Ui.ACCENT : a.enabled ? Ui.LIGHT : Ui.GRAY);
                int cy = y + (rowH - Ui.CHIP_H) / 2;
                if (a.firing) {
                    ui.chipTinted(g, mx, hy, dismissX, cy, dismissW, "Dismiss", Ui.ACCENT,
                            () -> BazaarAlertClient.dismiss(a.key));
                }
                toggle(g, switchX, y + (rowH - SWITCH_H) / 2, a);
                ui.chipTinted(g, mx, hy, deleteX, cy, deleteW, "Delete", Ui.RED, () -> AlertStore.remove(a));
            }
            y += step;
        }
        ui.unclip();
        g.disableScissor();
        ui.scrollbar(g, right - 4, top, view, total, scroll);

        String note = !bz.isLoaded() ? bz.status()
                : alerts.size() + (alerts.size() == 1 ? " alert saved." : " alerts saved.");
        ui.whole(g, note, left + 2, bottom + 3, right - left - 4, Ui.GRAY);
    }

    private void toggle(GuiGraphicsExtractor g, int x, int y, PriceAlert a) {
        Rounded.fill(g, x, y, SWITCH_W, SWITCH_H, 6, a.enabled ? Ui.ACCENT : Ui.BTN_HOVER);
        int kx = a.enabled ? x + SWITCH_W - 11 : x + 1;
        Rounded.fill(g, kx, y + 1, 10, 10, 5, Ui.WHITE);
        ui.clickable(x, y, SWITCH_W, SWITCH_H, () -> {
            a.enabled = !a.enabled;
            AlertLogic.reset(a);
            AlertStore.save();
            BazaarAlertClient.checkSoon();
        });
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && ui.click(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 14)));
        return true;
    }
}
