package vi.modid.dungeons;

import vi.modid.core.Profiles;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.client.ChestValueClient;
import vi.modid.core.Setting;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.LowestBinPrices;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;
import vi.modid.tracker.PeriodLog;
import vi.modid.tracker.ResetArm;
import vi.modid.tracker.TrackerFiles;
import vi.modid.tracker.TrackerUi;
import vi.modid.tracker.Views;
import vi.modid.tracker.WhenPriced;

import java.util.List;
import java.util.Locale;

import static vi.modid.hud.Panel.*;

/**
 * Dungeon Profit: runs, reward chests, loot value, chest and reroll costs, per Session, Daily and Total.
 * A chest is only counted when its "CHEST REWARDS" chat line follows a menu we read, never from your inventory,
 * and coin values are stored as they were when you opened it.
 */
public class DungeonProfitFeature extends DungeonFeature {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");

    /** Off hides the panel only; counting depends on isEnabled(), so it keeps going. */
    public final Setting.Bool showPanel = add(new Setting.Bool("show_panel", "Show Panel (off = hidden, still counts)", true));
    public final Setting.Bool showFloors = add(new Setting.Bool("show_floors", "Show Profit Per Floor", true));
    // longer than other trackers: queueing and opening chests between runs is part of the job
    public final Setting.Slider idle = add(new Setting.Slider("afk_after", "Pause When Idle (min)", 5, 0, 30, 1));
    public final Setting.Choice view = add(TrackerUi.view("view", Views.SESSION));
    private final ResetArm resetArm = new ResetArm();
    public final Setting.Action reset = add(new Setting.Action("reset", "Session Profit", "Reset", this::resetSession).askFirst());
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 55, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Dungeon Profit (debug)", false));

    private final PeriodLog<DungeonProfitLogic.Pile> log = new PeriodLog<>(DungeonProfitLogic.Pile::new);
    private final DungeonProfitLogic.State state = new DungeonProfitLogic.State();
    private final WhenPriced pricing = new WhenPriced();
    private String croesusFloor = "", lastLogged = "";
    private long lastEvent;
    private boolean inHub;
    private int ticks;
    private ItemStack icon;

    public DungeonProfitFeature() {
        super("dungeon_profit", "Dungeon Profit",
                "Runs, chest loot value, chest and reroll costs, with coins/hour and profit per floor. Also counts "
                        + "chests opened at Croesus.", "Loot");
    }

