package vi.modid.core;

import vi.modid.alerts.AlertsFeature;
import vi.modid.calendar.CalendarFeature;
import vi.modid.chat.ChatCleanupFeature;
import vi.modid.chocolate.ChocolateShopFeature;
import vi.modid.combat.AbilityCooldownFeature;
import vi.modid.chocolate.HoppityEggFeature;
import vi.modid.crystalhollows.AreaWallsFeature;
import vi.modid.crystalhollows.ChestLootFeature;
import vi.modid.crystalhollows.CompassFeature;
import vi.modid.crystalhollows.CrystalHollowsState;
import vi.modid.crystalhollows.CrystalPathFeature;
import vi.modid.crystalhollows.GoldenGoblinFeature;
import vi.modid.crystalhollows.HollowsMapFeature;
import vi.modid.crystalhollows.HollowsPlaces;
import vi.modid.crystalhollows.JungleCheeseFeature;
import vi.modid.crystalhollows.MetalDetectorFeature;
import vi.modid.crystalhollows.NucleusProfitFeature;
import vi.modid.crystalhollows.PowderChestFeature;
import vi.modid.crystalhollows.WormAlertFeature;
import vi.modid.diana.DianaTrackerFeature;
import vi.modid.dungeons.*;
import vi.modid.farming.PestAlertFeature;
import vi.modid.farming.PestSwapFeature;
import vi.modid.fishing.BaitWarningFeature;
import vi.modid.fishing.FishingFeature;
import vi.modid.fishing.SeaCreatureAlertFeature;
import vi.modid.fishing.TrophyChecklistFeature;
import vi.modid.fishing.HookTimerFeature;
import vi.modid.foraging.ForagingBeaconFeature;
import vi.modid.foraging.ForagingFeature;
import vi.modid.misc.RareDropAnimationFeature;
import vi.modid.hud.ModSettingsFeature;
import vi.modid.hunting.HuntingTrackerFeature;
import vi.modid.hunting.ShardPlannerFeature;
import vi.modid.items.PriceTooltipFeature;
import vi.modid.lodestone.attributes.AttributeShardProgressFeature;
import vi.modid.lodestone.dungeons.DungeonsRngMeterFeature;
import vi.modid.lodestone.glacite.GlaciteTunnelsFeature;
import vi.modid.lodestone.inferno.InfernoMinionsFeature;
import vi.modid.mining.MiningInfoFeature;
import vi.modid.mining.MiningProfitFeature;
import vi.modid.party.PartyGlowFeature;
import vi.modid.minions.MinionFuelFeature;
import vi.modid.minions.MinionProfitFeature;
import vi.modid.rift.UbikCubeFeature;
import vi.modid.pets.PetDisplayFeature;
import vi.modid.slayer.SlayerHighlightFeature;
import vi.modid.slayer.SlayerTimerFeature;
import vi.modid.slayer.SvenT5Feature;
import vi.modid.routes.RoutesFeature;
import vi.modid.waypoints.WaypointsFeature;


/**
 * Central place where features are registered.
 * Everything below is a PLACEHOLDER so the UI has something to show.
 * Replace these with real feature classes as we build them.
 */
