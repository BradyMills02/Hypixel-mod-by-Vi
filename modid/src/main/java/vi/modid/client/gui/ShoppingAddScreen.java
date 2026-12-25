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
import vi.modid.bazaar.BazaarItems;
import vi.modid.client.ItemSearchClient;
import vi.modid.diana.SkyBlockItems;
import vi.modid.itemsearch.ItemIndex;
import vi.modid.itemsearch.ItemStacks;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pick any SkyBlock item from a grid, type how many, and it goes on the shopping list. */
public class ShoppingAddScreen extends Screen {
    private static final int CELL = 20, MAX_COLS = 16;

    private record Entry(String key, String name, String icon, String skin, String search) {}

    private final Screen parent;
    private final Ui ui = new Ui();
    private String query = "";
    private List<Entry> all = List.of(), shown = List.of();
    private int builtFor = -1;
    private int scroll, maxScroll, gridX, gridY, gridH, cols;
    private Entry picked;
    private final boolean direct; // opened for one item, so Back leaves the screen
    private String amount = "1";
    private boolean untouched = true; // the first digit typed replaces the "1"

    public ShoppingAddScreen(Screen parent, ItemIndex.Item item) {
        super(Component.literal("Add to Shopping List"));
        this.parent = parent;
        direct = item != null;
        if (item != null) picked = new Entry(item.key, item.name, item.icon, item.skin, "");
    }

    @Override
    public void onClose() { Minecraft.getInstance().setScreenAndShow(parent); }

    private static Entry entry(String key, String name, String icon, String skin) {
        return new Entry(key, name, icon, skin, AlertLogic.searchKey(key, name));
    }

