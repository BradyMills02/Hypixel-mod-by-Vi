package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.bazaar.AlertLogic;
import vi.modid.bazaar.AlertStore;
import vi.modid.bazaar.BazaarItems;
import vi.modid.bazaar.PriceAlert;
import vi.modid.client.BazaarAlertClient;
import vi.modid.core.ConfigManager;
import vi.modid.mining.BazaarPrices;
import vi.modid.skyblock.ItemPricer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Search every Bazaar item as a grid of icons, click one, then type the price to be told about. */
public class BazaarPickerScreen extends Screen {
    private static final int CELL_SIZE = 20, MAX_COLS = 16;

    private record Entry(String id, String name, String key) {}

    private final Screen parent;
    private final Ui ui = new Ui();

    // grid step
    private String query = "";
    private List<Entry> all = List.of(), shown = List.of();
    private long builtFor = -1;
    private boolean builtWithNames;
    private int scroll, maxScroll;
    private int gridX, gridY, gridH, cols, barX;
    private boolean draggingBar;
    private boolean typing = true; // is the box on the current step focused
    private int boxX1, boxY1, boxX2, boxY2;

    // price step
    private Entry picked;
    private String price = "";
    private boolean watchInstantBuy = true;
    private Boolean above; // null = follow the typed price
    private boolean shownAbove; // what the screen last showed, so Save stores exactly that
    private String error = "";

    public BazaarPickerScreen(Screen parent) {
        super(Component.literal("Bazaar Price Alert"));
        this.parent = parent;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        if (picked != null) back();
        else Minecraft.getInstance().setScreenAndShow(parent);
    }

    // ------------------------------------------------------------ data

