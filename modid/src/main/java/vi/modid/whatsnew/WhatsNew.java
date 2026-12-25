package vi.modid.whatsnew;

import vi.modid.core.SafeFiles;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Features;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The "What's New" popup. The changelog is assets/modbyvi/whats_new.json, newest first; the popup is
 * one entry per mod version. Release a change by raising mod_version and adding an entry on top.
 */
public final class WhatsNew {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final String RESOURCE = "/assets/modbyvi/whats_new.json";

    public record Entry(String version, String title, List<String> lines) {}

    private static Path file;
    private static List<Entry> entries = List.of(); // newest first
    private static String seenVersion = ""; // the last version the player pressed Skip on
    private static boolean shownThisLaunch;
    private static Screen waiting;
    private static Class<?> firstMenu;
    private static int waited;

    private WhatsNew() {}

    public static void register(Path configDir) {
        file = configDir.resolve("skyhub_whats_new.json");
        entries = loadAll();
        loadSkipped();

        // Custom main menus (FancyMenu, used by SkyBlock Enhanced) may not be the vanilla title screen, so
        // watch for any menu that has stayed up for a moment while no world is open.
        ClientTickEvents.END_CLIENT_TICK.register(WhatsNew::tick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("lodestone").then(ClientCommands.literal("whatsnew").executes(ctx -> {
                    Minecraft.getInstance().schedule(WhatsNew::open);
                    return 1;
                }))));
    }

    private static void tick(Minecraft mc) {
        if (mc.level != null) { waited = 0; return; } // in a world: nothing to check
        if (!pending()) return;
        Screen screen = mc.gui.screen();
        if (mc.getConnection() != null || mc.gui.overlay() != null || screen == null
                || busy(screen) || !isMainMenu(screen)) {
            waited = 0;
            return;
        }
        if (screen != waiting) {
            waiting = screen;
            waited = 0;
            LOGGER.info("What's New is waiting on menu {}", screen.getClass().getName());
        }
        if (++waited < 20) return; // one second, so loading screens that flash past are skipped
        shownThisLaunch = true; // set first, so closing it cannot reopen it
        LOGGER.info("Showing What's New {}", entries.get(0).version());
        mc.setScreenAndShow(new WhatsNewScreen(unseen(), screen));
    }

    /**
     * The title screen, or whatever menu the game first settled on (a custom main menu). Options, server lists and
     * other screens opened from there are left alone.
     */
    private static boolean isMainMenu(Screen screen) {
        if (screen instanceof TitleScreen) {
            firstMenu = TitleScreen.class; // so a screen opened from it is never taken for the main menu
            return true;
        }
        if (firstMenu == null) firstMenu = screen.getClass();
        return screen.getClass() == firstMenu;
    }

    /** Screens that are on the way somewhere, which the popup must not cover. */
    private static boolean busy(Screen screen) {
        String name = screen.getClass().getSimpleName();
        return name.contains("Connect") || name.contains("Loading") || name.contains("Progress")
                || name.contains("Disconnected") || name.contains("Onboarding");
    }

    private static boolean pending() {
        return !shownThisLaunch && !entries.isEmpty() && newer(entries.get(0).version(), seenVersion)
                && Features.MISC_SETTINGS.showWhatsNew.get();
    }

    /** Everything released after the version the player last skipped, newest first. */
    private static List<Entry> unseen() {
        return entries.stream().filter(e -> newer(e.version(), seenVersion)).toList();
    }

    /** True if version a is later than version b, comparing number by number ("0.10.0" is after "0.2.0"). */
    private static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int n = number(x, i), m = number(y, i);
            if (n != m) return n > m;
        }
        return false;
    }

    private static int number(String[] parts, int i) {
        try {
            return i < parts.length ? Integer.parseInt(parts[i].trim()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Opens the full history on demand; closing it goes back to the screen that was open. */
    public static void open() {
        if (entries.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        Screen parent = mc.gui.screen();
        mc.setScreenAndShow(new WhatsNewScreen(entries, parent));
    }

    /** Do not show anything up to this version again. */
    static void skip(String version) {
        seenVersion = version;
        LOGGER.info("What's New skipped up to {}", version);
        if (file == null) return;
        JsonObject root = new JsonObject();
        root.addProperty("seen_version", version);
        try {
            SafeFiles.write(file, root.toString());
        } catch (IOException e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }

    private static void loadSkipped() {
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            JsonElement id = JsonParser.parseReader(r).getAsJsonObject().get("seen_version");
            if (id != null) seenVersion = id.getAsString();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read {}", file, e);
            SafeFiles.backUp(file, LOGGER);
        }
    }

    private static List<Entry> loadAll() {
        try (InputStream in = WhatsNew.class.getResourceAsStream(RESOURCE)) {
            if (in == null) return List.of();
            List<Entry> out = new ArrayList<>();
            for (JsonElement el : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray()) {
                JsonObject o = el.getAsJsonObject();
                List<String> lines = new ArrayList<>();
                for (JsonElement line : o.getAsJsonArray("lines")) lines.add(line.getAsString());
                out.add(new Entry(o.get("version").getAsString(), o.get("title").getAsString(), lines));
            }
            return out;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read the What's New list", e);
            return List.of();
        }
    }
}
