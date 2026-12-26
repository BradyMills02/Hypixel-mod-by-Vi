package vi.modid.combat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.alerts.Alerts;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.Text;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Quiver Warning: a big alert when Hypixel says your quiver is running low or empty
 * ("You only have 50 Arrows left in your Quiver!", wording from memory, logged by the debug toggle). Display only.
 */
public class QuiverWarningFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Pattern LEFT = Pattern.compile("(?i)only have ([\\d,]+) .*?arrows? left");

    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Quiver Lines (debug)", false));

    public QuiverWarningFeature() {
        super("quiver_warning", "Quiver Warning",
                "Big alert when your quiver is low or out of arrows.", Category.COMBAT);
    }

    public void install() {
        ChatFeed.register((message, overlay) -> {
            if (overlay || !isEnabled()) return;
            String s = Text.strip(message.getString());
            String l = s.toLowerCase(Locale.ROOT);
            if (!l.contains("quiver") || s.contains(":")) return;
            if (debug.get()) LOGGER.info("[quiver] '{}'", s);
            Matcher m = LEFT.matcher(s);
            if (m.find()) Alerts.show(m.group(1) + " arrows left!", 0xFFFFAA00, sound.get());
            else if (l.contains("empty") || l.contains("run out of") || l.contains("out of arrows") || l.contains("no arrows") || l.contains("any more arrows")) Alerts.show("Quiver empty!", 0xFFFF5555, sound.get());
        });
    }
}
