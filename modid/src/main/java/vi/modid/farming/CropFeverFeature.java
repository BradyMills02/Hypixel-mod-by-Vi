package vi.modid.farming;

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
import vi.modid.skyblock.Text;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Crop Fever: an alert and a countdown when Hypixel says you caught Crop Fever ("... CROP FEVER for 60 seconds!",
 * wording from memory, logged by the debug toggle), and a count of fevers this session. Display only.
 */
public class CropFeverFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Pattern SECONDS = Pattern.compile("(?i)for (\\d+) seconds?");

    public final Setting.Bool alert = add(new Setting.Bool("alert", "Big On-Screen Alert", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 45, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 20, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Crop Fever Lines (debug)", false));

    private long until;
    private int fevers;
    private ItemStack icon;

    public CropFeverFeature() {
        super("crop_fever", "Crop Fever Timer",
                "Alert + countdown while Crop Fever is active, and how many you caught this session.",
                Category.FARMING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    public void install() {
        ChatFeed.register((message, overlay) -> {
            if (overlay || !isEnabled()) return;
            String s = Text.strip(message.getString());
            if (!s.toUpperCase(Locale.ROOT).contains("CROP FEVER") || s.contains(":")) return;
            if (debug.get()) LOGGER.info("[crop fever] '{}'", s);
            String u = s.toUpperCase(Locale.ROOT);
            if (u.contains("CURED") || u.contains("ENDED") || u.contains("GONE")) { until = 0; return; }
            Matcher m = SECONDS.matcher(s);
            long secs = m.find() ? Long.parseLong(m.group(1)) : 60;
            until = System.currentTimeMillis() + secs * 1000;
            fevers++;
            if (alert.get()) Alerts.show("CROP FEVER! " + secs + "s", RED, sound.get());
            else if (sound.get()) Alerts.ding(1.4f);
        });
        HudManager.register(new HudWidget("Crop Fever", x, y, scale,
                () -> isEnabled() && System.currentTimeMillis() < until, this::panel)
                .where(HudWidget.Where.GARDEN).when(HudWidget.When.POPUP));
    }

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.GOLDEN_CARROT);
        Panel p = new Panel("Crop Fever", RED, icon);
        long left = preview ? 42_000 : Math.max(0, until - System.currentTimeMillis());
        p.line("Time left", LABEL, "", WHITE, String.format(Locale.ROOT, "%.0fs", left / 1000.0), GOLD);
        p.line("This session", LABEL, "", WHITE, String.valueOf(preview ? 3 : fevers), AQUA);
        return p.build();
    }
}
