package vi.modid.core;

import com.google.gson.Gson;
import org.slf4j.Logger;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Reading and writing the mod's saved files without losing what was in them. */
public final class SafeFiles {
    private SafeFiles() {}

    /** Writes a temp file beside the target, then swaps it in, so a crash mid write cannot leave half a file. */
    public static void write(Path file, String text) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Keeps a copy of a file we could not read as name.bad, before the next save writes over it. */
    public static void backUp(Path file, Logger log) {
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.warn("Could not back up {}", file, e);
        }
    }

    /** The parsed file, or null if it is missing or damaged (a damaged one is kept as .bad). */
    public static <T> T readJson(Path file, Gson gson, Type type, Logger log) {
        if (!Files.exists(file)) return null;
        try {
            return gson.fromJson(Files.readString(file, StandardCharsets.UTF_8), type);
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read {}, keeping a copy as .bad", file, e);
            backUp(file, log);
            return null;
        }
    }
}
