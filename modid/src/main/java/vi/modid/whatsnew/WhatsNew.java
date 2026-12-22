package vi.modid.whatsnew;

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
 * keyed on the newest entry's id (not the mod version), so add a new id to show it again.
 */
public final class WhatsNew {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final String RESOURCE = "/assets/modbyvi/whats_new.json";

    public record Entry(String id, String title, List<String> lines) {}

    private static Path file;
    private static Entry newest; // null if the changelog could not be read
    private static String skippedId = "";
    private static boolean shownThisLaunch;
    private static Screen waiting;
    private static Class<?> firstMenu;
    private static int waited;

    private WhatsNew() {}

    public static void register(Path configDir) {
        file = configDir.resolve("skyhub_whats_new.json");
        newest = loadNewest();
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
        if (!pending()) return;
        Screen screen = mc.gui.screen();
        if (mc.level != null || mc.getConnection() != null || mc.gui.overlay() != null || screen == null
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
        LOGGER.info("Showing What's New {}", newest.id());
        mc.setScreenAndShow(new WhatsNewScreen(newest, screen));
    }

    /**
     * The title screen, or whatever menu the game first settled on (a custom main menu). Options, server lists and
     * other screens opened from there are left alone.
     */
    private static boolean isMainMenu(Screen screen) {
        if (screen instanceof TitleScreen) return true;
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
        return !shownThisLaunch && newest != null && !newest.id().equals(skippedId)
                && Features.MISC_SETTINGS.showWhatsNew.get();
    }

    /** Opens the popup on demand; closing it goes back to the screen that was open. */
    public static void open() {
        if (newest == null) return;
        Minecraft mc = Minecraft.getInstance();
        Screen parent = mc.gui.screen();
        mc.setScreenAndShow(new WhatsNewScreen(newest, parent));
    }

    /** Never show this update's popup on its own again. */
    static void skip(String id) {
        skippedId = id;
        LOGGER.info("What's New skipped for {}", id);
        if (file == null) return;
        JsonObject root = new JsonObject();
        root.addProperty("skipped_id", id);
        try (Writer w = Files.newBufferedWriter(file)) {
            w.write(root.toString());
        } catch (IOException e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }

    private static void loadSkipped() {
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            JsonElement id = JsonParser.parseReader(r).getAsJsonObject().get("skipped_id");
            if (id != null) skippedId = id.getAsString();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read {}", file, e);
        }
    }

    private static Entry loadNewest() {
        try (InputStream in = WhatsNew.class.getResourceAsStream(RESOURCE)) {
            if (in == null) return null;
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonArray().get(0).getAsJsonObject();
            List<String> lines = new ArrayList<>();
            for (JsonElement line : o.getAsJsonArray("lines")) lines.add(line.getAsString());
            return new Entry(o.get("id").getAsString(), o.get("title").getAsString(), lines);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read the What's New list", e);
            return null;
        }
    }
}
