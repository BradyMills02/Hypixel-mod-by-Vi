package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import vi.modid.client.Chat;
import vi.modid.client.PetWheelClient;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.pets.PetWheelStore;
import vi.modid.skyblock.SkyBlockLocation;

import java.util.Arrays;
import java.util.List;

/**
 * The wheel: six slices, the wheel's name on top, page arrows at the sides and the page below. Click anywhere in a
 * slice's direction to pick its pet; the key that opened it closes the wheel and opens the normal Pets menu.
 */
public class PetWheelScreen extends Screen {
    private static final int SLICES = PetWheelStore.PER_PAGE;
    private static final int SLICE = 0x99181826, SLICE_HOT = 0xB0285578, RING = 0xB0101018;

    /** What the wheel tells whoever has put it over the Pets menu. */
    public interface Host {
        void pick(PetWheelStore.Pet pet);

        void edit();
    }

    private Host host; // null when the wheel is its own screen
    private boolean held = true; // the key that opened the wheel has not been let go yet
    private String again; // the pet whose page was just turned to
    private final KeyMapping key;
    private final Ui ui = new Ui();
    private final List<PetWheelStore.Wheel> wheels;
    private final String island;
    private final ItemStack[] icons = new ItemStack[SLICES];
    private PetWheelStore.Wheel iconsFor;
    private int iconsPage = -1;
    private int page; // counted across every wheel for this island
    private int cx, cy, radius, hole;

    private PetWheelScreen(KeyMapping key, List<PetWheelStore.Wheel> wheels, String island) {
        super(Component.literal("Pet Wheel"));
        this.key = key;
        this.wheels = wheels;
        this.island = island;
    }

    public static void open(KeyMapping key) {
        Minecraft.getInstance().setScreenAndShow(create(key));
    }

    /** A wheel to draw and click over the Pets menu, without being the screen itself. */
    public static PetWheelScreen over(KeyMapping key, Host host) {
        PetWheelScreen wheel = create(key);
        wheel.host = host;
        return wheel;
    }

    public void clickAgain(String petKey) { again = petKey; }

    /** True while the key that opened the wheel is still down, so its repeats are not a second press. */
    public boolean stillHeld() {
        if (held) {
            var bound = KeyMappingHelper.getBoundKeyOf(key);
            held = bound.getType() == InputConstants.Type.KEYBOARD && InputConstants.isKeyDown(bound.getValue());
        }
        return held;
    }

    private static PetWheelScreen create(KeyMapping key) {
        String island = SkyBlockLocation.island();
        if (island.isEmpty()) {
            String map = HypixelLocation.currentMap();
            island = map == null ? "" : map;
        }
        return new PetWheelScreen(key, PetWheelStore.forIsland(island), island);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /** Only a light tint behind the wheel, without the usual blur, so the game stays in view. */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        g.fill(0, 0, width, height, 0x30000008);
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(null);
    }

    private static int pagesOf(PetWheelStore.Wheel w) { return Math.max(1, (w.pets.size() + SLICES - 1) / SLICES); }

    /** Each wheel for this island takes as many pages as its pets need, one wheel after another. */
    private int pages() {
        return Math.max(1, wheels.stream().mapToInt(PetWheelScreen::pagesOf).sum());
    }

    public PetWheelStore.Wheel current() {
        int left = page;
        for (PetWheelStore.Wheel w : wheels) {
            if (left < pagesOf(w)) return w;
            left -= pagesOf(w);
        }
        return null;
    }

    /** Which page of its own wheel is showing. */
    private int pageOfWheel() {
        int left = page;
        for (PetWheelStore.Wheel w : wheels) {
            if (left < pagesOf(w)) return left;
            left -= pagesOf(w);
        }
        return 0;
    }

    private PetWheelStore.Pet petAt(int slice) {
        PetWheelStore.Wheel w = current();
        int i = pageOfWheel() * SLICES + slice;
        return w == null || i >= w.pets.size() ? null : PetWheelStore.pet(w.pets.get(i));
    }