public final class Features {
    public static ModSettingsFeature MOD_SETTINGS;
    public static MiscSettingsFeature MISC_SETTINGS;
    public static MiningProfitFeature MINING_PROFIT;
    public static CrystalHollowsState CH_STATE;
    public static JungleCheeseFeature JUNGLE_CHEESE;
    public static CrystalPathFeature CRYSTAL_PATH;
    public static HollowsPlaces CH_PLACES;
    public static HollowsMapFeature HOLLOWS_MAP;
    public static CompassFeature WISHING_COMPASS;
    public static MetalDetectorFeature METAL_DETECTOR;
    public static PowderChestFeature POWDER_CHESTS;
    public static ChestLootFeature CHEST_LOOT;
    public static NucleusProfitFeature NUCLEUS_PROFIT;
    public static WormAlertFeature WORM_ALERT;
    public static GoldenGoblinFeature GOLDEN_GOBLIN;
    public static AreaWallsFeature HOLLOWS_WALLS;
    public static DianaTrackerFeature DIANA;
    public static vi.modid.diana.CocoonMarkerFeature COCOON_MARKER;
    public static vi.modid.diana.GriffinOnlyFeature GRIFFIN_ONLY;
    public static vi.modid.diana.DianaHighlightFeature DIANA_HIGHLIGHT;
    public static vi.modid.diana.BurrowFinderFeature BURROW_FINDER;
    public static vi.modid.diana.BurrowSpeedFeature BURROW_SPEED;
    public static ShardPlannerFeature SHARD_PLANNER;
    public static HuntingTrackerFeature HUNTING_TRACKER;
    public static ChocolateShopFeature CHOCOLATE_SHOP;
    public static SvenT5Feature SVEN_T5;
    public static SlayerHighlightFeature SLAYER_HIGHLIGHT;
    public static FishingFeature FISHING;
    public static HookTimerFeature HOOK_TIMER;
    public static ForagingFeature FORAGING;
    public static ForagingBeaconFeature FORAGING_BEACON;
    public static RareDropAnimationFeature RARE_DROPS;
    public static PartyGlowFeature PARTY_GLOW;
    public static MinionFuelFeature MINION_FUEL;
    public static MinionProfitFeature MINION_PROFIT;
    public static UbikCubeFeature UBIK_CUBE;
    public static vi.modid.rift.SplitOrStealFeature SPLIT_OR_STEAL;
    public static AlertsFeature ALERTS;
    public static SeaCreatureAlertFeature SEA_CREATURE_ALERT;
    public static BaitWarningFeature BAIT_WARNING;
    public static SlayerTimerFeature SLAYER_TIMER;
    public static CalendarFeature CALENDAR;
    public static ChatCleanupFeature CHAT_CLEANUP;
    public static WaypointsFeature WAYPOINTS;
    public static RoutesFeature MINING_ROUTES;
    public static RoutesFeature FORAGING_ROUTES;
    public static PriceTooltipFeature PRICE_TOOLTIP;
    public static MiningInfoFeature MINING_INFO;
    public static PetDisplayFeature PET_DISPLAY;
    public static vi.modid.pets.PetWheelFeature PET_WHEEL;
    public static PestAlertFeature PEST_ALERT;
    public static PestSwapFeature PEST_SWAP;
    public static TrophyChecklistFeature TROPHY_CHECKLIST;
    public static HoppityEggFeature HOPPITY_EGG;
    public static AbilityCooldownFeature ABILITY_COOLDOWNS;
    public static vi.modid.combat.DeployableFeature DEPLOYABLES;
    public static DungeonDebugFeature DUNGEON_DEBUG;
    public static DungeonSplitsFeature DUNGEON_SPLITS;
    public static DungeonInfoFeature DUNGEON_INFO;
    public static vi.modid.dungeons.DungeonMapFeature DUNGEON_MAP;
    public static DungeonWaypointsFeature DUNGEON_WAYPOINTS;
    public static DungeonAlertsFeature DUNGEON_ALERTS;
    public static DeathSaveFeature DEATH_SAVE;
    public static DeathTrackerFeature DEATH_TRACKER;
    public static PartyFinderFeature PARTY_FINDER;
    public static LeapHelperFeature LEAP_HELPER;
    public static TerminalsFeature TERMINALS;
    public static ChestValueFeature CHEST_VALUE;
    public static vi.modid.dungeons.DungeonProfitFeature DUNGEON_PROFIT;
    public static vi.modid.dungeons.SecretChimeFeature SECRET_CHIME;
    public static GlaciteTunnelsFeature GLACITE_TUNNELS;
    public static InfernoMinionsFeature INFERNO_MINIONS;
    public static DungeonsRngMeterFeature DUNGEONS_RNG_METER;
    public static AttributeShardProgressFeature ATTRIBUTE_SHARD_PROGRESS;
    public static vi.modid.compat.OtherModsFeature OTHER_MODS;
    public static vi.modid.slayer.SlayerLootFeature SLAYER_LOOT;
    public static vi.modid.kuudra.KuudraRunFeature KUUDRA_RUN;
    public static vi.modid.kuudra.KuudraProfitFeature KUUDRA_PROFIT;
    public static vi.modid.farming.VisitorsFeature VISITORS;
    public static vi.modid.farming.CropFeverFeature CROP_FEVER;
    public static vi.modid.greenhouse.GreenhouseFeature GREENHOUSE;
    public static vi.modid.greenhouse.GreenhousePanelFeature GREENHOUSE_PANEL;
    public static vi.modid.mining.GlaciteFeature GLACITE;
    public static vi.modid.items.SackLogFeature SACK_LOG;
    public static vi.modid.itemsearch.ItemSearchFeature ITEM_SEARCH;
    public static vi.modid.itemsearch.ShoppingListFeature SHOPPING_LIST;
    public static vi.modid.combat.QuiverWarningFeature QUIVER_WARNING;
    public static vi.modid.cakes.CakeReminderFeature CENTURY_CAKES;

