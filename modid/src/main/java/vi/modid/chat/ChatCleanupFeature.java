package vi.modid.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Hides common SkyBlock chat spam, each kind on its own switch, plus your own phrases from
 * config/skyhub_chat_filters.txt (one per line, any line containing it is hidden). Only hides lines from your own chat
 * window; nothing is sent to the server. Sack messages are never hidden because the trackers read them.
 */
public class ChatCleanupFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");

    public record Rule(String id, Setting.Bool toggle, Pattern pattern) {}

    private final List<Rule> rules = new ArrayList<>();
    public final Setting.Bool abilityDamage = rule("hide_ability_damage", "Ability Damage ('Your Implosion hit 3 enemies...')", true,
            "^Your .+ hit [\\d,]+ enem(?:y|ies) for [\\d,.]+ damage\\.?$");
    public final Setting.Bool cooldown = rule("hide_cooldown", "Ability Cooldown ('This ability is on cooldown...')", true,
            "^This ability is (?:currently )?on cooldown for .*$");
    public final Setting.Bool blocksInWay = rule("hide_blocks_in_way", "'There are blocks in the way!'", true,
            "^There are blocks in the way!?$");
    public final Setting.Bool notEnoughMana = rule("hide_mana", "'You do not have enough mana...'", false,
            "^You do not have enough mana to do this!?$|^Not enough mana!?.*$");
    public final Setting.Bool killCombo = rule("hide_kill_combo", "Kill Combo Lines", true,
            "^\\+\\d+ Kill Combo.*$|^Your Kill Combo has expired!.*$");
    public final Setting.Bool watchdog = rule("hide_watchdog", "Watchdog Announcements", true,
            "^\\[WATCHDOG ANNOUNCEMENT]$|^Watchdog has banned [\\d,]+ players? in the last 7 days\\.?$"
                    + "|^Staff have banned an additional [\\d,]+ in the last 7 days\\.?$|^Blacklisted modifications are a bannable offense!?$");
    public final Setting.Bool friendJoin = rule("hide_friend_join", "Friend / Guild Joined & Left", false,
            "^(?:Friend|Guild) > \\w{1,16} (?:joined|left)\\.$");
    public final Setting.Bool lobbyJoin = rule("hide_lobby_join", "'[MVP++] X joined the lobby!'", true,
            "^.*joined the lobby!.*$");
    public final Setting.Bool profileInfo = rule("hide_profile_info", "'You are playing on profile...' / Profile ID", false,
            "^You are playing on profile: .*$|^Profile ID: .*$");
    public final Setting.Bool custom = add(new Setting.Bool("custom", "Also Hide My Phrases (skyhub_chat_filters.txt)", true));
    public final Setting.Action reload = add(new Setting.Action("reload", "Reload My Phrases File", "Reload", this::loadCustom));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Hidden Lines (debug)", false));

    private final List<String> phrases = new ArrayList<>();
    private Path file;
    public int hiddenThisSession;

    public ChatCleanupFeature() {
        super("chat_cleanup", "Chat Cleanup",
                "Hides ability-damage, cooldown, kill combo, Watchdog and other spam lines, plus phrases you add.",
                Category.SOCIAL, "Chat");
    }

    private Setting.Bool rule(String id, String name, boolean def, String regex) {
        Setting.Bool b = add(new Setting.Bool(id, "Hide " + name, def));
        rules.add(new Rule(id, b, Pattern.compile(regex)));
        return b;
    }

    public void init(Path configDir) {
        file = configDir.resolve("skyhub_chat_filters.txt");
        try {
            if (!Files.exists(file)) {
                Files.writeString(file, """
                        # Lodestone - Chat Cleanup: your own phrases.
                        # One phrase per line. Any chat line that contains it (capital letters ignored) is hidden.
                        # Lines starting with # are notes. Save the file, then press "Reload" in the menu.
                        # Example (remove the # to use it):
                        # Your Auto Recombobulator
                        """, StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            LOGGER.warn("Could not create {}", file, e);
        }
        loadCustom();
    }

    public void loadCustom() {
        phrases.clear();
        if (file == null || !Files.exists(file)) return;
        try {
            for (String l : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String t = l.trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                phrases.add(t.toLowerCase(Locale.ROOT));
            }
        } catch (Exception e) {
            LOGGER.warn("Could not read {}", file, e);
        }
    }

    /** The rule id that hides this plain chat line, or null to keep it. */
    public String hideReason(String plain) {
        if (!isEnabled() || plain.isEmpty()) return null;
        if (plain.startsWith("[Sacks]")) return null; // trackers need these
        for (Rule r : rules) if (r.toggle().get() && r.pattern().matcher(plain).matches()) return r.id();
        if (custom.get() && !phrases.isEmpty()) {
            String low = plain.toLowerCase(Locale.ROOT);
            for (String p : phrases) if (low.contains(p)) return "custom: " + p;
        }
        return null;
    }
}
