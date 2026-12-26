package vi.modid.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.alerts.Alerts;
import vi.modid.core.SafeFiles;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.misc.BuffTimers;
import vi.modid.misc.BuffTimersFeature;
import vi.modid.mixin.PlayerTabOverlayAccessor;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.TabList;
import vi.modid.skyblock.Text;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/** Reads the cookie and God Potion time, keeps it per SkyBlock profile and draws the panel. */
public final class BuffTimersClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern PROFILE = Pattern.compile("^Profile ID: ([0-9a-fA-F-]{32,36})$");
    private static final Pattern EFFECTS_MENU = Pattern.compile("^(?:\\(\\d+/\\d+\\) )?Active Effects$");
    /** The footer can be half filled just after a server switch, so "no effects" must stay this many seconds. */
    private static final int NO_EFFECTS_SECONDS = 10;

    private static final class Saved {
        String last = "";
        Map<String, BuffTimers.Profile> profiles = new HashMap<>();
    }

    private static BuffTimersFeature feature;
    private static Path file;
    private static Saved saved = new Saved();
    private static String written = "";
    private static long lastTick;
    private static int ticks, noEffects;
    private static boolean cookieWarned, godWarned;
    private static String lastLog = "";

    private BuffTimersClient() {}

    public static void register(BuffTimersFeature f, Path configDir) {
        feature = f;
        file = configDir.resolve("skyhub_buffs.json");
        Saved read = SafeFiles.readJson(file, GSON, Saved.class, LOGGER);
        if (read != null && read.profiles != null && read.last != null) {
            saved = read;
            saved.profiles.values().removeIf(java.util.Objects::isNull);
        }
        ClientTickEvents.END_CLIENT_TICK.register(BuffTimersClient::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> save());
        ChatFeed.register((message, overlay) -> {
            if (!overlay) chat(Text.strip(message.getString()).trim());
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!feature.isEnabled() || !(screen instanceof AbstractContainerScreen<?> menu)) return;
            String title = menu.getTitle().getString();
            boolean effects = EFFECTS_MENU.matcher(title).matches();
            if (!effects && !title.equals("SkyBlock Menu") && !title.equals("Booster Cookie")
                    && !title.equals("Community Shop")) return;
            int[] t = {0};
            // the items arrive after the menu does
            ScreenEvents.afterTick(screen).register(s -> { if (t[0]++ % 10 == 5) menu(menu, effects); });
        });
        HudManager.register(new HudWidget("Cookie & God Potion", f.x, f.y, f.scale,
                () -> f.isEnabled() && !SkyBlockLocation.island().isEmpty() && known(), BuffTimersClient::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.ALWAYS));
    }

    private static BuffTimers.Profile profile() {
        return saved.profiles.computeIfAbsent(saved.last, k -> new BuffTimers.Profile());
    }

    private static boolean known() {
        BuffTimers.Profile p = profile();
        return p.cookieEnd != 0 || p.godLeft != -1;
    }

    private static void chat(String line) {
        Matcher m = PROFILE.matcher(line);
        if (m.matches()) {
            // kept even while switched off, so one profile's time never ends up under another
            String id = m.group(1);
            if (!id.equals(saved.last)) {
                BuffTimers.Profile unnamed = saved.profiles.remove("");
                if (unnamed != null) saved.profiles.putIfAbsent(id, unnamed);
                saved.last = id;
                cookieWarned = godWarned = false;
                noEffects = 0;
                save();
            }
            return;
        }
        if (BuffTimers.chat(profile(), line, System.currentTimeMillis())) {
            log("chat: " + line);
            save();
        }
    }

    private static void menu(AbstractContainerScreen<?> menu, boolean effects) {
        BuffTimers.Profile p = profile();
        long now = System.currentTimeMillis();
        if (effects) {
            // only with the list filtered to God Potion Effects is the time shown the God Potion's
            boolean god = false;
            for (Slot slot : menu.getMenu().slots) {
                if (!Text.name(slot.getItem()).equals("Filter")) continue;
                // the selected filter is marked with an arrow, which may be one of Hypixel's own icon characters
                god = lore(slot.getItem()).stream().anyMatch(l -> l.trim().matches("[▶\\uE000-\\uF8FF] ?God Potion Effects"));
                if (feature.debug.get()) log("effects filter: " + lore(slot.getItem()));
            }
            if (!god || menu.getMenu().slots.size() <= 10) return;
            List<String> lore = lore(menu.getMenu().slots.get(10).getItem());
            if (feature.debug.get()) log("effects menu: " + lore);
            BuffTimers.effectsLore(p, lore);
        } else {
            for (Slot slot : menu.getMenu().slots) {
                if (!Text.name(slot.getItem()).equals("Booster Cookie")) continue;
                List<String> lore = lore(slot.getItem());
                if (feature.debug.get()) log("cookie menu: " + lore);
                BuffTimers.cookieLore(p, lore, now);
            }
        }
    }

    private static List<String> lore(ItemStack stack) {
        return stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().stream()
                .map(l -> Text.strip(l.getString())).toList();
    }

    private static void tick(Minecraft mc) {
        if (++ticks % 20 != 0) return;
        long now = System.currentTimeMillis();
        // capped so a paused or frozen game does not eat the potion's time
        long passed = lastTick == 0 ? 0 : Math.max(0, Math.min(5_000, now - lastTick));
        lastTick = now;
        String island = SkyBlockLocation.island();
        if (mc.player == null || island.isEmpty()) {
            noEffects = 0;
            return;
        }
        BuffTimers.Profile p = profile();
        BuffTimers.play(p, passed, island);
        // switched off: keep counting, but do not read the tab list
        if (!feature.isEnabled()) {
            noEffects = 0;
            warn(p, now);
            if (ticks % 600 == 0) save();
            return;
        }

        Component footer = ((PlayerTabOverlayAccessor) mc.gui.hud.getTabList()).modbyvi$getFooter();
        String text = footer == null ? "" : footer.getString();
        boolean none = BuffTimers.footer(p, text, now);
        boolean widget = false;
        for (String line : TabList.lines(mc)) {
            if (!line.contains("God Potion")) continue;
            widget |= BuffTimers.tabLine(p, line);
            if (feature.debug.get()) log("tab: " + line);
        }
        if (feature.debug.get()) {
            // only when the lines we care about change, ignoring the ticking numbers
            String part = text.lines().map(BuffTimers::clean)
                    .filter(l -> l.contains("Cookie") || l.contains("God Potion") || l.contains("effect") || l.contains("Not active")
                            || BuffTimers.time(l) != null)
                    .reduce("", (a, b) -> a + " | " + b);
            if (!part.replaceAll("\\d", "").equals(lastLog)) {
                lastLog = part.replaceAll("\\d", "");
                log("footer (" + island + "):" + part);
            }
        }
        // effects are switched off in the Catacombs and the Rift, so "no effects" means nothing there
        if (none && !widget && !BuffTimers.godPaused(island) && !island.equalsIgnoreCase("The Rift")) {
            if (++noEffects >= NO_EFFECTS_SECONDS && p.godLeft >= 0) p.godLeft = 0;
        } else {
            noEffects = 0;
        }

        warn(p, now);
        if (ticks % 600 == 0) save();
    }

    private static void warn(BuffTimers.Profile p, long now) {
        boolean on = feature.isEnabled() && feature.alert.get();
        if (BuffTimers.cookieRanOut(p, now) && on) Alerts.show("Your Booster Cookie has run out!", RED, true);
        if (BuffTimers.godRanOut(p) && on) Alerts.show("Your God Potion has run out!", RED, true);
        if (!on) return;
        boolean cookieLow = p.cookieEnd > 0 && p.cookieEnd - now <= feature.cookieHours.get() * 3_600_000;
        if (cookieLow && !cookieWarned) Alerts.show("Booster Cookie is low: " + BuffTimers.format(p.cookieEnd - now), ORANGE, true);
        cookieWarned = cookieLow;
        boolean godLow = p.godLeft > 0 && p.godLeft <= feature.godMinutes.get() * 60_000;
        if (godLow && !godWarned) Alerts.show("God Potion is low: " + BuffTimers.format(p.godLeft), ORANGE, true);
        godWarned = godLow;
    }

    private static void save() {
        String json = GSON.toJson(saved);
        if (json.equals(written)) return;
        try {
            SafeFiles.write(file, json);
            written = json;
        } catch (IOException e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }

    private static void log(String s) {
        if (feature.debug.get()) LOGGER.info("[buffs] {}", s);
    }

    private static HudWidget.Content panel(boolean preview) {
        Panel panel = new Panel("Buffs", PURPLE, new ItemStack(Items.COOKIE));
        BuffTimers.Profile p = profile();
        long now = System.currentTimeMillis();
        long cookie = preview ? 3L * 86_400_000 : p.cookieEnd > 0 ? Math.max(0, p.cookieEnd - now) : p.cookieEnd;
        long god = preview ? 2_700_000 : p.godLeft;
        if (preview || p.cookieEnd != 0) {
            boolean low = cookie <= feature.cookieHours.get() * 3_600_000;
            panel.line("Cookie", LABEL, "", WHITE, cookie > 0 ? BuffTimers.format(cookie) : "Gone",
                    cookie <= 0 ? RED : low ? ORANGE : GREEN);
        }
        if (preview || god != -1) {
            boolean low = god <= feature.godMinutes.get() * 60_000;
            boolean paused = !preview && BuffTimers.godPaused(SkyBlockLocation.island());
            panel.line("God Potion", LABEL, god > 0 && paused ? "paused" : "", GRAY,
                    god > 0 ? BuffTimers.format(god) : "Gone", god <= 0 ? RED : low ? ORANGE : GREEN);
        }
        return panel.build();
    }
}
