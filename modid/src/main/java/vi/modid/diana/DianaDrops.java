package vi.modid.diana;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * The items Diana can drop. A rare drop message or a sack line only counts if its item is on this list, since other
 * mobs and your other gathering send the same messages. What you dug out of a burrow needs no list.
 */
public final class DianaDrops {
    private static final Set<String> NAMES = load();

    private DianaDrops() {}

    public static boolean isDianaItem(String name) { return NAMES.contains(DianaChat.norm(name)); }

    /** Whether a drop message is Diana loot. A book whose enchant the message doesn't name is never counted. */
    public static boolean counts(DianaChat.Event drop) {
        if (DianaChat.norm(drop.item()).equals("enchanted book")) return false;
        return drop.dugOut() || isDianaItem(drop.item());
    }

    private static Set<String> load() {
        Set<String> out = new HashSet<>();
        try (InputStream in = DianaDrops.class.getResourceAsStream("/assets/modbyvi/diana/diana_drops.json")) {
            for (JsonElement e : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("drops")) out.add(DianaChat.norm(e.getAsString()));
        } catch (Exception e) {
            LoggerFactory.getLogger("skyhub").warn("Could not read the Diana drop list", e);
        }
        return out;
    }
}
