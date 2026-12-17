package vi.modid.core;

import vi.modid.chocolate.ChocolateShopFeature;
import vi.modid.crystalhollows.CrystalHollowsState;
import vi.modid.crystalhollows.CrystalPathFeature;
import vi.modid.crystalhollows.JungleCheeseFeature;
import vi.modid.diana.DianaTrackerFeature;
import vi.modid.fishing.FishingFeature;
import vi.modid.fishing.HookTimerFeature;
import vi.modid.foraging.ForagingFeature;
import vi.modid.misc.RareDropAnimationFeature;
import vi.modid.hud.ModSettingsFeature;
import vi.modid.hunting.HuntingTrackerFeature;
import vi.modid.hunting.ShardPlannerFeature;
import vi.modid.mining.MiningProfitFeature;
import vi.modid.party.PartyGlowFeature;
import vi.modid.minions.MinionFuelFeature;
import vi.modid.minions.MinionProfitFeature;
import vi.modid.rift.UbikCubeFeature;
import vi.modid.slayer.SvenT5Feature;

import java.util.List;

/**
 * Central place where features are registered.
 * Everything below is a PLACEHOLDER so the UI has something to show.
 * Replace these with real feature classes as we build them.
 */
public final class Features {
    public static ModSettingsFeature MOD_SETTINGS;
    public static MiningProfitFeature MINING_PROFIT;
    public static CrystalHollowsState CH_STATE;
    public static JungleCheeseFeature JUNGLE_CHEESE;
    public static CrystalPathFeature CRYSTAL_PATH;
    public static DianaTrackerFeature DIANA;
    public static ShardPlannerFeature SHARD_PLANNER;
    public static HuntingTrackerFeature HUNTING_TRACKER;
    public static ChocolateShopFeature CHOCOLATE_SHOP;
    public static SvenT5Feature SVEN_T5;
    public static FishingFeature FISHING;
    public static HookTimerFeature HOOK_TIMER;
    public static ForagingFeature FORAGING;
    public static RareDropAnimationFeature RARE_DROPS;
    public static PartyGlowFeature PARTY_GLOW;
    public static MinionFuelFeature MINION_FUEL;
    public static MinionProfitFeature MINION_PROFIT;
    public static UbikCubeFeature UBIK_CUBE;

    private Features() {}

    public static void registerAll() {
        MOD_SETTINGS = FeatureRegistry.register(new ModSettingsFeature());

        FeatureRegistry.register(new Feature("crop_milestone_hud", "Crop Milestone HUD",
                "(placeholder) Shows progress to your next crop milestone.", Category.FARMING))
                .add(new Setting.Slider("scale", "HUD Scale", 1.0, 0.5, 2.0, 0.1));

        FISHING = FeatureRegistry.register(new FishingFeature());
        HOOK_TIMER = FeatureRegistry.register(new HookTimerFeature());

        FeatureRegistry.register(new Feature("sea_creature_alert", "Sea Creature Alert",
                "(placeholder) Alerts you when a sea creature spawns.", Category.FISHING))
                .add(new Setting.Choice("style", "Alert Style", List.of("Chat", "Title", "Sound"), "Chat"));

        MINING_PROFIT = FeatureRegistry.register(new MiningProfitFeature());

        CH_STATE = new CrystalHollowsState();
        JUNGLE_CHEESE = FeatureRegistry.register(new JungleCheeseFeature(CH_STATE));
        CRYSTAL_PATH = FeatureRegistry.register(new CrystalPathFeature(CH_STATE));

        FORAGING = FeatureRegistry.register(new ForagingFeature());

        FeatureRegistry.register(new Feature("experiments_helper", "Experiments Helper",
                "(placeholder) Helps with Enchanting and Alchemy experiments.", Category.ENCHANTING_ALCHEMY));

        SHARD_PLANNER = FeatureRegistry.register(new ShardPlannerFeature());
        HUNTING_TRACKER = FeatureRegistry.register(new HuntingTrackerFeature());

        FeatureRegistry.register(new Feature("damage_display", "Damage Display",
                "(placeholder) Shows damage numbers.", Category.COMBAT));

        FeatureRegistry.register(new Feature("slayer_timer", "Slayer Boss Timer",
                "(placeholder) Times your slayer boss kills.", Category.COMBAT, "Slayers"));
        SVEN_T5 = FeatureRegistry.register(new SvenT5Feature());

        FeatureRegistry.register(new Feature("kuudra_phases", "Kuudra Phase Timer",
                "(placeholder) Shows Kuudra phase splits.", Category.COMBAT, "Kuudra"));

        FeatureRegistry.register(new Feature("secrets_counter", "Dungeon Secrets Counter",
                "(placeholder) Counts secrets found per room.", Category.DUNGEONS));

        UBIK_CUBE = FeatureRegistry.register(new UbikCubeFeature(
                vi.modid.client.UbikCubeClient::startNow, vi.modid.client.UbikCubeClient::clear));

        DIANA = FeatureRegistry.register(new DianaTrackerFeature());
        CHOCOLATE_SHOP = FeatureRegistry.register(new ChocolateShopFeature());
        RARE_DROPS = FeatureRegistry.register(new RareDropAnimationFeature());
        PARTY_GLOW = FeatureRegistry.register(new PartyGlowFeature());
        MINION_FUEL = FeatureRegistry.register(new MinionFuelFeature());
        MINION_PROFIT = FeatureRegistry.register(new MinionProfitFeature());

        FeatureRegistry.register(new Feature("misc_example", "Example Misc Feature",
                "(placeholder) Something that doesn't fit elsewhere.", Category.MISC));
    }
}
