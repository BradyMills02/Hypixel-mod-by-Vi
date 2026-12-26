package vi.modid.tracker;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Profiles;
import vi.modid.core.SafeFiles;

import java.io.IOException;
import java.nio.file.Path;

/** Saves a PeriodLog per SkyBlock profile: at most every 30 seconds, on disconnect and quit, and when you change profile. */
public final class TrackerFiles {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new Gson();

    private TrackerFiles() {}

    /** name: the file, listed in {@link Profiles}. */
    public static <T extends PeriodLog.Pile> void bind(PeriodLog<T> log, String name, Class<T> pile) {
        Runnable exit = () -> {
            log.flush();
            log.save();
        };
        Profiles.store(exit, () -> {
            Path file = Profiles.file(name);
            Periods<T> saved = SafeFiles.readJson(file, GSON, TypeToken.getParameterized(Periods.class, pile).getType(), LOGGER);
            log.bind(saved, () -> {
                synchronized (log) {
                    try { SafeFiles.write(file, GSON.toJson(log.data())); }
                    catch (IOException e) { LOGGER.warn("Could not save {}", file, e); }
                }
            });
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> exit.run());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> exit.run());
    }
}
