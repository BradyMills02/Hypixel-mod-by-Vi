package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import vi.modid.client.PetWheelClient;
import vi.modid.pets.PetWheelStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Set up the wheels: their names, the islands each shows on, and which pets are on it in what order. */
public class PetWheelEditScreen extends Screen {
    private static final int ROW = 20;

    private final Screen parent;
    private final Ui ui = new Ui();
    private final Map<String, ItemStack> icons = new HashMap<>();
    private PetWheelStore.Wheel wheel;
    private boolean adding, showIslands, naming;
    private int scroll, maxScroll;

    public PetWheelEditScreen(Screen parent, PetWheelStore.Wheel start) {
        super(Component.literal("Edit Pet Wheels"));
        this.parent = parent;
        this.wheel = start != null ? start
                : PetWheelStore.wheels().isEmpty() ? null : PetWheelStore.wheels().get(0);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        PetWheelStore.save();
        minecraft.setScreenAndShow(parent);
    }

    @Override
    public void added() {
        super.added();
        minecraft.textInputManager().startTextInput(this);
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        PetWheelStore.save();
        super.removed();
    }

    private void select(PetWheelStore.Wheel w) {
        wheel = w;
        adding = false;
        naming = false;
        scroll = 0;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ui.begin();
        int pw = Math.min(width - 12, 460), ph = Math.min(height - 12, 320);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        ui.panel(g, px, py, pw, ph);
        ui.title(g, "Edit Pet Wheels", left + 2, py + 9);
        ui.chipRight(g, mx, my, right, py + 5, "Back", this::onClose);

        // one chip per wheel
        int x = left, y = py + 23;
        for (PetWheelStore.Wheel w : PetWheelStore.wheels()) {
            int cw = ui.chipWidth(w.name);
            if (x > left && x + cw > right) { x = left; y += Ui.CHIP_H + Ui.GAP; }
            ui.chip(g, mx, my, x, y, cw, w.name, w == wheel, () -> select(w));
            x += cw + Ui.GAP;
        }
        if (x + ui.chipWidth("+ New") > right) { x = left; y += Ui.CHIP_H + Ui.GAP; }
        ui.chip(g, mx, my, x, y, ui.chipWidth("+ New"), "+ New", false, () -> {
            PetWheelStore.Wheel w = new PetWheelStore.Wheel();
            w.name = "Wheel " + (PetWheelStore.wheels().size() + 1);
            PetWheelStore.wheels().add(w);
            select(w);
        });
        y += Ui.CHIP_H + 6;
        g.fill(left, y, right, y + 1, Ui.DIVIDER);
        y += 5;
        if (wheel == null) {
            ui.text(g, "Press + New to make a wheel.", left + 2, y, Ui.GRAY);
            return;
        }

        // name, islands, delete
        int nameW = Math.min(150, pw / 3);
        boolean overName = mx >= left && mx < left + nameW && my >= y && my < y + Ui.CHIP_H;
        Rounded.fill(g, left, y, nameW, Ui.CHIP_H, 5, naming ? Ui.ACCENT : overName ? Ui.BTN_HOVER : Ui.DIVIDER);
        Rounded.fill(g, left + 1, y + 1, nameW - 2, Ui.CHIP_H - 2, 4, Ui.CARD);
        ui.whole(g, wheel.name + (naming ? "_" : ""), left + 5, y + 3, nameW - 10, Ui.WHITE);
        ui.clickable(left, y, nameW, Ui.CHIP_H, () -> naming = true);
        String islands = "Islands: " + wheel.islands.size() + (showIslands ? " \u25b2" : " \u25bc");
        ui.chip(g, mx, my, left + nameW + 4, y, ui.chipWidth(islands), islands, showIslands,
                () -> { showIslands = !showIslands; adding = false; scroll = 0; });
        ui.chipRight(g, mx, my, right, y, "Delete wheel", () -> {
            PetWheelStore.wheels().remove(wheel);
            select(PetWheelStore.wheels().isEmpty() ? null : PetWheelStore.wheels().get(0));
        });
        y += Ui.CHIP_H + 6;

        if (showIslands) {
            ui.text(g, "Shows on these islands:", left + 2, y, Ui.GRAY);
            y += ui.lineH() + 2;
            x = left;
            for (String island : PetWheelStore.ISLANDS) {
                int cw = ui.chipWidth(island);
                if (x > left && x + cw > right) { x = left; y += Ui.CHIP_H + Ui.GAP; }
                boolean on = wheel.islands.contains(island);
                ui.chip(g, mx, my, x, y, cw, island, on, () -> {
                    if (!wheel.islands.remove(island)) wheel.islands.add(island);
                });
                x += cw + Ui.GAP;
            }
            return;
        }

        String heading = adding ? "Click a pet to add it:" : "Pets on this wheel (6 to a page):";
        ui.text(g, heading, left + 2, y + 3, Ui.GRAY);
        ui.chipRight(g, mx, my, right, y, adding ? "Done" : "+ Add pet", () -> { adding = !adding; scroll = 0; });
        y += Ui.CHIP_H + 4;

        List<String> keys = new ArrayList<>();
        if (adding) {
            for (String key : PetWheelStore.pets().keySet()) if (!wheel.pets.contains(key)) keys.add(key);
            keys.sort((a, b) -> {
                PetWheelStore.Pet p = PetWheelStore.pet(a), q = PetWheelStore.pet(b);
                int byName = p.name.compareToIgnoreCase(q.name);
                return byName != 0 ? byName : q.level - p.level;
            });
        } else {
            keys.addAll(wheel.pets);
        }
        int bottom = py + ph - 6, view = bottom - y, total = keys.size() * ROW;
        maxScroll = Math.max(0, total - view);
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        if (keys.isEmpty()) {
            ui.whole(g, PetWheelStore.pets().isEmpty() ? "No pets learned yet. Open /pets and look through every page."
                    : adding ? "Every pet you have is already on this wheel." : "Nothing on this wheel yet.",
                    left + 2, y + 4, right - left - 4, Ui.LIGHT);
            return;
        }
        int rowRight = right - 7;
        g.enableScissor(left, y, right, bottom);
        for (int i = 0; i < keys.size(); i++) {
            int ry = y - scroll + i * ROW;
            if (ry + ROW <= y || ry >= bottom) continue;
            String key = keys.get(i);
            PetWheelStore.Pet pet = PetWheelStore.pet(key);
            boolean whole = ry >= y && ry + ROW - 2 <= bottom; // half hidden rows cannot be clicked
            ui.card(g, left, ry, rowRight - left, ROW - 2, adding && whole && mx >= left && mx < rowRight
                    && my >= ry && my < ry + ROW - 2);
            g.item(icons.computeIfAbsent(key, k -> PetWheelClient.icon(pet)), left + 3, ry + 1);
            String label = pet == null ? "Unknown pet" : pet.name + "  Lv " + pet.level;
            ui.whole(g, label, left + 24, ry + 5, rowRight - left - 140, Ui.WHITE);
            if (!whole) continue;
            if (adding) {
                ui.clickable(left, ry, rowRight - left, ROW - 2, () -> wheel.pets.add(key));
                continue;
            }
            int index = i, bx = ui.chipRight(g, mx, my, rowRight - 2, ry + 2, "Remove",
                    () -> wheel.pets.remove(index));
            bx = ui.chipRight(g, mx, my, bx - 3, ry + 2, "Down", () -> move(index, 1));
            ui.chipRight(g, mx, my, bx - 3, ry + 2, "Up", () -> move(index, -1));
        }
        g.disableScissor();
        ui.scrollbar(g, right - 4, y, view, total, scroll);
    }

    private void move(int index, int by) {
        int to = index + by;
        if (to >= 0 && to < wheel.pets.size()) Collections.swap(wheel.pets, index, to);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            naming = false;
            if (ui.click(event.x(), event.y())) return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (naming && wheel != null && event.isAllowedChatCharacter() && wheel.name.length() < 20) {
            wheel.name += event.codepointAsString();
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (naming && wheel != null) {
            if (event.key() == InputConstants.KEY_BACKSPACE) {
                if (!wheel.name.isEmpty()) wheel.name = wheel.name.substring(0, wheel.name.length() - 1);
                return true;
            }
            if (event.key() == InputConstants.KEY_ESCAPE || event.key() == InputConstants.KEY_RETURN) {
                naming = false;
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * ROW)));
        return true;
    }
}
