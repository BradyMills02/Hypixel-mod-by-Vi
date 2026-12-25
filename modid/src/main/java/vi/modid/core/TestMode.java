package vi.modid.core;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

// REMOVE AT FIRST RELEASE (whole file)
/**
 * One switch that turns every debug log on. Debug settings are the on/off settings with "debug" in their id (plus
 * "route_log"); while this is on they read as on, and what the player saved for each of them is left alone.
 */
public final class TestMode {
    private static boolean announced;

    private TestMode() {}

    public static boolean on() {
        return Features.MOD_SETTINGS != null && Features.MOD_SETTINGS.testMode.saved();
    }

    static boolean isDebugSetting(String id) {
        return id.contains("debug") || id.equals("route_log");
    }

    /** Marks in logs/latest.log where testing started and stopped, so it is easy to find. */
    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (on() == announced) return;
            announced = on();
            String version = FabricLoader.getInstance().getModContainer("modbyvi")
                    .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
            LoggerFactory.getLogger("skyhub").info("[vi-test] Test Mode {} (version {})", announced ? "ON" : "OFF", version);
        });
    }
}