    /** The slice the mouse points towards (0 starts at twelve o'clock, going round), or -1 over the middle. */
    private int sliceAt(double mx, double my) {
        double dx = mx - cx, dy = my - cy;
        if (Math.hypot(dx, dy) < hole) return -1;
        double turn = Math.atan2(dx, -dy) / (Math.PI * 2);
        return (int) ((turn + 1) % 1 * SLICES) % SLICES;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        stillHeld(); // notices the key being let go
        ui.begin();
        cx = width / 2;
        cy = height / 2;
        radius = Math.max(70, Math.min(height / 2 - 34, width / 2 - 56) * 87 / 100);
        hole = radius / 3;

        page = Math.min(page, pages() - 1);
        PetWheelStore.Wheel w = current();
        int hot = sliceAt(mx, my);
        ring(g, hot);

        if (iconsFor != w || iconsPage != page) {
            iconsFor = w;
            iconsPage = page;
            for (int i = 0; i < SLICES; i++) icons[i] = PetWheelClient.icon(petAt(i));
        }
        for (int i = 0; i < SLICES; i++) {
            PetWheelStore.Pet pet = petAt(i);
            double a = (i + 0.5) * Math.PI * 2 / SLICES;
            double r = (radius + hole) / 2.0 + 2;
            int x = cx + (int) Math.round(Math.sin(a) * r), y = cy - (int) Math.round(Math.cos(a) * r);
            int room = radius * 2 / 3;
            if (pet == null) {
                centred(g, "+", x, y - 4, room, Ui.GRAY);
                continue;
            }
            g.pose().pushMatrix();
            g.pose().translate(x - 12, y - 22);
            g.pose().scale(1.5f, 1.5f);
            g.item(icons[i], 0, 0);
            g.pose().popMatrix();
            centred(g, pet.name, x, y + 5, room, Ui.WHITE);
            boolean turned = pet.key.equals(again);
            centred(g, turned ? "Click again" : "Lv " + pet.level, x, y + 5 + ui.lineH(), room,
                    turned ? Ui.ACCENT : Ui.LIGHT);
        }

        // the middle: what you have out
        String out = PetWheelStore.equipped();
        centred(g, "Equipped", cx, cy - ui.lineH(), hole * 2 - 6, Ui.GRAY);
        centred(g, out.isEmpty() ? "None" : out, cx, cy + 1, hole * 2 - 6, Ui.ACCENT);

        // the wheel's name on top
        String name = w == null ? "No wheels yet" : w.name;
        int nameW = Math.max(90, ui.chipWidth(name) + 20);
        ui.chip(g, mx, my, cx - nameW / 2, Math.max(2, cy - radius - 22), nameW, name, false, () -> {});

        int below = Math.min(height - Ui.CHIP_H - 2, cy + radius + 8);
        String pageText = "Page " + (page + 1) + " of " + pages();
        ui.chip(g, mx, my, cx - 40, below, 80, pageText, false, () -> page = (page + 1) % pages());
        ui.chip(g, mx, my, width - 56, below, 50, "Edit", false,
                () -> {
                    if (host != null) host.edit();
                    else minecraft.setScreenAndShow(new PetWheelEditScreen(null, current()));
                });
        if (pages() > 1) {
            int ax = radius + 12;
            ui.chip(g, mx, my, Math.max(2, cx - ax - 18), cy - 7, 18, "<", false,
                    () -> page = (page + pages() - 1) % pages());
            ui.chip(g, mx, my, Math.min(width - 20, cx + ax), cy - 7, 18, ">", false,
                    () -> page = (page + 1) % pages());
        }
        if (PetWheelStore.pets().isEmpty()) {
            centred(g, "Open /pets and look through every page so the wheel learns your pets.", cx, below - 12,
                    width - 16, Ui.LIGHT);
        } else {
            centred(g, key.getTranslatedKeyMessage().getString() + " again: pets menu", 62, below + 3, 116, Ui.GRAY);
        }
    }

