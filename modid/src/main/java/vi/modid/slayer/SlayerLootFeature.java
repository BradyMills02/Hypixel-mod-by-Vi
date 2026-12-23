package vi.modid.slayer;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Slayer Loot Tracker: drops from Hypixel's "RARE DROP!" style chat lines while a slayer quest is on the sidebar
 * (or for 30 s after the boss dies), priced from the Bazaar, with bosses per hour and coins per hour.
 *
 * Only chat drop lines count, never inventory changes, so moving items or swapping armour can't add loot.
 * Drop line wording (e.g. "RARE DROP! Foul Flesh (+120% ✯ Magic Find)") is from memory; the debug toggle logs them.
 */
public class SlayerLootFeature extends Feature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    static final Pattern DROP = Pattern.compile(
            "^(?:RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS|RNGESUS INCARNATE|EXTRAORDINARILY RARE)?\\s*DROP!\\s+"
            + "(?:\\((.+?)\\)|(?:(\\d+)x\\s+)?(.+?))\\s*(?:\\(\\+?[\\d,.]+%\\s*✯?\\s*Magic Find\\))?$");
    private static final Pattern KILL = Pattern.compile("^(?:NICE! )?SLAYER BOSS SLAIN!?$");

    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Bool showCoins = add(new Setting.Bool("show_coins", "Show Coin Values", true));
    public final Setting.Slider pauseAfter = add(new Setting.Slider("pause_after", "Pause After No Boss Kill (min, 0=never)", 5, 0, 30, 1));
    public final Setting.Action reset = add(new Setting.Action("reset", "Session Loot", "Reset", this::resetSession));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 40, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Slayer Drop Lines (debug)", false));

    private final ItemPricer pricer = new ItemPricer();
    private final Map<String, Long> drops = new LinkedHashMap<>();
    private int bosses;
    private long sessionStart, lastKill, activeMs, lastTick;
    private boolean questOnSidebar;
    private int ticks;
    private ItemStack icon;

    public SlayerLootFeature() {
        super("slayer_loot", "Slayer Loot Tracker",
                "Slayer drops from the RARE DROP! chat lines, with coin value, bosses/hour and coins/hour.",
                Category.COMBAT, "Slayers");
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }

    public void install(Path configDir) {
        pricer.init(configDir, "skyhub_slayer_prices.json", new LinkedHashMap<>());
        ChatFeed.register((message, overlay) -> {
            if (overlay || !isEnabled()) return;
            onChat(Text.strip(message.getString()));
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!isEnabled() || mc.player == null) return;
            ItemPricer.tickShared();
            tickClock(System.currentTimeMillis());
            if (++ticks % 20 == 0) questOnSidebar = Sidebar.contains(mc, "Slayer Quest");
        });
        HudManager.register(new HudWidget("Slayer Loot", x, y, scale,
                () -> isEnabled() && showPanel.get() && (questOnSidebar || !drops.isEmpty() && System.currentTimeMillis() - lastKill < 300_000),
                this::panel).where(HudWidget.Where.SLAYER).when(HudWidget.When.SLAYER));
    }

    /** Adds to the session time, except while no boss has died for the set number of minutes. The next kill starts it again. */
    private void tickClock(long now) {
        long dt = Math.min(now - lastTick, 5_000);
        lastTick = now;
        if (sessionStart > 0 && !isIdle(now)) activeMs += dt;
    }

    private boolean isIdle(long now) {
        long limit = Math.round(pauseAfter.get()) * 60_000;
        return limit > 0 && now - Math.max(sessionStart, lastKill) > limit;
    }

    void onChat(String s) {
        if (s.contains(":") && !s.contains("DROP!")) return; // player chat
        long now = System.currentTimeMillis();
        if (KILL.matcher(s).matches()) {
            if (now - lastKill > 5_000) { bosses++; if (sessionStart == 0) sessionStart = now; }
            lastKill = now;
            return;
        }
        if (!s.contains("DROP!")) return;
        if (debug.get()) LOGGER.info("[slayer loot] '{}' (quest on sidebar: {})", s, questOnSidebar);
        if (!questOnSidebar && now - lastKill > 30_000) return; // drop not from a slayer boss
        Matcher m = DROP.matcher(s);
        if (!m.matches()) return;
        String name = m.group(1) != null ? m.group(1) : m.group(3);
        long n = m.group(2) != null ? Long.parseLong(m.group(2)) : 1;
        name = name.trim();
        if (name.isEmpty()) return;
        if (sessionStart == 0) sessionStart = now;
        drops.merge(name, n, Long::sum);
    }

    private double value(String name, long n) {
        ItemPricer.Price p = pricer.price(name, true, 0, true);
        return p.known() ? p.each() * n : 0;
    }

    public void resetSession() { drops.clear(); bosses = 0; sessionStart = 0; lastKill = 0; activeMs = 0; }

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.GOLD_INGOT);
        Panel p = new Panel("Slayer Loot", GOLD, icon);
        if (preview) {
            p.line("Foul Flesh", WHITE, "x14", AQUA, "350k", GOLD);
            p.line("Revenant Catalyst", WHITE, "x1", AQUA, "1.2M", GOLD);
            p.divider();
            p.line("Bosses", LABEL, "9", WHITE, "36/h", AQUA);
            p.line("Total", LABEL, "1.5M", GREEN, "6M/h", AQUA);
            p.line("Time", LABEL, "15m 0s", WHITE, "", GRAY);
            return p.build();
        }
        long active = activeMs;
        double total = 0;
        for (Map.Entry<String, Long> e : drops.entrySet()) {
            double v = value(e.getKey(), e.getValue());
            total += v;
            p.line(e.getKey(), WHITE, "x" + Text.count(e.getValue()), AQUA, showCoins.get() && v > 0 ? Text.coins(v) : "", GOLD);
        }
        if (!drops.isEmpty()) p.divider();
        p.line("Bosses", LABEL, String.valueOf(bosses), WHITE, Text.rate(bosses, active, false), AQUA);
        if (showCoins.get() && total > 0) p.line("Total", LABEL, Text.coins(total), GREEN, Text.rate(total, active, true), AQUA);
        if (sessionStart > 0) p.line("Time", LABEL, Text.duration(active), WHITE, isIdle(System.currentTimeMillis()) ? "Paused" : "", GRAY);
        return p.build();
    }
}
