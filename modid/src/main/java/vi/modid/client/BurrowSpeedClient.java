package vi.modid.client;

import vi.modid.core.Profiles;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.core.SafeFiles;
import vi.modid.diana.BurrowPace;
import vi.modid.diana.BurrowPace.Phase;
import vi.modid.diana.BurrowSpeedFeature;
import vi.modid.diana.DianaChat;
import vi.modid.diana.KnownSpots;
import vi.modid.diana.SkyBlockTime;
import vi.modid.diana.TravelBook;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;
import vi.modid.tracker.PeriodLog;
import vi.modid.tracker.ResetArm;
import vi.modid.tracker.TrackerFiles;
import vi.modid.tracker.TrackerUi;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static vi.modid.hud.Panel.*;

/** The Burrow Speed panel, and the files with what the Burrow Finder learned: travel times and burrow spots. */
public final class BurrowSpeedClient {
    private static final Gson GSON = new Gson();
    private static final long SHOW_MS = 5 * 60_000, SAVE_EVERY_MS = 30_000, LONGEST_FIGHT_MS = 180_000;

    static final TravelBook TRAVEL = new TravelBook();
    static final KnownSpots SPOTS = new KnownSpots();

    private static final PeriodLog<BurrowPace.Pile> log = new PeriodLog<>(BurrowPace.Pile::new);
    private static final BurrowPace pace = new BurrowPace(log);
    private static final ResetArm resetArm = new ResetArm();
    private static BurrowSpeedFeature feature;
    private static Path travelFile, spotsFile;
    private static ItemStack icon;
    private static long mobSince, lastEvent, lastSave; // mobSince: when the mob you haven't finished yet came out, 0 = none

    private BurrowSpeedClient() {}

