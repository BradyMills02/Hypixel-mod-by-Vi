package vi.modid.client;

import vi.modid.core.Profiles;
import com.google.gson.Gson;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.Features;
import vi.modid.core.SafeFiles;
import vi.modid.fishing.FishingStats;
import vi.modid.foraging.ForagingStats;
import vi.modid.lodestone.PeriodTracker;
import vi.modid.skyblock.ItemPricer;
import vi.modid.tracker.ProfitDays;
import vi.modid.tracker.ProfitRows;
import vi.modid.tracker.ProfitRows.Row;
import vi.modid.tracker.ProfitRows.Time;
import vi.modid.tracker.Views;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Gathers every profit tracker's numbers for the Profit Summary and keeps the day history.
 *
 * <p>Nothing is added twice:
 * <ul>
 * <li>Glacite Tunnels and Mining Profit both count the same sack ore in the Dwarven Mines and Mineshafts. While
 *     Mining Profit has ore for a view, the Glacite row is only corpse loot minus keys, and their times overlap.
 *     With Mining Profit off, the Glacite row also gets the ore it has beyond the saved Mining total.</li>
 * <li>Mining Profit already skips sack items while you fish, forage or dig Diana (see MiningProfitClient).</li>
 * <li>Inferno fuel is only taken off in the Inferno row, and key cost only in the Glacite row.</li>
 * </ul>
 */
public final class ProfitSummaryClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new Gson();
    private static final int RECORD_EVERY_TICKS = 200;

    private static Path file;
    private static ProfitDays history;
    private static int ticks;

    private ProfitSummaryClient() {}

    public static void register() {
        Profiles.store(ProfitSummaryClient::record, ProfitSummaryClient::load);
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.level != null && ++ticks % RECORD_EVERY_TICKS == 0) record();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> record());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> record());
    }

    private static synchronized void load() {
        file = Profiles.file("skyhub_profit_days.json");
        history = SafeFiles.readJson(file, GSON, ProfitDays.class, LOGGER);
        if (history == null) history = new ProfitDays();
        history.fixNulls();
    }

    /**
     * Writes today's Daily total into the history. Not before prices have loaded, or a restart would
     * replace a good number with a half priced one.
     */
    public static synchronized void record() {
        try {
            ItemPricer.tickShared();
            if (!ItemPricer.pricesLoaded()) return;
            LocalDate today = LocalDate.now();
            double total = ProfitRows.total(rows(Views.DAILY)).profit();
            // if midnight passed while adding up, the piles are already the new day's
            if (!today.equals(LocalDate.now())) return;
            if (history.put(today, total)) SafeFiles.write(file, GSON.toJson(history));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not save the profit history", e);
        }
    }

    /** The last n days' totals, oldest first, ending today. */
    public static synchronized double[] days(LocalDate today, int n) { return history.last(today, n); }

    /** One row per tracker that has something in this view (Session, Daily or Total). */
    public static List<Row> rows(String view) {
        ItemPricer.tickShared();
        PeriodTracker.Mode mode = view.equals(Views.DAILY) ? PeriodTracker.Mode.DAILY
                : view.equals(Views.TOTAL) ? PeriodTracker.Mode.TOTAL : PeriodTracker.Mode.SESSION;
        List<Row> out = new ArrayList<>();

        var mining = Features.MINING_PROFIT.snapshot(view);
        boolean oreInMining = mining.started(); // the Mining row shows saved ore even while that tracker is off
        add(out, "Mining", mining.total(), mining.activeMs(), Time.ACTIVE);

        double[] glacite = GlaciteTunnelsClient.summary(mode); // ore, corpses, keys, ms
        double ore = ProfitRows.glaciteOre(oreInMining, Features.MINING_PROFIT.isEnabled(), mining.total(), glacite[0]);
        double glaciteProfit = ore + glacite[1] - glacite[2];
        // no corpses or keys and the ore is already under Mining: nothing to show
        if (!oreInMining || ore != 0 || glacite[1] != 0 || glacite[2] != 0) {
            add(out, oreInMining && ore == 0 ? "Glacite (corpses)" : "Glacite", glaciteProfit, (long) glacite[3],
                    oreInMining ? Time.WITH_PREVIOUS : Time.ACTIVE);
        }

        var fishingTracker = Features.FISHING.tracker();
        Map<String, FishingStats> fishing = switch (mode) {
            case DAILY -> fishingTracker.dailyAll();
            case TOTAL -> fishingTracker.totalAll();
            default -> fishingTracker.sessionAll();
        };
        double profit = 0;
        long ms = 0;
        for (var e : fishing.entrySet()) {
            profit += Features.FISHING.summarize(e.getKey(), e.getValue()).profit();
            ms += e.getValue().activeMs;
        }
        add(out, "Fishing", profit, ms, Time.ACTIVE);

        var foragingTracker = Features.FORAGING.tracker();
        Map<String, ForagingStats> foraging = switch (mode) {
            case DAILY -> foragingTracker.dailyAll();
            case TOTAL -> foragingTracker.totalAll();
            default -> foragingTracker.sessionAll();
        };
        profit = 0;
        ms = 0;
        for (var e : foraging.entrySet()) {
            profit += Features.FORAGING.summarize(e.getKey(), e.getValue()).profit();
            ms += e.getValue().activeMs;
        }
        add(out, "Foraging", profit, ms, Time.ACTIVE);

        var diana = Features.DIANA.summaryFor(view);
        add(out, "Diana", diana.profit(), diana.activeMs(), Time.ACTIVE);

        double[] slayer = Features.SLAYER_LOOT.summary(view);
        add(out, "Slayer", slayer[0], (long) slayer[1], Time.ACTIVE);

        double[] kuudra = Features.KUUDRA_PROFIT.summary(view);
        add(out, "Kuudra", kuudra[0], (long) kuudra[1], Time.ACTIVE);

        double[] dungeons = Features.DUNGEON_PROFIT.summary(view);
        add(out, "Dungeons", dungeons[0], (long) dungeons[1], Time.ACTIVE);

        double[] hunting = HuntingClient.summary(view);
        add(out, "Hunting", hunting[0], (long) hunting[1], Time.ACTIVE);

        double[] inferno = InfernoMinionsClient.summary(mode); // profit, per hour, fuel
        if (inferno[0] != 0 || inferno[2] != 0) {
            out.add(new Row("Inferno Minions", inferno[0], inferno[1], 0, Time.PASSIVE));
        }
        return out;
    }

    private static void add(List<Row> out, String name, double profit, long ms, Time time) {
        // a tracker with no coins at all is left out, even if its clock ran
        if (profit == 0) return;
        out.add(new Row(name, profit, ProfitRows.perHour(profit, ms), ms, time));
    }
}
