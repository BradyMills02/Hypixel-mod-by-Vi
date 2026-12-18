package vi.modid.party;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Optional bridge to the Hypixel Mod API mod ("hypixel-mod-api"). Every Hypixel class is only touched
 * inside {@link Impl}, which is only loaded when that mod is installed, so Mod by Vi still runs without it.
 */
final class PartyModApi {
    private static Boolean available;

    private PartyModApi() {}

    static boolean available() {
        if (available == null) available = FabricLoader.getInstance().isModLoaded("hypixel-mod-api");
        return available;
    }

    static void init() {
        if (!available()) {
            PartyTracker.log("Hypixel Mod API not installed; using chat messages only.");
            return;
        }
        try {
            Impl.init();
        } catch (Throwable t) {
            available = false;
            vi.modid.client.SkyHubClient.LOGGER.warn("[PartyGlow] Hypixel Mod API hookup failed, using chat only", t);
        }
    }

    static void requestPartyInfo() {
        if (!available()) return;
        try {
            Impl.request();
        } catch (Throwable t) {
            PartyTracker.log("party info request failed: " + t);
        }
    }

    private static final class Impl {
        static void init() {
            var api = net.hypixel.modapi.HypixelModAPI.getInstance();
            api.createHandler(net.hypixel.modapi.packet.impl.clientbound.ClientboundPartyInfoPacket.class, packet ->
                    net.minecraft.client.Minecraft.getInstance().execute(() ->
                            PartyTracker.setFromModApi(packet.isInParty(), packet.getMembers())));
            // When we (re)join Hypixel, ask once for the current party.
            api.createHandler(net.hypixel.modapi.packet.impl.clientbound.ClientboundHelloPacket.class, packet ->
                    net.minecraft.client.Minecraft.getInstance().execute(PartyTracker::requestRefreshSoon));
        }

        static void request() {
            boolean sent = net.hypixel.modapi.HypixelModAPI.getInstance()
                    .sendPacket(new net.hypixel.modapi.packet.impl.serverbound.ServerboundPartyInfoPacket());
            PartyTracker.log("asked Hypixel Mod API for party info, sent=" + sent);
        }
    }
}
