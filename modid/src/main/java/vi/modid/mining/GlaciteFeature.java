package vi.modid.mining;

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
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.Text;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Glacite Tunnels helper: shows your Cold from the sidebar ("Cold: -42❄") with a warning before it gets you
 * kicked out at -100, and an alert when Hypixel says you found a Glacite Mineshaft. Counts mineshafts this session.
 * Wording is from memory; the debug toggle logs the Cold line and any chat line mentioning a mineshaft.
 */
public class GlaciteFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Pattern COLD = Pattern.compile("(?i)^Cold:\\s*-?([\\d,]+)");

    public final Setting.Slider warnAt = add(new Setting.Slider("warn_at", "Warn at Cold", 75, 10, 99, 1));
    public final Setting.Bool coldAlert = add(new Setting.Bool("cold_alert", "Cold Warning", true));
    public final Setting.Bool shaftAlert = add(new Setting.Bool("shaft_alert", "Mineshaft Found Alert", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 55, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Cold & Mineshaft Lines (debug)", false));

    private int cold = -1;
    private boolean warned;
    private int shafts;
    private long lastShaft;
    private int ticks;
    private ItemStack icon;

    public GlaciteFeature() {
        super("glacite", "Glacite Cold & Mineshafts",
                "Cold meter with a warning before -100 kicks you out, plus a Glacite Mineshaft found alert and count.",
                Category.MINING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    public void install() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ChatFeed.register((message, overlay) -> {
            if (overlay || !isEnabled()) return;
            String s = Text.strip(message.getString());
            String l = s.toLowerCase(Locale.ROOT);
            if (!l.contains("mineshaft") || s.contains(":")) return;
            if (debug.get()) LOGGER.info("[glacite] chat '{}'", s);
            if (!(l.contains("found") || l.contains("discovered") || l.contains("portal"))) return;
            long now = System.currentTimeMillis();
            if (now - lastShaft < 10_000) return;
            lastShaft = now;
            shafts++;
            if (shaftAlert.get()) Alerts.show("Glacite Mineshaft!", AQUA, sound.get());
        });
        HudManager.register(new HudWidget("Glacite Cold", x, y, scale,
                () -> isEnabled() && cold >= 0, this::panel)
                .where(HudWidget.Where.MINING).when(HudWidget.When.MINING));
    }

    private void tick(Minecraft mc) {
        if (!isEnabled() || mc.player == null || ++ticks % 10 != 0) return;
        int found = -1;
        for (String line : Sidebar.lines(mc)) {
            Matcher m = COLD.matcher(line);
            if (m.find()) {
                found = Integer.parseInt(m.group(1).replace(",", ""));
                if (debug.get() && found != cold) LOGGER.info("[glacite] sidebar '{}'", line);
                break;
            }
        }
        cold = found;
        if (cold < 0) { warned = false; return; }
        int at = (int) Math.round(warnAt.get());
        if (cold >= at && !warned) {
            warned = true;
            if (coldAlert.get()) Alerts.show("Cold " + -cold + "❄ - warm up!", AQUA, sound.get());
        } else if (cold < at - 10) warned = false;
    }

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.PACKED_ICE);
        Panel p = new Panel("Glacite", AQUA, icon);
        int c = preview ? 42 : cold;
        int at = (int) Math.round(warnAt.get());
        p.line("Cold", LABEL, "", WHITE, "-" + c + "❄ / -100", c >= at ? RED : c >= at / 2 ? GOLD : WHITE);
        if (preview || shafts > 0) p.line("Mineshafts", LABEL, "", WHITE, String.valueOf(preview ? 2 : shafts), AQUA);
        return p.build();
    }
}