    public static vi.modid.bazaar.BazaarAlertFeature BAZAAR_ALERTS;
    public static vi.modid.misc.BuffTimersFeature BUFF_TIMERS;
    public static vi.modid.mining.ForgeTimersFeature FORGE_TIMERS;

    private Features() {}

    public static void registerAll() {
        MOD_SETTINGS = FeatureRegistry.register(new ModSettingsFeature());
        MISC_SETTINGS = FeatureRegistry.register(new MiscSettingsFeature());
        ALERTS = FeatureRegistry.register(new AlertsFeature());
        OTHER_MODS = FeatureRegistry.register(new vi.modid.compat.OtherModsFeature());
        OTHER_MODS.settingsOnly();

        FeatureRegistry.register(new Feature("crop_milestone_hud", "Crop Milestone HUD",
                "(placeholder) Shows progress to your next crop milestone.", Category.FARMING))
                .add(new Setting.Slider("scale", "HUD Scale", 1.0, 0.5, 2.0, 0.1));

        PEST_ALERT = FeatureRegistry.register(new PestAlertFeature());
        PEST_SWAP = FeatureRegistry.register(new PestSwapFeature());
        VISITORS = FeatureRegistry.register(new vi.modid.farming.VisitorsFeature());
        CROP_FEVER = FeatureRegistry.register(new vi.modid.farming.CropFeverFeature());
        GREENHOUSE = FeatureRegistry.register(new vi.modid.greenhouse.GreenhouseFeature(vi.modid.client.GreenhouseClient::openScreen));
        GREENHOUSE_PANEL = FeatureRegistry.register(new vi.modid.greenhouse.GreenhousePanelFeature(vi.modid.client.GreenhouseClient::forgetPlants));

        FISHING = FeatureRegistry.register(new FishingFeature());
        HOOK_TIMER = FeatureRegistry.register(new HookTimerFeature());

        SEA_CREATURE_ALERT = FeatureRegistry.register(new SeaCreatureAlertFeature());
        BAIT_WARNING = FeatureRegistry.register(new BaitWarningFeature());
        TROPHY_CHECKLIST = FeatureRegistry.register(new TrophyChecklistFeature());

        MINING_PROFIT = FeatureRegistry.register(new MiningProfitFeature());
        MINING_INFO = FeatureRegistry.register(new MiningInfoFeature());
        GLACITE = FeatureRegistry.register(new vi.modid.mining.GlaciteFeature());
        FORGE_TIMERS = FeatureRegistry.register(new vi.modid.mining.ForgeTimersFeature());

        CH_STATE = new CrystalHollowsState();
        JUNGLE_CHEESE = FeatureRegistry.register(new JungleCheeseFeature(CH_STATE));
        CH_PLACES = new HollowsPlaces(CH_STATE);
        CRYSTAL_PATH = FeatureRegistry.register(new CrystalPathFeature(CH_STATE, CH_PLACES));
        HOLLOWS_MAP = FeatureRegistry.register(new HollowsMapFeature(CH_PLACES));
        WISHING_COMPASS = FeatureRegistry.register(new CompassFeature(CH_STATE, CH_PLACES));
        METAL_DETECTOR = FeatureRegistry.register(new MetalDetectorFeature(CH_STATE));
        POWDER_CHESTS = FeatureRegistry.register(new PowderChestFeature(CH_STATE));
        CHEST_LOOT = FeatureRegistry.register(new ChestLootFeature());
        NUCLEUS_PROFIT = FeatureRegistry.register(new NucleusProfitFeature());
        WORM_ALERT = FeatureRegistry.register(new WormAlertFeature(CH_STATE));
        GOLDEN_GOBLIN = FeatureRegistry.register(new GoldenGoblinFeature(CH_STATE));
        HOLLOWS_WALLS = FeatureRegistry.register(new AreaWallsFeature(CH_STATE));
        MINING_ROUTES = FeatureRegistry.register(new RoutesFeature(RoutesFeature.Kind.MINING));

        FORAGING = FeatureRegistry.register(new ForagingFeature());
        FORAGING_BEACON = FeatureRegistry.register(new ForagingBeaconFeature());
        FORAGING_ROUTES = FeatureRegistry.register(new RoutesFeature(RoutesFeature.Kind.FORAGING));

        FeatureRegistry.register(new Feature("experiments_helper", "Experiments Helper",
                "(placeholder) Helps with Enchanting and Alchemy experiments.", Category.ENCHANTING_ALCHEMY));

        SHARD_PLANNER = FeatureRegistry.register(new ShardPlannerFeature());
        HUNTING_TRACKER = FeatureRegistry.register(new HuntingTrackerFeature());

        ABILITY_COOLDOWNS = FeatureRegistry.register(new AbilityCooldownFeature());
        QUIVER_WARNING = FeatureRegistry.register(new vi.modid.combat.QuiverWarningFeature());
        DEPLOYABLES = FeatureRegistry.register(new vi.modid.combat.DeployableFeature());

        FeatureRegistry.register(new Feature("damage_display", "Damage Display",
                "(placeholder) Shows damage numbers.", Category.COMBAT));

        SLAYER_TIMER = FeatureRegistry.register(new SlayerTimerFeature());
        SLAYER_LOOT = FeatureRegistry.register(new vi.modid.slayer.SlayerLootFeature());
        SVEN_T5 = FeatureRegistry.register(new SvenT5Feature());
        SLAYER_HIGHLIGHT = FeatureRegistry.register(new SlayerHighlightFeature());

        KUUDRA_RUN = FeatureRegistry.register(new vi.modid.kuudra.KuudraRunFeature());
        KUUDRA_PROFIT = FeatureRegistry.register(new vi.modid.kuudra.KuudraProfitFeature());

        DUNGEON_SPLITS = FeatureRegistry.register(new DungeonSplitsFeature());
        DUNGEON_INFO = FeatureRegistry.register(new DungeonInfoFeature());
        DUNGEON_MAP = FeatureRegistry.register(new vi.modid.dungeons.DungeonMapFeature());
        DUNGEON_WAYPOINTS = FeatureRegistry.register(new DungeonWaypointsFeature());
        DUNGEON_ALERTS = FeatureRegistry.register(new DungeonAlertsFeature());
        DEATH_TRACKER = FeatureRegistry.register(new DeathTrackerFeature());
        DEATH_SAVE = FeatureRegistry.register(new DeathSaveFeature());
        PARTY_FINDER = FeatureRegistry.register(new PartyFinderFeature());
        LEAP_HELPER = FeatureRegistry.register(new LeapHelperFeature());
        TERMINALS = FeatureRegistry.register(new TerminalsFeature());
        CHEST_VALUE = FeatureRegistry.register(new ChestValueFeature());
        DUNGEON_PROFIT = FeatureRegistry.register(new vi.modid.dungeons.DungeonProfitFeature());
        SECRET_CHIME = FeatureRegistry.register(new vi.modid.dungeons.SecretChimeFeature());
        DUNGEON_DEBUG = FeatureRegistry.register(new DungeonDebugFeature());

        UBIK_CUBE = FeatureRegistry.register(new UbikCubeFeature(
                vi.modid.client.UbikCubeClient::startNow, vi.modid.client.UbikCubeClient::clear));
        SPLIT_OR_STEAL = FeatureRegistry.register(new vi.modid.rift.SplitOrStealFeature(vi.modid.client.SplitOrStealClient::reset));

        DIANA = FeatureRegistry.register(new DianaTrackerFeature());
        BURROW_FINDER = FeatureRegistry.register(new vi.modid.diana.BurrowFinderFeature());
        BURROW_SPEED = FeatureRegistry.register(new vi.modid.diana.BurrowSpeedFeature(vi.modid.client.BurrowSpeedClient::resetBest));
        GRIFFIN_ONLY = FeatureRegistry.register(new vi.modid.diana.GriffinOnlyFeature());
        COCOON_MARKER = FeatureRegistry.register(new vi.modid.diana.CocoonMarkerFeature());
        DIANA_HIGHLIGHT = FeatureRegistry.register(new vi.modid.diana.DianaHighlightFeature());
        CHOCOLATE_SHOP = FeatureRegistry.register(new ChocolateShopFeature());
        HOPPITY_EGG = FeatureRegistry.register(new HoppityEggFeature());
        RARE_DROPS = FeatureRegistry.register(new RareDropAnimationFeature());
        PARTY_GLOW = FeatureRegistry.register(new PartyGlowFeature());
        MINION_FUEL = FeatureRegistry.register(new MinionFuelFeature());
        MINION_PROFIT = FeatureRegistry.register(new MinionProfitFeature());
        CHAT_CLEANUP = FeatureRegistry.register(new ChatCleanupFeature());
        WAYPOINTS = FeatureRegistry.register(new WaypointsFeature());
        CALENDAR = FeatureRegistry.register(new CalendarFeature());
        PRICE_TOOLTIP = FeatureRegistry.register(new PriceTooltipFeature());
        PET_DISPLAY = FeatureRegistry.register(new PetDisplayFeature());
        PET_WHEEL = FeatureRegistry.register(new vi.modid.pets.PetWheelFeature(() -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.setScreenAndShow(new vi.modid.client.gui.PetWheelEditScreen(mc.gui.screen(), null));
        }));
        BUFF_TIMERS = FeatureRegistry.register(new vi.modid.misc.BuffTimersFeature());
        BAZAAR_ALERTS = FeatureRegistry.register(new vi.modid.bazaar.BazaarAlertFeature());
        ITEM_SEARCH = FeatureRegistry.register(new vi.modid.itemsearch.ItemSearchFeature(
                vi.modid.client.ItemSearchClient::forgetAll));
        SHOPPING_LIST = FeatureRegistry.register(new vi.modid.itemsearch.ShoppingListFeature(
                () -> vi.modid.client.ItemSearchClient.openPicker(net.minecraft.client.Minecraft.getInstance().gui.screen())));
        SACK_LOG = FeatureRegistry.register(new vi.modid.items.SackLogFeature());
        CENTURY_CAKES = FeatureRegistry.register(new vi.modid.cakes.CakeReminderFeature(vi.modid.client.CakeReminderClient::forget));

        GLACITE_TUNNELS = FeatureRegistry.register(new GlaciteTunnelsFeature());
        INFERNO_MINIONS = FeatureRegistry.register(new InfernoMinionsFeature());
        DUNGEONS_RNG_METER = FeatureRegistry.register(new DungeonsRngMeterFeature());
        ATTRIBUTE_SHARD_PROGRESS = FeatureRegistry.register(new AttributeShardProgressFeature());
    }
}