    private void centred(GuiGraphicsExtractor g, String s, int x, int y, int maxW, int color) {
        int w = Math.min(ui.width(s), maxW);
        ui.whole(g, s, x - w / 2, y, maxW, color);
    }

    /** The circle, drawn a screen pixel row at a time so the curve and slice edges stay smooth. */
    private void ring(GuiGraphicsExtractor g, int hot) {
        int s = Math.max(1, (int) minecraft.getWindow().getGuiScale());
        int px = cx * s, py = cy * s, outer = radius * s, edge = outer + 4 * s, inner = hole * s, gap = s;
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        double[] cuts = new double[8 + SLICES * 2];
        for (int row = -edge; row < edge; row++) {
            double y = row + 0.5;
            double half = Math.sqrt(Math.max(0, (double) edge * edge - y * y));
            int n = 0;
            cuts[n++] = -half;
            cuts[n++] = half;
            for (double r : new double[] {outer, inner + 3 * s, inner}) {
                if (Math.abs(y) < r) {
                    double x = Math.sqrt(r * r - y * y);
                    cuts[n++] = -x;
                    cuts[n++] = x;
                }
            }
            for (int i = 0; i < SLICES; i++) { // both sides of the gap along each dividing line
                double a = i * Math.PI * 2 / SLICES, sin = Math.sin(a), cos = Math.cos(a);
                if (Math.abs(cos) < 1e-6) continue;
                double onLine = -y * sin / cos, halfGap = gap / Math.abs(cos);
                if (-y / cos < 0) continue; // the line points the other way
                cuts[n++] = Math.max(-half, Math.min(half, onLine - halfGap));
                cuts[n++] = Math.max(-half, Math.min(half, onLine + halfGap));
            }
            Arrays.sort(cuts, 0, n);
            for (int i = 0; i + 1 < n; i++) {
                int from = px + (int) Math.round(cuts[i]), to = px + (int) Math.round(cuts[i + 1]);
                if (to <= from) continue;
                double x = (cuts[i] + cuts[i + 1]) / 2;
                g.fill(from, py + row, to, py + row + 1, colorAt(x, y, outer, inner, s, gap, hot));
            }
        }
        g.pose().popMatrix();
    }

    private static int colorAt(double x, double y, int outer, int inner, int s, int gap, int hot) {
        double r = Math.hypot(x, y);
        if (r < inner) return 0xE0181826; // darker so the crosshair does not show through
        if (r < inner + 3 * s || r > outer) return RING;
        double turn = (Math.atan2(x, -y) / (Math.PI * 2) + 1) % 1;
        double inSlice = turn * SLICES % 1, toLine = Math.min(inSlice, 1 - inSlice) * Math.PI * 2 / SLICES;
        if (r * Math.sin(toLine) < gap) return RING;
        return (int) (turn * SLICES) % SLICES == hot ? SLICE_HOT : SLICE;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (key.matchesMouse(event) && host == null) {
            onClose();
            PetWheelClient.openMenu();
            return true;
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        if (ui.click(event.x(), event.y())) return true;
        int slice = sliceAt(event.x(), event.y());
        if (slice < 0) return true;
        PetWheelStore.Pet pet = petAt(slice);
        if (pet == null) return true;
        if (host != null) {
            host.pick(pet);
            return true;
        }
        onClose();
        // with two pets of one name we cannot tell which is out, so the menu is opened then
        if (pet.name.equals(PetWheelStore.equipped()) && PetWheelStore.pets().values().stream()
                .filter(p -> p.name.equals(pet.name)).count() == 1) Chat.say(pet.name + " is already equipped.");
        else PetWheelClient.choose(pet);
        return true;
    }

    /** The opening key pressed again: close the wheel and show the normal Pets menu. */
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (key.matches(event)) {
            if (stillHeld()) return true;
            onClose();
            PetWheelClient.openMenu();
            return true;
        }
        return super.keyPressed(event);
    }
}