    private void refresh() {
        ItemPricer.tickShared();
        var bazaar = ItemPricer.bazaar().ids();
        var items = ItemPricer.items().all();
        int size = bazaar.size() + items.size();
        if (size == builtFor) return;
        builtFor = size;
        Map<String, Entry> m = new LinkedHashMap<>();
        for (SkyBlockItems.Info i : items) {
            String name = i.name().replaceAll("%%\\w+%%", "").trim();
            if (!name.isEmpty()) m.put(i.id(), entry(i.id(), name, null, null));
        }
        for (String id : bazaar) m.putIfAbsent(id, entry(id, BazaarItems.name(id), null, null));
        // your own things too: pets and anything not on those lists
        for (ItemIndex.Found f : ItemSearchClient.INDEX.search("", ItemStacks::idByName)) {
            ItemIndex.Item i = f.item();
            m.putIfAbsent(i.key, entry(i.key, i.name, i.icon, i.skin));
        }
        List<Entry> list = new ArrayList<>(m.values());
        list.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::key));
        all = list;
        filter();
    }

    private void filter() {
        shown = query.isBlank() ? all : all.stream().filter(e -> AlertLogic.matches(e.search(), query)).toList();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        refresh();
        ui.begin();
        if (picked == null) drawGrid(g, mx, my); else drawAmount(g, mx, my);
    }

    private void drawGrid(GuiGraphicsExtractor g, int mx, int my) {
        int foot = ui.lineH() + 5;
        cols = Math.max(4, Math.min(MAX_COLS, (width - 40) / CELL));
        int pw = cols * CELL + Ui.PAD * 2 + 7;
        gridH = Math.max(3, Math.min(10, (height - 57 - foot) / CELL)) * CELL;
        int ph = gridH + 45 + foot;
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        ui.title(g, "Add to Shopping List", px + Ui.PAD + 2, py + 9);
        ui.chipRight(g, mx, my, px + pw - Ui.PAD, py + 5, "Back", this::onClose);
        TextBox.draw(g, font, px + Ui.PAD, py + 23, px + pw - Ui.PAD, py + 39, query, "Search...", true, mx, my);

        gridX = px + Ui.PAD;
        gridY = py + 43;
        maxScroll = Math.max(0, (shown.size() + cols - 1) / cols * CELL - gridH);
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        Entry hovered = null;
        g.enableScissor(gridX, gridY, gridX + cols * CELL, gridY + gridH);
        for (int i = scroll / CELL * cols; i < shown.size(); i++) {
            int x = gridX + i % cols * CELL, y = gridY + i / cols * CELL - scroll;
            if (y >= gridY + gridH) break;
            boolean hover = mx >= x && mx < x + CELL && my >= Math.max(y, gridY) && my < Math.min(y + CELL, gridY + gridH);
            if (hover) hovered = shown.get(i);
            Rounded.fill(g, x, y, CELL - 1, CELL - 1, 4, hover ? Ui.BTN_HOVER : Ui.CARD);
            Entry e = shown.get(i);
            g.item(ItemStacks.icon(e.key(), e.icon(), e.skin()), x + 1, y + 1);
        }
        g.disableScissor();
        ui.scrollbar(g, gridX + cols * CELL + 3, gridY, gridH, gridH + maxScroll, scroll);
        String note = all.isEmpty() ? "Loading items..." : shown.isEmpty() ? "Nothing matches your search."
                : shown.size() + " items. Click one to add it.";
        ui.whole(g, note, px + Ui.PAD + 2, gridY + gridH + 4, pw - Ui.PAD * 2 - 4, Ui.GRAY);
        if (hovered != null) g.setComponentTooltipForNextFrame(font, List.of(Component.literal(hovered.name())), mx, my);
    }

    private void drawAmount(GuiGraphicsExtractor g, int mx, int my) {
        int pw = Math.min(width - 12, 240), ph = 76 + ui.lineH();
        int px = (width - pw) / 2, py = (height - ph) / 2;
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        ui.panel(g, px, py, pw, ph);
        g.item(ItemStacks.icon(picked.key(), picked.icon(), picked.skin()), left, py + 5);
        ui.whole(g, picked.name(), left + 22, py + 9, right - left - 22, Ui.ACCENT);
        TextBox.draw(g, font, left, py + 27, right, py + 45, amount, "How many, for example 64 or 2k", true, mx, my);
        ui.chip(g, mx, my, left, py + 52, 80, "Back", false, this::back);
        ui.chip(g, mx, my, right - 80, py + 52, 80, "Add", false, this::add);
        long n = Text.amount(amount);
        ui.whole(g, n > 0 ? "Add " + Text.count(n) + ", then press Add or Enter." : "Type a number above zero.",
                left + 2, py + 71, right - left - 4, n > 0 ? Ui.GRAY : Ui.RED);
    }

    private void back() {
        if (direct) onClose();
        else picked = null;
    }

    private void add() {
        long n = Text.amount(amount);
        if (n <= 0) return;
        ItemSearchClient.LIST.add(picked.key(), picked.name(), n);
        onClose();
    }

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
            if (ui.click(mx, my)) return true;
            if (picked == null && mx >= gridX && mx < gridX + cols * CELL && my >= gridY && my < gridY + gridH) {
                int i = ((int) (my - gridY) + scroll) / CELL * cols + (int) (mx - gridX) / CELL;
                if (i < shown.size()) {
                    picked = shown.get(i);
                    amount = "1";
                    untouched = true;
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (picked == null) scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * CELL)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_BACKSPACE) {
            if (picked != null) {
                if (!amount.isEmpty()) amount = amount.substring(0, amount.length() - 1);
                untouched = false;
            } else if (!query.isEmpty()) {
                query = query.substring(0, query.length() - 1);
                scroll = 0;
                filter();
            }
            return true;
        }
        if (picked != null && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)) {
            add();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        int cp = event.codepoint();
        if (cp < 32 || cp == 127) return super.charTyped(event);
        String c = new String(Character.toChars(cp));
        if (picked != null) {
            if (untouched) amount = "";
            untouched = false;
            if (amount.length() < 12) amount += c;
        } else if (query.length() < 40) {
            query += c;
            scroll = 0;
            filter();
        }
        return true;
    }
}