    public static void register(BurrowSpeedFeature f, Path configDir) {
        feature = f;
        spotsFile = configDir.resolve("skyhub_burrow_spots.json");
        SPOTS.load(SafeFiles.readJson(spotsFile, GSON, new TypeToken<List<int[]>>() {}.getType(), SkyHubClient.LOGGER));
        // how fast you travel depends on the profile's gear and warps; where burrows can be is the same for all
        Profiles.store(BurrowSpeedClient::save, () -> {
            travelFile = Profiles.file("skyhub_burrow_travel.json");
            TRAVEL.load(SafeFiles.readJson(travelFile, GSON, TravelBook.Data.class, SkyHubClient.LOGGER));
            pace.reset();
            mobSince = 0;
        });
        TrackerFiles.bind(log, "skyhub_burrow_speed.json", BurrowPace.Pile.class);
        // Burrow Speed was new in term 533, so everything it counted before it had an Event view is from that event
        log.withEvent(() -> String.valueOf(SkyBlockTime.electionYear(System.currentTimeMillis())),
                (term, total) -> term.equals("533") ? total.copy() : new BurrowPace.Pile());
        ChatFeed.register((message, overlay) -> { if (!overlay) onChat(DianaChat.clean(message.getString())); });
        ClientTickEvents.END_CLIENT_TICK.register(BurrowSpeedClient::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> save());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> save());
        HudManager.register(new HudWidget("Burrow Speed", f.x, f.y, f.scale,
                () -> f.isEnabled() && GriffinClient.shows() && SkyBlockLocation.inHub() && lastEvent != 0 && System.currentTimeMillis() - lastEvent < SHOW_MS,
                BurrowSpeedClient::panel).interactive().where(HudWidget.Where.HUB).when(HudWidget.When.DIANA));
    }

    public static void resetBest() { TRAVEL.data().best = 0; save(); }

    public static void forgetTravel() { TRAVEL.forget(); save(); }

    public static void forgetSpots() { SPOTS.clear(); save(); }

    private static void resetSession() {
        log.resetSession();
        pace.reset();
    }

    private static void onChat(String line) {
        if (feature == null || !feature.isEnabled()) return;
        if (DianaChat.isKilled(line)) { mobSince = 0; return; } // that fight is over
        DianaChat.Event e = DianaChat.parse(line);
        if (e == null || e.kind() == DianaChat.Kind.DROP && !e.dugOut()) return;
        long now = System.currentTimeMillis();
        lastEvent = now;
        if (e.kind() == DianaChat.Kind.BURROW) {
            mobSince = 0;
            pace.burrow(now);
            TRAVEL.best(pace.full());
        } else {
            pace.event(now);
            if (e.kind() == DianaChat.Kind.MOB) mobSince = now;
        }
    }

    private static void tick(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (now - lastSave > SAVE_EVERY_MS) { lastSave = now; save(); }
        if (feature == null || !feature.isEnabled() || mc.player == null) return;
        log.tick(now, 0, false); // only saves, the pace keeps its own time
        if (!SkyBlockLocation.inHub()) {
            if (!SkyBlockLocation.islandNow().isEmpty()) pace.stop(); // empty for a moment while a warp loads
            return;
        }
        if (now - mobSince > LONGEST_FIGHT_MS) mobSince = 0;
        Phase phase = mobSince != 0 ? Phase.FIGHT : BurrowFinderClient.atBurrow() ? Phase.DIG
                : BurrowFinderClient.lost() ? Phase.SEARCH : Phase.TRAVEL;
        pace.tick(phase, now, TrackerUi.ms(feature.idle));
    }

    private static void save() {
        try {
            if (TRAVEL.takeChanged()) SafeFiles.write(travelFile, GSON.toJson(TRAVEL.data()));
            if (SPOTS.takeChanged()) SafeFiles.write(spotsFile, GSON.toJson(SPOTS.toSave()));
        } catch (IOException e) {
            SkyHubClient.LOGGER.warn("Could not save what the Burrow Finder learned", e);
        }
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.CLOCK);
        Panel p = new Panel("Burrow Speed", GREEN, icon).box(feature.darkBox.get());
        BurrowPace.Pile pile = log.get(feature.view.get());
        long active = pace.active(pile);
        if (preview && pile.burrows == 0) {
            p.line("Last 10 min", LABEL, "", WHITE, "612/h", GREEN);
            p.line("Average", LABEL, "", WHITE, "588/h", WHITE);
            p.line("Best 10 min", LABEL, "", WHITE, "655/h", GOLD);
            p.divider();
            p.line("Traveling", LABEL, "62%", ORANGE, "3.8s", ORANGE);
            p.line("Fighting", LABEL, "20%", WHITE, "1.2s", WHITE);
            p.line("Searching", LABEL, "10%", WHITE, "0.6s", WHITE);
            p.line("Digging", LABEL, "8%", WHITE, "0.5s", WHITE);
            return TrackerUi.footer(p, feature.view, null, null).build();
        }
        double now = pace.now(), best = TRAVEL.data().best;
        p.line("Last 10 min", LABEL, "", WHITE, pace.paused() ? "Paused" : now > 0 ? rate(now) : "-",
                pace.paused() ? GRAY : best > 0 && now >= best * 0.9 ? GREEN : WHITE);
        p.line("Average", LABEL, "", WHITE, active >= 60_000 ? rate(pile.burrows * 3_600_000.0 / active) : "-", WHITE);
        p.line("Best 10 min", LABEL, "", WHITE, best > 0 ? rate(best) : "-", GOLD);
        p.line("Burrows", LABEL, "", WHITE, Text.count(pile.burrows), WHITE);
        if (pile.burrows > 0 && active > 0) {
            p.divider();
            Phase most = Phase.TRAVEL;
            for (Phase ph : Phase.values()) if (pace.ms(pile, ph) > pace.ms(pile, most)) most = ph;
            for (Phase ph : Phase.values()) {
                int color = ph == most ? ORANGE : WHITE;
                double ms = pace.ms(pile, ph);
                p.line(ph.label, LABEL, Math.round(ms * 100 / active) + "%", color,
                        String.format(Locale.ROOT, "%.1fs", ms / 1000 / pile.burrows), color);
            }
        }
        if (feature.showTravel.get() && TRAVEL.knowsSpeed()) {
            p.divider();
            p.line("Your speed", LABEL, "", WHITE, String.format(Locale.ROOT, "%.0f blocks/s", TRAVEL.speed()), AQUA);
        }
        return TrackerUi.footer(p, feature.view, resetArm, BurrowSpeedClient::resetSession).build();
    }

    private static String rate(double perHour) { return String.format(Locale.ROOT, "%,.0f/h", perHour); }
}