    private void refresh() {
        ItemPricer.tickShared();
        BazaarPrices bz = ItemPricer.bazaar();
        boolean names = ItemPricer.items().loaded();
        if (bz.lastOk() == builtFor && names == builtWithNames) return;
        builtFor = bz.lastOk();
        builtWithNames = names;
        List<Entry> list = new ArrayList<>();
        for (String id : bz.ids()) {
            String name = BazaarItems.name(id);
            list.add(new Entry(id, name, AlertLogic.searchKey(id, name)));
        }
        list.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::id));
        all = list;
        filter();
    }

    private void filter() {
        shown = query.isBlank() ? all : all.stream().filter(e -> AlertLogic.matches(e.key(), query)).toList();
    }

    // ------------------------------------------------------------ rendering

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        refresh();
        ui.begin();
        if (picked == null) drawGrid(g, mx, my); else drawPrice(g, mx, my);
    }

    private void drawGrid(GuiGraphicsExtractor g, int mx, int my) {
        int footH = ui.lineH() + 5;
        cols = Math.max(4, Math.min(MAX_COLS, (width - 40) / CELL_SIZE));
        int pw = cols * CELL_SIZE + Ui.PAD * 2 + 7;
        int rowsFit = Math.max(3, Math.min(10, (height - 12 - 45 - footH) / CELL_SIZE));
        gridH = rowsFit * CELL_SIZE;
        int ph = gridH + 45 + footH;
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        ui.title(g, "Bazaar Price Alert", px + Ui.PAD + 2, py + 9);
        ui.chipRight(g, mx, my, px + pw - Ui.PAD, py + 5, "Back", this::onClose);

        // search field across the top
        box(g, mx, my, px + Ui.PAD, py + 23, px + pw - Ui.PAD, py + 39, query, "Search...");

        gridX = px + Ui.PAD;
        gridY = py + 43;
        int rows = (shown.size() + cols - 1) / cols;
        maxScroll = Math.max(0, rows * CELL_SIZE - gridH);
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        Entry hovered = null;
        g.enableScissor(gridX, gridY, gridX + cols * CELL_SIZE, gridY + gridH);
        int first = scroll / CELL_SIZE, last = (scroll + gridH) / CELL_SIZE;
        for (int row = first; row <= last; row++) {
            for (int col = 0; col < cols; col++) {
                int i = row * cols + col;
                if (i >= shown.size()) break;
                int x = gridX + col * CELL_SIZE, y = gridY + row * CELL_SIZE - scroll;
                boolean hover = mx >= x && mx < x + CELL_SIZE && my >= y && my < y + CELL_SIZE
                        && my >= gridY && my < gridY + gridH;
                if (hover) hovered = shown.get(i);
                Rounded.fill(g, x, y, CELL_SIZE - 1, CELL_SIZE - 1, 4, hover ? Ui.BTN_HOVER : Ui.CARD);
                g.item(BazaarItems.icon(shown.get(i).id()), x + 1, y + 1);
            }
        }
        g.disableScissor();

        barX = gridX + cols * CELL_SIZE + 3;
        ui.scrollbar(g, barX, gridY, gridH, gridH + maxScroll, scroll);

        BazaarPrices bz = ItemPricer.bazaar();
        String foot;
        int color = Ui.GRAY;
        if (!bz.isLoaded()) {
            foot = bz.status();
            ui.text(g, "Loading items...", gridX + 4, gridY + 6, Ui.LIGHT);
        } else if (!ItemPricer.items().loaded()) {
            String why = ItemPricer.items().error();
            foot = why.isEmpty() ? "Loading item names..." : "Item names failed to load, retrying: " + why;
            color = why.isEmpty() ? Ui.GRAY : Ui.RED;
        } else {
            foot = shown.isEmpty() ? "Nothing matches your search." : shown.size() + " items. Click one to set an alert.";
        }
        ui.whole(g, foot, px + Ui.PAD + 2, gridY + gridH + 4, pw - Ui.PAD * 2 - 4, color);

        if (hovered != null) {
            g.setComponentTooltipForNextFrame(font, List.of(
                    Component.literal(hovered.name()),
                    Component.literal("Instant-buy: " + AlertLogic.formatPrice(bz.price(hovered.id(), true))),
                    Component.literal("Instant-sell: " + AlertLogic.formatPrice(bz.price(hovered.id(), false)))),
                    mx, my);
        }
    }

    private void drawPrice(GuiGraphicsExtractor g, int mx, int my) {
        int pw = Math.min(width - 12, 290), ph = 142 + ui.lineH();
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        g.item(BazaarItems.icon(picked.id()), left, py + 5);
        if (font.width(picked.name()) <= right - left - 22) ui.title(g, picked.name(), left + 22, py + 9);
        else ui.whole(g, picked.name(), left + 22, py + 9, right - left - 22, Ui.ACCENT);

        BazaarPrices bz = ItemPricer.bazaar();
        ui.card(g, left, py + 25, right - left, ui.lineH() * 2 + 6, false);
        ui.text(g, "Instant-buy now", left + 6, py + 29, Ui.GRAY);
        ui.textRight(g, AlertLogic.formatPrice(bz.price(picked.id(), true)), right - 6, py + 29, Ui.LIGHT);
        ui.text(g, "Instant-sell now", left + 6, py + 29 + ui.lineH(), Ui.GRAY);
        ui.textRight(g, AlertLogic.formatPrice(bz.price(picked.id(), false)), right - 6, py + 29 + ui.lineH(), Ui.LIGHT);

        box(g, mx, my, left, py + 59, right, py + 77, price, "Price, for example 1500, 1.5k, 2m");

        row(g, mx, my, left, py + 82, right, "Watch", watchInstantBuy ? "Instant-buy" : "Instant-sell",
                () -> watchInstantBuy = !watchInstantBuy);
        boolean up = isAbove();
        shownAbove = up;
        row(g, mx, my, left, py + 102, right, "Alert when price is", up ? "At or above" : "At or below",
                () -> above = !isAbove());

        ui.chip(g, mx, my, left, py + 123, 80, "Back", false, this::back);
        ui.chip(g, mx, my, right - 80, py + 123, 80, "Save", false, this::save);

        double typed = AlertLogic.parsePrice(price);
        String note = !error.isEmpty() ? error
                : typed > 0 ? "Target: " + AlertLogic.formatPrice(typed) + " coins" : "Type a price, then Save or press Enter.";
        ui.whole(g, note, left + 2, py + 140, right - left - 4,
                !error.isEmpty() ? Ui.RED : typed > 0 ? Ui.LIGHT : Ui.GRAY);
    }

    private void box(GuiGraphicsExtractor g, int mx, int my, int x1, int y1, int x2, int y2, String text,
                     String placeholder) {
        boxX1 = x1;
        boxY1 = y1;
        boxX2 = x2;
        boxY2 = y2;
        TextBox.draw(g, font, x1, y1, x2, y2, text, placeholder, typing, mx, my);
    }

    private void row(GuiGraphicsExtractor g, int mx, int my, int left, int y, int right, String label, String value,
                     Runnable action) {
        ui.card(g, left, y, right - left, 18, false);
        ui.text(g, label, left + 6, ui.textY(y, 18), Ui.WHITE);
        ui.chip(g, mx, my, right - 102, y + 2, 100, value, false, action);
    }

    // ------------------------------------------------------------ price step

    /** Default direction: waiting for the price to move from where it is now to the target. */
    private boolean isAbove() {
        if (above != null) return above;
        double now = ItemPricer.bazaar().price(picked.id(), watchInstantBuy);
        double typed = AlertLogic.parsePrice(price);
        if (now > 0 && typed > 0) return typed > now;
        return !watchInstantBuy; // buying: wait for cheap. selling: wait for dear.
    }

    private void pick(Entry e) {
        picked = e;
        price = "";
        error = "";
        above = null;
        watchInstantBuy = true;
        typing = true;
    }

    private void back() {
        picked = null;
        error = "";
        typing = true;
    }

    private void save() {
        double target = AlertLogic.parsePrice(price);
        if (target <= 0) {
            error = "Type a price above zero, like 1500, 1.5k, 2m or 1b.";
            return;
        }
        AlertStore.add(new PriceAlert(picked.id(), watchInstantBuy, above != null ? above : shownAbove, target));
        // an alert does nothing while the feature is off, so saving one turns it on
        BazaarAlertClient.feature().setEnabled(true);
        ConfigManager.save();
        BazaarAlertClient.checkSoon();
        Screen back = parent instanceof BazaarAlertsScreen ? parent : new BazaarAlertsScreen(parent);
        Minecraft.getInstance().setScreenAndShow(back);
    }

    // ------------------------------------------------------------ input

    /** Typing anywhere fills the search box, so ask for typed letters the whole time this screen is open. */
    @Override
    public void added() {
        super.added();
        minecraft.textInputManager().startTextInput(this);
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        super.removed();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            double mx = event.x(), my = event.y();
            typing = mx >= boxX1 && mx < boxX2 && my >= boxY1 && my < boxY2;
            if (typing) return true;
            if (ui.click(mx, my)) return true;
            if (picked == null) {
                if (mx >= barX && mx < barX + 5 && my >= gridY && my < gridY + gridH) {
                    draggingBar = true;
                    dragBar(my);
                    return true;
                }
                if (mx >= gridX && mx < gridX + cols * CELL_SIZE && my >= gridY && my < gridY + gridH) {
                    int col = (int) (mx - gridX) / CELL_SIZE, row = ((int) (my - gridY) + scroll) / CELL_SIZE;
                    int i = row * cols + col;
                    if (i >= 0 && i < shown.size()) pick(shown.get(i));
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggingBar) { dragBar(event.y()); return true; }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingBar) { draggingBar = false; return true; }
        return super.mouseReleased(event);
    }

    private void dragBar(double my) {
        scroll = (int) Math.round(Math.max(0, Math.min(1, (my - gridY) / gridH)) * maxScroll);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (picked == null) scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * CELL_SIZE)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_BACKSPACE) {
            typing = true;
            if (picked == null) {
                if (!query.isEmpty()) { query = query.substring(0, query.length() - 1); scroll = 0; filter(); }
            } else if (!price.isEmpty()) {
                price = price.substring(0, price.length() - 1);
                error = "";
            }
            return true;
        }
        if (picked != null && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)) {
            save();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        int cp = event.codepoint();
        if (cp < 32 || cp == 127) return super.charTyped(event);
        String c = new String(Character.toChars(cp));
        typing = true;
        if (picked == null) {
            if (query.length() < 40) { query += c; scroll = 0; filter(); }
        } else if (price.length() < 18) {
            price += c;
            error = "";
        }
        return true;
    }
}
