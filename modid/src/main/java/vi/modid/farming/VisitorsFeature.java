package vi.modid.farming;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.alerts.Alerts;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.TabList;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Garden Visitors: reads the tab list's "Visitors: (N)" widget and lists who is waiting, with the "Next Visitor"
 * timer when Hypixel shows it. Alerts when a new visitor arrives and when the queue is full. Display only.
 * Widget wording is from memory; the debug toggle logs the widget lines when they change.
 */
public class VisitorsFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Pattern HEADER = Pattern.compile("(?i)^\\s*Visitors:?\\s*\\((\\d+)\\).*$");
    private static final Pattern NEXT = Pattern.compile("(?i)^\\s*Next Visitor:?\\s*(.+)$");

    public final Setting.Bool newAlert = add(new Setting.Bool("new_alert", "Alert When a Visitor Arrives", true));
    public final Setting.Bool fullAlert = add(new Setting.Bool("full_alert", "Alert When the Queue Is Full", true));
    public final Setting.Slider max = add(new Setting.Slider("max", "Queue Size Counted as Full", 5, 1, 7, 1));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 80, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Visitor Tab Lines (debug)", false));

    private final List<String> names = new ArrayList<>();
    private int count = -1;
    private String next = "";
    private String lastLog = "";
    private int ticks;
    private ItemStack icon;

    public VisitorsFeature() {
        super("garden_visitors", "Garden Visitors",
                "Lists the visitors waiting in your Garden (from the tab list) and alerts on new arrivals or a full queue.",
                Category.FARMING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    public void install() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        HudManager.register(new HudWidget("Garden Visitors", x, y, scale,
                () -> isEnabled() && SkyBlockLocation.is("Garden") && count >= 0, this::panel)
                .where(HudWidget.Where.GARDEN).when(HudWidget.When.ALWAYS));
    }

    private void tick(Minecraft mc) {
        if (!isEnabled() || mc.player == null || ++ticks % 20 != 0) return;
        if (!SkyBlockLocation.is("Garden")) { count = -1; names.clear(); return; }
        List<String> lines = TabList.lines(mc);
        int newCount = -1;
        List<String> newNames = new ArrayList<>();
        String newNext = "";
        for (int i = 0; i < lines.size(); i++) {
            Matcher h = HEADER.matcher(lines.get(i));
            if (!h.matches()) continue;
            newCount = Integer.parseInt(h.group(1));
            for (String l : TabList.section(lines, "Visitors", 8)) {
                Matcher n = NEXT.matcher(l);
                if (n.matches()) newNext = n.group(1).trim();
                else if (!l.isEmpty() && !l.toLowerCase().startsWith("visitors")) newNames.add(l);
            }
            break;
        }
        if (newNext.isEmpty()) for (String l : lines) { Matcher n = NEXT.matcher(l); if (n.matches()) { newNext = n.group(1).trim(); break; } }
        if (debug.get()) {
            String log = newCount + " " + newNames + " next=" + newNext;
            if (!log.equals(lastLog)) { lastLog = log; LOGGER.info("[visitors] {}", log); }
        }
        if (count >= 0 && newCount > count) {
            int full = (int) Math.round(max.get());
            if (fullAlert.get() && newCount >= full) Alerts.show("Visitor queue full (" + newCount + ")!", GOLD, sound.get());
            else if (newAlert.get()) {
                List<String> arrived = new ArrayList<>(newNames);
                for (String old : names) arrived.remove(old);
                Alerts.show("New visitor" + (arrived.isEmpty() ? "" : ": " + String.join(", ", arrived)), LIME, sound.get());
            }
        }
        count = newCount;
        names.clear();
        names.addAll(newNames);
        next = newNext;
    }

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.WHEAT);
        Panel p = new Panel("Visitors", LIME, icon);
        if (preview) {
            p.line("Waiting", LABEL, "", WHITE, "3 / 5", GOLD);
            p.note("Jacob", WHITE); p.note("Rhys", WHITE); p.note("Duke", WHITE);
            p.line("Next", LABEL, "", WHITE, "2m 10s", AQUA);
            return p.build();
        }
        int full = (int) Math.round(max.get());
        p.line("Waiting", LABEL, "", WHITE, count + " / " + full, count >= full ? RED : GOLD);
        for (String n : names) p.note(n, WHITE);
        if (!next.isEmpty()) p.line("Next", LABEL, "", WHITE, next, AQUA);
        return p.build();
    }
}