    public void install() {
        // before the save below, so loot still waiting for auction prices is not lost on quit or booked on another profile
        Runnable bookNow = () -> pricing.run(ItemPricer.pricesLoaded(), true, System.currentTimeMillis());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> bookNow.run());
        Profiles.store(bookNow, () -> {});
        TrackerFiles.bind(log, "skyhub_dungeon_profit.json", DungeonProfitLogic.Pile.class);
        ChatFeed.register((message, overlay) -> {
            if (overlay || !isEnabled()) return;
            onChat(DungeonRun.clean(Text.strip(message.getString())));
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        DungeonRun.onEnd(this::runEnded);
        ChestValueClient.onReroll(this::reroll);
        HudManager.register(new HudWidget("Dungeon Profit", x, y, scale,
                () -> isEnabled() && showPanel.get()
                        && (DungeonRun.inDungeon() || inHub || System.currentTimeMillis() - lastEvent < 300_000),
                this::panel).interactive());
    }

    private void tick(Minecraft mc) {
        if (!isEnabled() || mc.player == null) return;
        long now = System.currentTimeMillis();
        readMenu(mc, now);
        log.tick(now, TrackerUi.ms(idle), true);
        bookPriced(now);
        if (++ticks % 20 != 0) return;
        inHub = SkyBlockLocation.island().toLowerCase(Locale.ROOT).contains("dungeon hub");
        if (DungeonRun.running()) log.activity(now);
        if (DungeonRun.inDungeon() || inHub || !pricing.isEmpty()) {
            ItemPricer.tickShared();
            LowestBinPrices.SHARED.tick();
        }
    }

    private void readMenu(Minecraft mc, long now) {
        DungeonProfitLogic.Chest chest = ChestValueClient.openChest();
        if (chest != null) {
            state.seen(chest);
            ItemPricer.tickShared();
            LowestBinPrices.SHARED.tick();
            if (debug.get()) {
                String s = chest.type() + " floor " + floor() + " value " + Math.round(chest.value()) + " cost " + Math.round(chest.cost());
                if (!s.equals(lastLogged)) { lastLogged = s; LOGGER.info("[dungeon profit] sees {}", s); }
            }
            return;
        }
        String title = mc.gui.screen() instanceof AbstractContainerScreen<?> cs
                ? DungeonRun.clean(Text.strip(cs.getTitle().getString())) : null;
        if (title == null || ChestValueClient.isChestTitle(title)) {
            state.closed(now);
        } else {
            // another menu: a Croesus run menu tells us the floor of the chests opened from it
            String f = DungeonProfitLogic.floorOfTitle(title);
            croesusFloor = f == null ? "" : f;
            state.left();
        }
    }

    /** The floor you are on, else the one of the Croesus run you are looking at, else "?". */
    private String floor() {
        if (!DungeonRun.floor.isEmpty()) return DungeonRun.floor;
        return croesusFloor.isEmpty() ? "?" : croesusFloor;
    }

    private void onChat(String line) {
        String type = DungeonProfitLogic.typeOfLine(line);
        if (type == null) return;
        long now = System.currentTimeMillis();
        DungeonProfitLogic.Chest chest = state.opened(type, now);
        if (debug.get()) LOGGER.info("[dungeon profit] line '{}' -> {}", line, chest == null ? "no chest seen, not counted" : "counted");
        if (chest == null) return;
        activity(now);
        String floor = floor();
        pricing.add(now, () -> {
            DungeonProfitLogic.Chest priced = chest.priced();
            log.add(p -> p.addChest(floor, priced));
        });
        bookPriced(now);
    }

    private void bookPriced(long now) {
        pricing.run(ItemPricer.pricesLoaded(), LowestBinPrices.SHARED.isLoaded() && ItemPricer.items().loaded(), now);
    }

    private void reroll(double featherPrice) {
        if (!isEnabled()) return;
        long now = System.currentTimeMillis();
        activity(now);
        String floor = floor();
        pricing.add(now, () -> {
            double coins = featherPrice > 0 ? featherPrice : ChestValueClient.featherPrice();
            log.add(p -> p.addReroll(floor, coins));
            if (debug.get()) LOGGER.info("[dungeon profit] reroll booked: {}", coins);
        });
        bookPriced(now);
    }

    private void runEnded() {
        if (!isEnabled()) return;
        activity(System.currentTimeMillis());
        // no "Defeated ... in" line: the party died, so it is not a finished run
        if (!DungeonRun.defeated) return;
        String floor = floor();
        long ms = DungeonRun.elapsed();
        log.add(p -> p.addRun(floor, ms));
        if (debug.get()) LOGGER.info("[dungeon profit] run ended: floor {}, {} ms", floor, ms);
    }

    private void activity(long now) {
        lastEvent = now;
        log.activity(now);
    }

    /** Coin profit and time of one view, for the Profit Summary. */
    public double[] summary(String view) {
        return new double[]{log.get(view).profit(), log.activeMs(view, System.currentTimeMillis())};
    }

    public void resetSession() { log.resetSession(); lastEvent = 0; }

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.CHEST);
        Panel p = new Panel("Dungeon Profit", GOLD, icon);
        long now = System.currentTimeMillis();
        String v = view.get();
        DungeonProfitLogic.Pile pile = log.get(v);
        long active = log.activeMs(v, now);
        if (preview && pile.empty()) {
            p.line("Runs", LABEL, "12", WHITE, "9.0/h", AQUA);
            p.line("Chests", LABEL, "14", WHITE, "", GRAY);
            p.line("Loot", LABEL, "48.2M", GOLD, "", GRAY);
            p.line("Chest cost", LABEL, "-14.6M", RED, "", GRAY);
            p.line("Rerolls", LABEL, "-3.1M", RED, "", GRAY);
            p.divider();
            p.line("Profit", LABEL, "30.5M", GREEN, "22.9M/h", AQUA);
            if (showFloors.get()) {
                p.divider();
                p.line("M7 x12", LABEL, "30.5M", GREEN, "2.54M each", AQUA);
            }
        } else if (pile.empty()) {
            p.note("No dungeon runs or chests yet.", GRAY);
        } else {
            double profit = pile.profit();
            p.line("Runs", LABEL, Text.count(pile.runs), WHITE, Text.rate(pile.timedRuns, active, false), AQUA);
            p.line("Chests", LABEL, Text.count(pile.chests), WHITE, "", GRAY);
            p.line("Loot", LABEL, Text.coins(pile.value), GOLD, "", GRAY);
            p.line("Chest cost", LABEL, Text.coins(-pile.chestCost), RED, "", GRAY);
            if (pile.rerolls > 0) p.line("Rerolls", LABEL, Text.coins(-pile.rerollCost), RED, Text.count(pile.rerolls) + " used", GRAY);
            p.divider();
            p.line("Profit", LABEL, Text.coins(profit), profit < 0 ? RED : GREEN, Text.rate(profit, active, true), AQUA);
            if (pile.timedRuns > 0) p.line("Average run", LABEL, Text.duration(pile.runMs / pile.timedRuns), WHITE, "", GRAY);
            p.line("Time", LABEL, Text.duration(active), WHITE, log.paused(now) ? "Paused" : "", GRAY);
            if (showFloors.get()) floors(p, pile);
            if (pile.unpriced > 0) p.note(Text.count(pile.unpriced) + " not priced", GRAY);
            if (!ItemPricer.pricesLoaded()) p.note(ItemPricer.priceStatus(), GRAY);
        }
        return TrackerUi.footer(p, view, resetArm, this::resetSession).build();
    }

    /** Per floor: runs, profit after costs and profit per run (per chest if no run was seen, e.g. Croesus). */
    private static void floors(Panel p, DungeonProfitLogic.Pile pile) {
        boolean first = true;
        for (String name : DungeonProfitLogic.FLOORS) {
            DungeonProfitLogic.FloorPile f = pile.floors.get(name);
            if (f == null) continue;
            if (first) p.divider();
            first = false;
            double profit = f.value - f.cost;
            long n = f.runs > 0 ? f.runs : f.chests;
            p.line((name.equals("?") ? "Unknown floor" : name) + (f.runs > 0 ? " x" + f.runs : ""), LABEL,
                    Text.coins(profit), profit < 0 ? RED : GREEN, n > 0 ? Text.coins(profit / n) + (f.runs > 0 ? " each" : " a chest") : "", AQUA);
        }
    }
}
