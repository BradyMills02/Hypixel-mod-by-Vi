package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.client.ItemSearchClient;
import vi.modid.itemsearch.ItemIndex;
import vi.modid.itemsearch.ItemStacks;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.List;

/** Every item the mod has seen: how many in total, and under it the places it is in. */
public class ItemSearchScreen extends Screen {
    private static final int ITEM_H = 20;
    private static final long OLD_MS = 30 * 60_000;

    /** One line of the list: an item, or (hit set) one of its places. */
    private record Row(ItemIndex.Found found, ItemIndex.Hit hit) {}

    private final Ui ui = new Ui();
    private String query = "";
    private List<Row> rows = List.of();
    private long builtFor = -1;
    private boolean builtWithNames;
    private int scroll, listTop, listH, total;

    public ItemSearchScreen() {
        super(Component.literal("Item Search"));
    }

    private void refresh() {
        ItemPricer.tickShared();
        ItemIndex index = ItemSearchClient.INDEX;
        boolean names = ItemPricer.items().loaded();
        if (index.version() == builtFor && names == builtWithNames) return;
        builtFor = index.version();
        builtWithNames = names;
        List<Row> out = new ArrayList<>();
        for (ItemIndex.Found f : index.search(query, ItemStacks::idByName)) {
            out.add(new Row(f, null));
            for (ItemIndex.Hit h : f.hits()) out.add(new Row(f, h));
        }
        rows = out;
    }

    private void changed(String q) {
        query = q;
        scroll = 0;
        builtFor = -1;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        refresh();
        ui.begin();
        int pw = Math.min(width - 12, 320), ph = Math.min(height - 12, 270);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        ui.panel(g, px, py, pw, ph);
        ui.title(g, "Item Search", left + 2, py + 9);
        int x = ui.chipRight(g, mx, my, right, py + 5, "Close", this::onClose);
        ui.chipRight(g, mx, my, x - Ui.GAP, py + 5, "Add to list",
                () -> Minecraft.getInstance().setScreenAndShow(new ShoppingAddScreen(this, null)));
        TextBox.draw(g, font, left, py + 23, right, py + 39, query, "Search...", true, mx, my);

        listTop = py + 43;
        listH = ph - 43 - Ui.PAD - ui.lineH();
        int placeH = ui.lineH() + 6;
        total = 0;
        for (Row r : rows) total += r.hit() == null ? ITEM_H + 2 : placeH;
        scroll = Math.max(0, Math.min(scroll, total - listH));

        int rowRight = right - 7;
        g.enableScissor(left, listTop, right, listTop + listH);
        ui.clip(listTop, listTop + listH);
        int y = listTop - scroll;
        long now = System.currentTimeMillis();
        for (Row r : rows) {
            int h = r.hit() == null ? ITEM_H + 2 : placeH;
            if (y + h > listTop && y < listTop + listH) {
                ItemIndex.Item item = r.found().item();
                if (r.hit() == null) {
                    ui.card(g, left, y, rowRight - left, ITEM_H, false);
                    g.item(ItemStacks.icon(item.key, item.icon, item.skin), left + 3, y + 2);
                    int chipW = ui.chipWidth("+ List");
                    ui.chip(g, mx, my, rowRight - chipW - 3, y + 3, chipW, "+ List", false,
                            () -> Minecraft.getInstance().setScreenAndShow(new ShoppingAddScreen(this, item)));
                    String count = "x" + Text.count(r.found().total());
                    int countX = rowRight - chipW - 9 - ui.width(count);
                    ui.text(g, count, countX, ui.textY(y, ITEM_H), Ui.ACCENT);
                    ui.whole(g, item.name, left + 23, ui.textY(y, ITEM_H), countX - left - 29, Ui.WHITE);
                } else {
                    ItemIndex.Hit hit = r.hit();
                    boolean live = hit.place().live();
                    int chipW = ui.chipWidth("Forget");
                    boolean hover = mx >= left + 14 && mx < rowRight - chipW - 6 && my >= Math.max(y, listTop)
                            && my < Math.min(y + h - 1, listTop + listH);
                    Rounded.fill(g, left + 14, y, rowRight - left - 14, h - 1, 4, hover ? Ui.CARD_HOVER : Ui.CARD);
                    ui.clickable(left + 14, y, rowRight - left - 14, h - 1, () -> show(item, hit));
                    int end = rowRight - 4;
                    if (!live) {
                        ui.chipTinted(g, mx, my, end - chipW, y - 1 + (h - Ui.CHIP_H) / 2, chipW, "Forget", Ui.GRAY,
                                () -> ItemSearchClient.INDEX.forget(hit.placeId()));
                        end -= chipW + 6;
                    }
                    String seen = live ? "now" : ago(now - hit.place().seen);
                    int ty = ui.textY(y, h - 1);
                    ui.textRight(g, seen, end, ty, Ui.GRAY);
                    String n = "x" + Text.count(hit.count());
                    int nx = end - 62 - ui.width(n);
                    ui.text(g, n, nx, ty, Ui.LIGHT);
                    String label = hit.place().label
                            + (hit.place().partial ? " (partial)" : hit.place().unsure ? " (may be off)" : "");
                    ui.whole(g, label, left + 20, ty, nx - left - 26, hover ? Ui.ACCENT : Ui.LIGHT);
                }
            }
            y += h;
        }
        ui.unclip();
        g.disableScissor();
        ui.scrollbar(g, right - 4, listTop, listH, total, scroll);

        if (rows.isEmpty()) {
            ui.whole(g, query.isBlank() ? "Nothing yet. Open your storage, sacks and chests once." : "Nothing matches your search.",
                    left + 4, listTop + 6, right - left - 8, Ui.LIGHT);
        }
        ui.whole(g, footer(now), left + 2, listTop + listH + 3, right - left - 4, Ui.GRAY);
    }

    /** The line under the list: what to know about the sack counts shown, else how the list works. */
    private String footer(long now) {
        boolean partial = false, old = false;
        long silent = now - ItemSearchClient.INDEX.lastSackMessage();
        for (Row r : rows) {
            if (r.hit() == null || r.hit().place().kind != ItemIndex.Kind.SACK) continue;
            partial |= r.hit().place().partial || r.hit().place().unsure;
            old |= silent > OLD_MS && now - r.hit().place().seen > OLD_MS;
        }
        if (old) return "Old sack counts? Turn on Sack Notifications in SkyBlock settings.";
        if (partial) return "Partial: open the sack once for the full count.";
        return "Click a place to light it up. Counts are from when last seen.";
    }

    private void show(ItemIndex.Item item, ItemIndex.Hit hit) {
        onClose();
        ItemSearchClient.show(item, hit);
    }

    static String ago(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return "just now";
        if (s < 3600) return s / 60 + "m ago";
        if (s < 86_400) return s / 3600 + "h ago";
        return s / 86_400 + "d ago";
    }

    @Override
    public void added() {
        super.added();
        minecraft.textInputManager().startTextInput(this);
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        ItemSearchClient.INDEX.flush(System.currentTimeMillis(), true);
        super.removed();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && ui.click(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(total - listH, scroll - (int) (scrollY * ITEM_H)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_BACKSPACE) {
            if (!query.isEmpty()) changed(query.substring(0, query.length() - 1));
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        int cp = event.codepoint();
        if (cp < 32 || cp == 127) return super.charTyped(event);
        if (query.length() < 40) changed(query + new String(Character.toChars(cp)));
        return true;
    }
}
