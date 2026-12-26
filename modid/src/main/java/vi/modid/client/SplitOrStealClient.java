package vi.modid.client;

import vi.modid.core.Profiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.core.SafeFiles;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.rift.SplitOrStealFeature;
import vi.modid.rift.SplitOrStealRounds;
import vi.modid.rift.SplitOrStealRounds.Game;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static vi.modid.hud.Panel.*;

/**
 * Split or Steal rounds: a panel on top of the game's menu while you play, and a chat line (only you see it) when the
 * game ends. Every finished game is saved in skyhub_split_or_steal.json (per SkyBlock profile) together with whether the
 * opponent split in every round, so changing "Count Games With" also applies to games you already played.
 */
public final class SplitOrStealClient {
    /** A game with no new round for this long was left early. */
    private static final long LEFT_MS = 60_000;
    /** The panel stays this long after the last round. */
    private static final long STAY_MS = 10_000;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final SplitOrStealRounds ROUNDS = new SplitOrStealRounds();
    private static SplitOrStealFeature feature;
    private static Path file;
    /** The game going on: its latest round (0 = none seen yet), when that came in, and if the opponent only split so far. */
    private static int round;
    private static long roundAt;
    private static boolean finished, alwaysSplit;
    private static ItemStack icon;

    private SplitOrStealClient() {}

    public static void register(SplitOrStealFeature f) {
        feature = f;
        Profiles.store(() -> {}, SplitOrStealClient::load); // saved after every game
        ChatFeed.register((message, overlay) -> {
            if (!overlay) onChat(Text.strip(message.getString()));
        });
        // interactive = drawn on top of the Split or Steal menu instead of behind it
        HudManager.register(new HudWidget("Split or Steal Rounds", f.x, f.y, f.scale,
                SplitOrStealClient::visible, SplitOrStealClient::panel)
                .where(HudWidget.Where.RIFT).when(HudWidget.When.ALWAYS).interactive());
    }

    private static void load() {
        file = Profiles.file("skyhub_split_or_steal.json");
        ROUNDS.clear();
        round = 0;
        List<Game> saved = SafeFiles.readJson(file, GSON, new TypeToken<List<Game>>() {}.getType(), SkyHubClient.LOGGER);
        if (saved != null) for (Game g : saved) if (g != null) ROUNDS.add(g);
    }

    private static boolean onlySplitter() { return !feature.opponent.get().equals("Anyone"); }

    private static boolean playing() {
        return round > 0 && System.currentTimeMillis() - roundAt < (finished ? STAY_MS : LEFT_MS);
    }

    private static boolean visible() {
        if (feature == null || !feature.isEnabled()) return false;
        return switch (feature.showPanel.get()) {
            case "Never" -> false;
            case "Always In The Rift" -> SkyBlockLocation.island().toLowerCase(Locale.ROOT).contains("rift");
            default -> playing();
        };
    }

    private static void onChat(String line) {
        if (feature == null || !feature.isEnabled()) return;
        SplitOrStealRounds.Round r = SplitOrStealRounds.read(line);
        if (r == null) return;
        // a new game: round 1, or the first round seen after the last game ended or was left
        if (r.number() == 1 || finished || !playing()) alwaysSplit = true;
        alwaysSplit &= r.opponentSplit();
        round = r.number();
        roundAt = System.currentTimeMillis();
        finished = r.last();
        if (feature.debug.get())
            SkyHubClient.LOGGER.info("[split or steal] '{}' -> round {}{}, opponent only split so far={}", line, round, finished ? " (last)" : "", alwaysSplit);
        if (finished) finish();
    }

    private static void finish() {
        ROUNDS.add(new Game(roundAt, round, alwaysSplit));
        save();
        if (!feature.chat.get()) return;
        if (onlySplitter() && !alwaysSplit) {
            Chat.say("Split or Steal: §e" + round + " rounds§r. §7This opponent didn't split every round, so it isn't in your average.");
            return;
        }
        List<Game> counted = ROUNDS.counted(onlySplitter());
        Chat.say("Split or Steal: §e" + round + " rounds§r. Average §a"
                + average(counted) + "§r over " + counted.size() + (counted.size() == 1 ? " game." : " games."));
    }

    private static String average(List<Game> list) {
        return list.isEmpty() ? "-" : String.format(Locale.ROOT, "%.1f", SplitOrStealRounds.average(list));
    }

    /** Called by the "Reset" button. */
    public static void reset() {
        ROUNDS.clear();
        save();
        Chat.say("Split or Steal games cleared.");
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.CLOCK);
        Panel p = new Panel("Split or Steal", PURPLE, icon);
        List<Game> counted = ROUNDS.counted(onlySplitter());
        if (preview) {
            p.line("Round", LABEL, "", WHITE, "4", GOLD);
        } else if (playing()) {
            p.line(finished ? "Rounds" : "Round", LABEL, "", WHITE, finished ? round + " (done)" : "" + round, GOLD);
        } else if (!counted.isEmpty()) {
            p.line("Last game", LABEL, "", WHITE, "" + counted.get(counted.size() - 1).rounds(), GOLD);
        }
        p.line("Average", LABEL, "", WHITE, preview ? "7.0" : average(counted), GREEN);
        p.line("Games", LABEL, "", WHITE, preview ? "26" : "" + counted.size(), WHITE);
        return p.build();
    }

    private static void save() {
        try {
            SafeFiles.write(file, GSON.toJson(ROUNDS.all()));
        } catch (Exception e) {
            SkyHubClient.LOGGER.warn("Could not save {}", file, e);
        }
    }
}
