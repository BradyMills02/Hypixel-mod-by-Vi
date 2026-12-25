package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

// REMOVE AT FIRST RELEASE (whole file)
/** Shows TEST_CHECKLIST.md (packed into the jar) in the menu look. Nothing is sent anywhere. */
public final class TestChecklistScreen extends Screen {
    private final Screen parent;
    private final List<String> lines;
    private final Ui ui = new Ui();
    private int scroll, maxScroll;

    private TestChecklistScreen(Screen parent) {
        super(Component.literal("Test Checklist"));
        this.parent = parent;
        this.lines = load();
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new TestChecklistScreen(mc.gui.screen()));
    }

    private static List<String> load() {
        try (InputStream in = TestChecklistScreen.class.getResourceAsStream("/TEST_CHECKLIST.md")) {
            if (in != null) return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        } catch (IOException e) {
            // fall through to the message below
        }
        return List.of("The checklist is missing from this build.");
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ui.begin();

        int pw = Math.min(width - 12, 430), ph = Math.min(height - 12, 320);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        int rowH = ui.lineH();
        ui.panel(g, px, py, pw, ph);
        ui.title(g, "Test Checklist", left + 2, py + 9);
        ui.chipRight(g, mx, my, right, py + 5, "Close", this::onClose);
        int top = py + 26, bottom = py + ph - 7;
        g.fill(left, top - 3, right, top - 2, Ui.DIVIDER);

        g.enableScissor(left, top, right - 7, bottom);
        int y = top - scroll;
        for (String line : lines) {
            if (line.isBlank()) {
                y += 4;
                continue;
            }
            boolean heading = line.startsWith("#"), bullet = line.startsWith("- ");
            String text = heading ? line.replaceFirst("^#+ *", "") : bullet ? line.substring(2) : line;
            int x = left + (bullet ? 9 : 2);
            if (heading) y += 3;
            if (bullet) Rounded.fill(g, left + 2, y + (rowH - 4) / 2, 3, 3, 2, Ui.ACCENT);
            for (FormattedCharSequence row : ui.wrap(text, right - 9 - x)) {
                ui.text(g, row, x, y, heading ? Ui.ACCENT : Ui.LIGHT);
                y += rowH;
            }
            y += 2;
        }
        g.disableScissor();
        int total = y + scroll - top;
        maxScroll = Math.max(0, total - (bottom - top));
        scroll = Math.min(scroll, maxScroll);
        ui.scrollbar(g, right - 4, top, bottom - top, total, scroll);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && ui.click(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 18)));
        return true;
    }
}
