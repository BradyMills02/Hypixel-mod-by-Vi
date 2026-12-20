package vi.modid.items;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Sack Pickup Log: the items Hypixel's "[Sacks]" messages say went into (or out of) your sacks, shown as a short
 * list that fades after a while, so you can turn the sack chat spam off and still see what you picked up.
 * Reads the message's hover text (one hover per "Added" / "Removed" part). Display only.
 */
public class SackLogFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Pattern SIGNED = Pattern.compile("^\\s*([+-])\\s*([\\d,]+)\\s+(.+?)\\s*(?:\\(.*\\))?$");

    public final Setting.Slider seconds = add(new Setting.Slider("seconds", "Keep Each Line For (s)", 30, 5, 120, 5));
    public final Setting.Slider maxLines = add(new Setting.Slider("max_lines", "Most Lines Shown", 8, 3, 20, 1));
    public final Setting.Bool removed = add(new Setting.Bool("removed", "Show Items Taken Out Too", false));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 80, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 60, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Sack Hover Text (debug)", false));

    private record Entry(long amount, long at) {}
    private final Map<String, Entry> recent = new LinkedHashMap<>();
    private ItemStack icon;

    public SackLogFeature() {
        super("sack_log", "Sack Pickup Log",
                "Short fading list of what went into your sacks, from the [Sacks] messages (works even if you hide them).",
                Category.ITEMS_PETS);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    public void install() {
        ChatFeed.register((message, overlay) -> {
            if (overlay || !isEnabled()) return;
            String s = Text.strip(message.getString());
            if (!s.startsWith("[Sacks]")) return;
            String hover = Text.allHoverText(message);
            if (debug.get()) LOGGER.info("[sack log] '{}' hover={}", s, hover == null ? "none" : hover.replace('\n', '|'));
            if (hover != null) add(hover);
        });
        HudManager.register(new HudWidget("Sack Pickup Log", x, y, scale,
                () -> isEnabled() && hasLines(), this::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.POPUP));
    }

    private void add(String hover) {
        long now = System.currentTimeMillis();
        for (String line : hover.split("\\R")) {
            Matcher m = SIGNED.matcher(Text.strip(line));
            if (!m.matches()) continue;
            boolean gain = m.group(1).equals("+");
            if (!gain && !removed.get()) continue;
            long n;
            try { n = Long.parseLong(m.group(2).replace(",", "")); } catch (NumberFormatException e) { continue; }
            String name = m.group(3).trim();
            Entry old = recent.remove(name); // re-insert so the newest line goes to the bottom
            long sum = (old != null && now - old.at() < seconds.get() * 1000 ? old.amount() : 0) + (gain ? n : -n);
            recent.put(name, new Entry(sum, now));
        }
    }

    private boolean hasLines() {
        long cutoff = System.currentTimeMillis() - (long) (seconds.get() * 1000);
        recent.values().removeIf(e -> e.at() < cutoff);
        return !recent.isEmpty();
    }

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.BUNDLE);
        Panel p = new Panel("Sacks", ORANGE, icon);
        if (preview) {
            p.line("Enchanted Fig Log", WHITE, "", WHITE, "+3", GREEN);
            p.line("Fig Log", WHITE, "", WHITE, "+412", GREEN);
            p.line("Sulphur", WHITE, "", WHITE, "+64", GREEN);
            return p.build();
        }
        List<Map.Entry<String, Entry>> all = new ArrayList<>(recent.entrySet());
        int max = (int) Math.round(maxLines.get());
        for (int i = Math.max(0, all.size() - max); i < all.size(); i++) {
            long a = all.get(i).getValue().amount();
            if (a == 0) continue;
            p.line(all.get(i).getKey(), WHITE, "", WHITE, (a > 0 ? "+" : "") + Text.count(a), a > 0 ? GREEN : RED);
        }
        return p.isEmpty() ? null : p.build();
    }
}
