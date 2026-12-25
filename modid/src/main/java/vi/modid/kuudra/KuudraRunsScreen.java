package vi.modid.kuudra;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.client.gui.Ui;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Best and average per tier, then your last 50 Kuudra runs. Opened from the Kuudra Run settings. */
public class KuudraRunsScreen extends Screen {
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH);
    private static final int GOLD = 0xFFFFD54F;

    private final Screen parent;
    private final KuudraRunStore store;
    private final Ui ui = new Ui();
    private int scroll;

    private KuudraRunsScreen(Screen parent, KuudraRunStore store) {
        super(Component.literal("Kuudra Runs"));
        this.parent = parent;
        this.store = store;
    }

    static void open(KuudraRunStore store) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new KuudraRunsScreen(mc.gui.screen(), store));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { Minecraft.getInstance().setScreenAndShow(parent); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ui.begin();
        int pw = Math.min(width - 12, 460), ph = Math.min(height - 12, 340);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        ui.title(g, "Kuudra Runs", left + 2, py + 9);
        ui.chipRight(g, mx, my, right, py + 5, "Back", this::onClose);
        scroll = ui.table(g, mx, my, lines(), left, right, py + 24, py + ph - 6, scroll);
    }

    private List<Ui.Line> lines() {
        List<Ui.Line> out = new ArrayList<>();
        if (store.runs().isEmpty()) {
            out.add(line(Ui.Kind.TEXT, Ui.GRAY, "No runs yet."));
            return out;
        }
        out.add(new Ui.Line(Ui.Kind.STRONG, new String[]{"Tier", "Best", "Average", "Done", "Failed", "Left"},
                new int[]{Ui.ACCENT}));
        for (String name : KuudraRunStore.TIER_ORDER) {
            KuudraRunStore.Tier t = store.tier(name);
            if (t == null) continue;
            out.add(new Ui.Line(Ui.Kind.CARD, new String[]{tierName(name), time(t.bestMs), time(t.average()),
                    String.valueOf(t.done), String.valueOf(t.failed), String.valueOf(t.left)},
                    new int[]{Ui.WHITE, GOLD, Ui.LIGHT, Ui.GREEN, Ui.RED, Ui.GRAY}));
            StringBuilder best = new StringBuilder();
            for (String phase : KuudraLogic.PHASES) {
                long ms = store.best(name, phase);
                if (ms > 0) best.append(best.isEmpty() ? "Best phases: " : ", ").append(phase).append(' ').append(time(ms));
            }
            if (!best.isEmpty()) out.add(line(Ui.Kind.TEXT, Ui.GRAY, best.toString()));
        }
        out.add(new Ui.Line(Ui.Kind.BLANK, new String[]{""}, new int[]{Ui.GRAY}));
        out.add(new Ui.Line(Ui.Kind.STRONG, new String[]{"Last runs", "Tier", "Result", "Time"}, new int[]{Ui.ACCENT}));
        for (KuudraRunStore.Run r : store.runs()) {
            boolean done = r.outcome.equals("done");
            out.add(new Ui.Line(Ui.Kind.CARD, new String[]{WHEN.format(Instant.ofEpochMilli(r.at).atZone(ZoneId.systemDefault())),
                    tierName(r.tier), done ? "Done" : r.outcome.equals("failed") ? "Failed" : "Left", time(r.ms)},
                    new int[]{Ui.LIGHT, Ui.WHITE, done ? Ui.GREEN : r.outcome.equals("failed") ? Ui.RED : Ui.GRAY, GOLD}));
        }
        return out;
    }

    private static Ui.Line line(Ui.Kind kind, int color, String text) {
        return new Ui.Line(kind, new String[]{text}, new int[]{color});
    }

    private static String tierName(String t) { return t.equals("?") ? "Unknown" : t; }

    private static String time(long ms) { return ms > 0 ? KuudraLogic.time(ms) : "-"; }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && ui.click(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll -= (int) (scrollY * 14);
        return true;
    }
}
