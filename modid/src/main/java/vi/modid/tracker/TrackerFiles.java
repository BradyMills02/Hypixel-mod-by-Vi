package vi.modid.tracker;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.SafeFiles;

import java.io.IOException;
import java.nio.file.Path;

/** Saves a PeriodLog to config/: at most every 30 seconds, and on disconnect and quit. */
public final class TrackerFiles {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new Gson();

    private TrackerFiles() {}

    public static <T extends PeriodLog.Pile> void bind(PeriodLog<T> log, Path file, Class<T> pile) {
        Periods<T> saved = SafeFiles.readJson(file, GSON, TypeToken.getParameterized(Periods.class, pile).getType(), LOGGER);
        Runnable save = () -> {
            synchronized (log) {
                try { SafeFiles.write(file, GSON.toJson(log.data())); }
                catch (IOException e) { LOGGER.warn("Could not save {}", file, e); }
            }
        };
        log.bind(saved, save);
        Runnable exit = () -> {
            log.flush();
            save.run();
        };
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> exit.run());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> exit.run());
    }
}
