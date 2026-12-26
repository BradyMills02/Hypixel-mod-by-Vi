package vi.modid.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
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
import vi.modid.mining.ForgeTimers;
import vi.modid.mining.ForgeTimersFeature;
import vi.modid.misc.BuffTimers;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.TabList;
import vi.modid.skyblock.Text;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/** Reads The Forge menu and the tab list's Forges widget, keeps the slots per SkyBlock profile and draws the panel. */
public final class ForgeTimersClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern PROFILE = Pattern.compile("^Profile ID: ([0-9a-fA-F-]{32,36})$");
    private static final String MENU = "The Forge";
    /** Seconds on a new server, or after closing the menu, before the tab list is believed (it lags behind). */
    private static final int SETTLE_SECONDS = 5, MENU_LAG_SECONDS = 10;

    private static final class Saved {
        String last = "";
        Map<String, ForgeTimers.Profile> profiles = new HashMap<>();
    }

    private static ForgeTimersFeature feature;
    private static Path file;
    private static Saved saved = new Saved();
    private static String written = "";
    private static int ticks, settled, sinceMenu = MENU_LAG_SECONDS;
    private static Object world;
    private static String lastLog = "";

    private ForgeTimersClient() {}

    public static void register(ForgeTimersFeature f, Path configDir) {
        feature = f;
        file = configDir.resolve("skyhub_forge.json");
        Saved read = SafeFiles.readJson(file, GSON, Saved.class, LOGGER);
        if (read != null && read.profiles != null && read.last != null) {
            saved = read;
            saved.profiles.values().removeIf(p -> p == null || p.slots == null);
            saved.profiles.values().forEach(p -> p.slots.values().removeIf(i -> i == null || i.name == null));
        }
        ClientTickEvents.END_CLIENT_TICK.register(ForgeTimersClient::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> save());
        ChatFeed.register((message, overlay) -> {
            if (!overlay) chat(Text.strip(message.getString()).trim());
        });
        HudManager.register(new HudWidget("Forge Timers", f.x, f.y, f.scale,
                () -> f.isEnabled() && !SkyBlockLocation.island().isEmpty() && profile().seen, ForgeTimersClient::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.ALWAYS));
    }

    private static ForgeTimers.Profile profile() {
        return saved.profiles.computeIfAbsent(saved.last, k -> new ForgeTimers.Profile());
    }

    /** Followed even while switched off, so one profile's forge never ends up under another. */
    private static void chat(String line) {
        Matcher m = PROFILE.matcher(line);
        if (!m.matches() || m.group(1).equals(saved.last)) return;
        String id = m.group(1);
        ForgeTimers.Profile unnamed = saved.profiles.remove("");
        if (unnamed != null && unnamed.seen) saved.profiles.putIfAbsent(id, unnamed);
        saved.last = id;
        settled = 0;
        save();
    }

    /** The Alpha server's profiles are copies with the same ID. */
    private static boolean onAlpha() {
        var server = Minecraft.getInstance().getCurrentServer();
        return server != null && server.ip.toLowerCase(Locale.ROOT).contains("alpha");
    }

    private static void tick(Minecraft mc) {
        if (++ticks % 10 != 0) return;
        if (!feature.isEnabled() || mc.player == null || SkyBlockLocation.island().isEmpty() || onAlpha()) {
            settled = 0;
            return;
        }
        // the menu is read twice a second, so a change made just before closing it is still seen
        boolean inMenu = mc.gui.screen() instanceof AbstractContainerScreen<?> screen
                && Text.strip(screen.getTitle().getString()).equals(MENU);
        if (inMenu) {
            readMenu((AbstractContainerScreen<?>) mc.gui.screen());
            sinceMenu = 0;
        }
        if (ticks % 20 != 0) return;
        if (mc.level != world) {
            world = mc.level;
            settled = 0;
        }
        if (settled < SETTLE_SECONDS) {
            settled++;
            return;
        }
        if (!inMenu && sinceMenu++ >= MENU_LAG_SECONDS) readTab(mc);

        List<String> ready = ForgeTimers.newlyReady(profile(), System.currentTimeMillis());
        if (!ready.isEmpty()) {
            if (feature.alert.get()) Alerts.show(ready.size() == 1 ? ready.get(0) + " is ready in the Forge!"
                    : ready.size() + " items are ready in the Forge!", GREEN, true);
            save();
        }
        if (ticks % 600 == 0) save();
    }

    private static void readMenu(AbstractContainerScreen<?> menu) {
        List<Slot> slots = menu.getMenu().slots;
        if (slots.size() < ForgeTimers.FIRST_MENU_SLOT + ForgeTimers.SLOTS + 36) return; // 36 = your own inventory
        long now = System.currentTimeMillis();
        ForgeTimers.Profile p = profile();
        StringBuilder seen = new StringBuilder();
        for (int i = 0; i < ForgeTimers.SLOTS; i++) {
            ItemStack stack = slots.get(ForgeTimers.FIRST_MENU_SLOT + i).getItem();
            if (stack.isEmpty()) continue;
            String name = Text.name(stack);
            List<String> lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().stream()
                    .map(l -> Text.strip(l.getString())).toList();
            ForgeTimers.menuSlot(p, i + 1, name, lore, now);
            if (feature.debug.get()) seen.append(" | ").append(i + 1).append(' ').append(name).append(' ').append(lore);
        }
        log("menu:", seen.toString());
        save();
    }

    private static void readTab(Minecraft mc) {
        List<String> lines = TabList.section(TabList.lines(mc), "Forges", ForgeTimers.SLOTS);
        if (lines.isEmpty()) return; // no widget here: keep what we have
        long now = System.currentTimeMillis();
        ForgeTimers.Profile p = profile();
        for (String line : lines) ForgeTimers.tabLine(p, line, now);
        log("tab:", " | " + String.join(" | ", lines));
    }

    private static HudWidget.Content panel(boolean preview) {
        Panel panel = new Panel("Forge", GOLD, new ItemStack(Items.FURNACE));
        if (preview) {
            panel.line("1 Refined Diamond", LABEL, "", WHITE, "3h 20m", WHITE);
            panel.line("2 Golden Plate", LABEL, "", WHITE, "Ready!", GREEN);
            return panel.build();
        }
        long now = System.currentTimeMillis();
        profile().slots.forEach((slot, item) -> {
            boolean done = item.end <= now;
            panel.line(slot + " " + item.name, LABEL, "", WHITE, done ? "Ready!" : BuffTimers.format(item.end - now),
                    done ? GREEN : WHITE);
        });
        if (panel.isEmpty()) panel.note("Nothing forging", GRAY);
        return panel.build();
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

    /** Only when the lines change, ignoring the ticking numbers. */
    private static void log(String where, String lines) {
        if (!feature.debug.get()) return;
        String key = where + lines.replaceAll("\\d", "");
        if (key.equals(lastLog)) return;
        lastLog = key;
        LOGGER.info("[forge] {}{}", where, lines);
    }
}
