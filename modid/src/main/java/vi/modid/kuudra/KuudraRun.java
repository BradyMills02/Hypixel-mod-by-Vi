package vi.modid.kuudra;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.Text;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Feeds {@link KuudraLogic} from the game: chat, the sidebar, the player's height and server changes. It only reads.
 * It runs even with the Kuudra Run panel switched off, so other Kuudra trackers still hear when a run ends.
 */
public final class KuudraRun {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Pattern ICONS = Pattern.compile("[\\uE000-\\uF8FF] ?");

    /** Told when a run ends. ms is 0 if the start was not seen; completed is false when the run failed. */
    public interface EndListener {
        void ended(String tier, long ms, boolean completed);
    }

    private static final List<EndListener> END = new CopyOnWriteArrayList<>();
    private static final List<Consumer<KuudraLogic.Result>> RESULTS = new CopyOnWriteArrayList<>();
    private static final KuudraLogic LOGIC = new KuudraLogic(KuudraRun::ended);

    private static BooleanSupplier debug = () -> false;
    private static Runnable reminder = () -> {};
    private static Object lastLevel;
    private static String lastMap;
    private static int ticks;

    private KuudraRun() {}

    public static void onEnd(EndListener l) { END.add(l); }

    static void onResult(Consumer<KuudraLogic.Result> l) { RESULTS.add(l); }
    static void onChestReminder(Runnable r) { reminder = r; }
    static void setDebug(BooleanSupplier d) { debug = d; }
    static KuudraLogic logic() { return LOGIC; }

    public static void register() {
        ChatFeed.register((message, overlay) -> {
            if (!overlay) chat(ICONS.matcher(Text.strip(message.getString())).replaceAll("").trim());
        });
        ClientTickEvents.END_CLIENT_TICK.register(KuudraRun::tick);
    }

    private static void ended(KuudraLogic.Result r) {
        for (Consumer<KuudraLogic.Result> l : RESULTS) {
            try { l.accept(r); }
            catch (RuntimeException e) { LOGGER.warn("[kuudra] result listener failed", e); }
        }
        if (r.outcome() == KuudraLogic.Outcome.LEFT) return;
        for (EndListener l : END) {
            try { l.ended(r.tier(), r.ms(), r.outcome() == KuudraLogic.Outcome.COMPLETED); }
            catch (RuntimeException e) { LOGGER.warn("[kuudra] end listener failed", e); }
        }
    }

    private static void chat(String line) {
        boolean trigger = KuudraLogic.isTrigger(line);
        if (trigger) look(Minecraft.getInstance());
        boolean used = LOGIC.chat(line, System.currentTimeMillis());
        // player chat is never logged
        if (debug.getAsBoolean() && !line.isEmpty() && !KuudraLogic.isPlayerChat(line)
                && LOGIC.inHollow(System.currentTimeMillis())) {
            LOGGER.info("[kuudra] {} '{}' (phase {}, tier {})", used ? "used" : "unmatched", line,
                    LOGIC.phase() < 0 ? "none" : KuudraLogic.PHASES[LOGIC.phase()], LOGIC.tier());
        }
    }

    private static void tick(Minecraft mc) {
        if (mc.level != lastLevel) {
            // a different world is always a different instance
            if (lastLevel != null) LOGIC.newInstance(System.currentTimeMillis());
            lastLevel = mc.level;
        }
        if (++ticks % 5 == 0) look(mc);
    }

    private static void look(Minecraft mc) {
        boolean hollow = false;
        int tier = 0;
        for (String line : Sidebar.lines(mc)) {
            if (KuudraLogic.isHollowLine(line)) {
                hollow = true;
                tier = KuudraLogic.tierOf(line);
                break;
            }
        }
        if (debug.getAsBoolean() && !Objects.equals(lastMap, HypixelLocation.currentMap())) {
            lastMap = HypixelLocation.currentMap();
            LOGGER.info("[kuudra] map '{}', sidebar hollow {}, tier {}", lastMap, hollow, tier);
        }
        double y = mc.player == null ? Double.NaN : mc.player.getY();
        if (LOGIC.tick(hollow, tier, y, System.currentTimeMillis())) reminder.run();
    }
}
