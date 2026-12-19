package vi.modid.hunting;

import vi.modid.client.Chat;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/** Hunting > Shard Planner: which attribute to max next, and the cheapest fusion route for any shard. */
public class ShardPlannerFeature extends Feature {
    public final Setting.Action open = add(new Setting.Action("open", "Shard Planner (Max Next / Fusion Only)", "Open",
            () -> vi.modid.client.gui.ShardPlannerScreen.open(this)));
    public final Setting.Choice planBy = add(new Setting.Choice("plan_by", "Plan By",
            List.of("Coins", "Hunting Time"), "Coins"));
    public final Setting.Choice buyPrice = add(new Setting.Choice("buy_price", "Bazaar Price",
            List.of("Instant Buy", "Buy Order"), "Instant Buy"));
    public final Setting.Bool tooltips = add(new Setting.Bool("tooltips", "Shard Tooltips: Have / Shards Still Needed", true));
    public final Setting.Action readHelp = add(new Setting.Action("read_help", "Shard counts come from /huntingbox and /am", "How?",
            () -> Chat.say("Open /huntingbox (or /am) once and scroll through every page - the mod reads your levels "
                    + "and un-syphoned shards from the tooltips. Re-open it after hunting or buying to refresh.")));
    public final Setting.Action update = add(new Setting.Action("update_data", "Shard + Fusion Data (SkyShards)", "Update Now",
            () -> { ShardData.refreshFromGitHub(true); Chat.say("Downloading the latest shard data..."); }));
    public final Setting.Action reload = add(new Setting.Action("reload_rates", "Reload my_rates.json", "Reload",
            () -> { ShardData.reload(); Chat.say(ShardData.status()); }));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Hunting Box / Attribute Menu Reads + Syphons (debug)", false));
    public final Setting.Action forget = add(new Setting.Action("forget", "Saved Shard Counts", "Forget All",
            () -> { ShardOwnership.reset(); Chat.say("Shard counts cleared. Open /huntingbox to read them again."); }));

    public ShardPlannerFeature() {
        super("shard_planner", "Shard Planner",
                "Cheapest / fastest attribute to max next, and fusion routes for fusion-only shards.", Category.HUNTING);
        settingsOnly();
    }

    public FusionSolver.Mode mode() {
        return "Coins".equals(planBy.get()) ? FusionSolver.Mode.COINS : FusionSolver.Mode.TIME;
    }

    public boolean instantBuy() { return "Instant Buy".equals(buyPrice.get()); }
}
