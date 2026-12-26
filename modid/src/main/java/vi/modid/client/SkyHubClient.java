package vi.modid.client;

import com.mojang.blaze3d.platform.InputConstants;
import vi.modid.client.gui.SkyHubScreen;
import vi.modid.core.ConfigManager;
import vi.modid.core.Features;
import vi.modid.crystalhollows.CrystalHollowsClient;
import vi.modid.hud.HudManager;
import vi.modid.hunting.ShardData;
import vi.modid.hunting.ShardOwnership;
import vi.modid.render.WorldRender;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SkyHubClient implements ClientModInitializer {
    public static final String MOD_ID = "modbyvi";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static KeyMapping openMenuKey;

    @Override
    public void onInitializeClient() {
        Features.registerAll();
        var configDir = FabricLoader.getInstance().getConfigDir();
        ConfigManager.init(configDir);
        vi.modid.core.Profiles.init(configDir); // before every tracker, they load their files from it
        ProfilesClient.register();
        Features.MINING_PROFIT.init(configDir);
        Features.HUNTING_TRACKER.init();
        Features.DIANA.init(configDir);
        Features.FISHING.init(configDir);
        Features.FORAGING.init(configDir);
        Features.SLAYER_TIMER.init();
        Features.CHAT_CLEANUP.init(configDir);
        Features.WAYPOINTS.init(configDir);
        Features.DUNGEON_SPLITS.init();
        Features.PARTY_FINDER.init(configDir);
        ShardData.init(configDir);
        ShardOwnership.init();
        vi.modid.minions.MinionStore.init();
        Features.GLACITE_TUNNELS.init();
        Features.INFERNO_MINIONS.init();
        Features.DUNGEONS_RNG_METER.init();
        Features.ATTRIBUTE_SHARD_PROGRESS.init();
        vi.modid.lodestone.HypixelLocation.register();
        vi.modid.lodestone.attributes.AttributeMenuScanner.register(vi.modid.lodestone.attributes.AttributeShardProgressFeature.LOGGER);
        vi.modid.lodestone.attributes.AttributeSiphonTracker.register(vi.modid.lodestone.attributes.AttributeShardProgressFeature.LOGGER);
        vi.modid.lodestone.attributes.AttributeShardTooltip.register(Features.ATTRIBUTE_SHARD_PROGRESS);
        HudManager.init(Features.MOD_SETTINGS);
        WorldRender.init();
        MiningProfitClient.register(Features.MINING_PROFIT);
        DianaClient.register(Features.DIANA);
        GriffinClient.register(Features.GRIFFIN_ONLY);
        BurrowSpeedClient.register(Features.BURROW_SPEED, configDir);
        BurrowFinderClient.register(Features.BURROW_FINDER);
        CocoonMarkerClient.register(Features.COCOON_MARKER);
        DianaHighlightClient.register(Features.DIANA_HIGHLIGHT);
        HuntingClient.register(Features.SHARD_PLANNER, Features.HUNTING_TRACKER, Features.CHOCOLATE_SHOP);
        ChocolateShopClient.register(Features.CHOCOLATE_SHOP);
        SvenT5Client.register(Features.SVEN_T5);
        SlayerHighlightClient.register(Features.SLAYER_HIGHLIGHT);
        registerSkyBlockData();
        FishingClient.register(Features.FISHING);
        HookTimerClient.register(Features.HOOK_TIMER);
        ForagingClient.register(Features.FORAGING);
        ForagingBeaconClient.register(Features.FORAGING_BEACON);
        RareDropAnimationClient.register(Features.RARE_DROPS);
        vi.modid.party.PartyGlowClient.register(Features.PARTY_GLOW);
        MinionProfitClient.register(Features.MINION_PROFIT, configDir);
        MinionClient.register(Features.MINION_FUEL);
        UbikCubeClient.register(Features.UBIK_CUBE);
        SplitOrStealClient.register(Features.SPLIT_OR_STEAL);
        CakeReminderClient.register(Features.CENTURY_CAKES, configDir);
        vi.modid.alerts.Alerts.register(Features.ALERTS);
        SeaCreatureAlertClient.register(Features.SEA_CREATURE_ALERT);
        BaitWarningClient.register(Features.BAIT_WARNING);
        SlayerTimerClient.register(Features.SLAYER_TIMER);
        CalendarClient.register(Features.CALENDAR);
        ChatCleanupClient.register(Features.CHAT_CLEANUP);
        WaypointsClient.register(Features.WAYPOINTS);
        RoutesClient.register(Features.MINING_ROUTES, Features.FORAGING_ROUTES);
        PriceTooltipClient.register(Features.PRICE_TOOLTIP);
        MiningInfoClient.register(Features.MINING_INFO);
        PetDisplayClient.register(Features.PET_DISPLAY);
        PetXpClient.register();
        BuffTimersClient.register(Features.BUFF_TIMERS, FabricLoader.getInstance().getConfigDir());
        ForgeTimersClient.register(Features.FORGE_TIMERS, configDir);
        BazaarAlertClient.register(Features.BAZAAR_ALERTS, configDir);
        PestAlertClient.register(Features.PEST_ALERT);
        PestSwapClient.register(Features.PEST_SWAP);
        TrophyChecklistClient.register(Features.TROPHY_CHECKLIST, Features.FISHING);
        HoppityEggClient.register(Features.HOPPITY_EGG);
        AbilityCooldownClient.register(Features.ABILITY_COOLDOWNS);
        DeployableClient.register(Features.DEPLOYABLES);
        // gaps filled from other SkyBlock mods (display / alerts only)
        Features.OTHER_MODS.install();
        Features.SLAYER_LOOT.install(configDir);
        Features.KUUDRA_RUN.init();
        vi.modid.kuudra.KuudraRun.register();
        Features.KUUDRA_RUN.register();
        Features.KUUDRA_PROFIT.install();
        vi.modid.kuudra.KuudraRun.onEnd(Features.KUUDRA_PROFIT::runEnded);
        Features.VISITORS.install();
        Features.CROP_FEVER.install();
        GreenhouseClient.register(Features.GREENHOUSE, Features.GREENHOUSE_PANEL);
        Features.GLACITE.install();
        Features.SACK_LOG.install();
        Features.QUIVER_WARNING.install();
        registerDungeons();
        vi.modid.whatsnew.WhatsNew.register(configDir);
        ProfitSummaryClient.register();
        vi.modid.core.SettingsTidy.apply(); // after every feature has added its settings

        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        CrystalHollowsClient.register(category);
        BurrowFinderClient.registerKey(category);
        vi.modid.crystalhollows.HollowsClient.register(configDir);
        PetWheelClient.register(Features.PET_WHEEL, category);
        ItemSearchClient.register(Features.ITEM_SEARCH, category, FabricLoader.getInstance().getConfigDir());
        ShoppingListPanel.register(Features.SHOPPING_LIST);
        openMenuKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.modbyvi.open", InputConstants.Type.KEYBOARD, InputConstants.KEY_RSHIFT, category));
        Features.MOD_SETTINGS.menuKey.attach(openMenuKey);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (openMenuKey.consumeClick()) {
                mc.setScreenAndShow(new SkyHubScreen());
            }
        });

        // Bare /lodestone opens the settings menu, same as the keybind -- matches Lodestone's
        // own root command so the keybind/macro habit carries over (lodestone inferno fuel ...
        // already has its own subtree registered separately in InfernoMinionsClient; Brigadier
        // merges both under the same "lodestone" literal).
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register(
                (dispatcher, registryAccess) -> dispatcher.register(
                        net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("lodestone")
                                .executes(ctx -> {
                                    Minecraft.getInstance().schedule(() -> Minecraft.getInstance().setScreenAndShow(new SkyHubScreen()));
                                    return 1;
                                })
                                .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("help").executes(ctx -> {
                                    for (String line : HELP) Chat.say(line);
                                    return 1;
                                }))
                                .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("profit")
                                        .executes(ctx -> {
                                            Minecraft.getInstance().schedule(vi.modid.client.gui.ProfitSummaryScreen::open);
                                            return 1;
                                        }))
                                .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("profile")
                                        .executes(ctx -> {
                                            ProfilesClient.show();
                                            return 1;
                                        })
                                        .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("claim").executes(ctx -> {
                                            ProfilesClient.claim();
                                            return 1;
                                        })))
                                .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("search").executes(ctx -> {
                                    Minecraft.getInstance().schedule(ItemSearchClient::openSearch);
                                    return 1;
                                }))
                                .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("gui")
                                        .executes(ctx -> {
                                            Minecraft.getInstance().schedule(() -> Minecraft.getInstance().setScreenAndShow(new SkyHubScreen()));
                                            return 1;
                                        }))));

        LOGGER.info("SkyHub loaded");
    }

    private static final String[] HELP = {
            "/lodestone - open the menu",
            "/lodestone search - find any item you own",
            "/lodestone greenhouse - plan your greenhouse and see which mutations to grow",
            "/lodestone whatsnew - what changed in each version",
            "/lodestone profit - profit from all trackers",
            "/lodestone profile - which SkyBlock profile the trackers show",
            "/lodestone inferno fuel <slot> <type> - set Inferno minion fuel",
            "/lodestone jungle - turn the jungle key requirement on or off (for testing)",
            "/vidwp import - dungeon waypoints copied from Odin",
            "/viwp - waypoints, /viroute - routes, /vishards - shard counts, /viavoid - party avoid list"};

    /** Dungeon run state (shared) and every dungeon feature. */
    private static void registerDungeons() {
        vi.modid.core.TestMode.register(); // REMOVE AT FIRST RELEASE
        vi.modid.dungeons.DungeonRun.register();
        ClientTickEvents.END_CLIENT_TICK.register(mc ->
                vi.modid.dungeons.DungeonRun.setDebug(Features.DUNGEON_DEBUG.debug.get()));
        DungeonSplitsClient.register(Features.DUNGEON_SPLITS);
        DungeonInfoClient.register(Features.DUNGEON_INFO);
        DungeonMapClient.register(Features.DUNGEON_MAP);
        DungeonWaypointsClient.register(Features.DUNGEON_WAYPOINTS);
        DungeonAlertsClient.register(Features.DUNGEON_ALERTS);
        DeathTrackerClient.register(Features.DEATH_TRACKER);
        DeathSaveClient.register(Features.DEATH_SAVE);
        PartyFinderClient.register(Features.PARTY_FINDER);
        LeapHelperClient.register(Features.LEAP_HELPER);
        TerminalsClient.register(Features.TERMINALS);
        ChestValueClient.register(Features.CHEST_VALUE);
        Features.DUNGEON_PROFIT.install();
        DungeonSecretChimeClient.register(Features.SECRET_CHIME);
        GlaciteTunnelsClient.register(Features.GLACITE_TUNNELS);
        InfernoMinionsClient.register(Features.INFERNO_MINIONS);
        DungeonsRngMeterClient.register(Features.DUNGEONS_RNG_METER);
    }

    /** Island detection and the shared item feed (sack messages + inventory gains) used by several trackers. */
    private static void registerSkyBlockData() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            vi.modid.skyblock.SkyBlockLocation.tick(mc);
            vi.modid.skyblock.ItemFeed.setDebug(Features.MOD_SETTINGS.debug.get());
            vi.modid.skyblock.ItemFeed.tick(mc);
        });
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (!overlay) vi.modid.skyblock.ItemFeed.onChat(message, vi.modid.skyblock.Text.strip(message.getString()));
        });
    }
}
