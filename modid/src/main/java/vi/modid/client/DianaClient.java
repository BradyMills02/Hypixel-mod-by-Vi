package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import vi.modid.diana.DianaTrackerFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.lodestone.sacks.SackLedger;
import vi.modid.lodestone.sacks.SackMessages;
import vi.modid.skyblock.Text;

/** Minecraft-facing glue for the Diana tracker: chat hook, helmet reader, HUD overlay. */
public final class DianaClient {
    private static final String CROWN_ID = "CROWN_OF_AVARICE";
    private static final SackLedger LEDGER = new SackLedger(false);

    private static DianaTrackerFeature feature;
    private static int ticks;
    private static ItemStack lastCrown;

    private DianaClient() {}

    public static void register(DianaTrackerFeature f) {
        feature = f;

        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay) return;
            String plain = message.getString();
            feature.onChat(plain); // runs even when disabled, to track "digging in the Hub" for other features
            if (!feature.isEnabled()) return;
            SackMessages.ifSupercraftMessage(plain, LEDGER::crafted);
            if (plain.trim().startsWith("[Sacks]")) {
                String hover = Text.allHoverText(message); // added and removed items are two separate hovers
                if (hover != null && !vi.modid.skyblock.ItemFeed.sackMenuRecently()) for (SackLedger.Change e : LEDGER.read(hover)) feature.onSackItem(e.name(), e.amount());
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            feature.tick();
            if (mc.player == null || ++ticks % 5 != 0) return;
            feature.onIsland(FishingClient.island()); // also with the tracker off: Mining Profit asks if you're digging
            if (feature.isEnabled()) readHelmet(mc);
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> feature.saveOnExit());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> feature.saveOnExit());

        HudManager.register(new HudWidget("Diana Loot", f.lootX, f.lootY, f.lootScale,
                () -> f.isEnabled() && GriffinClient.shows() && f.showLoot.get(), preview -> DianaHud.loot(f, preview)).interactive()
                .where(HudWidget.Where.HUB).when(HudWidget.When.DIANA));
        HudManager.register(new HudWidget("Diana Mobs", f.mobsX, f.mobsY, f.mobsScale,
                () -> f.isEnabled() && GriffinClient.shows() && f.showMobs.get(), preview -> DianaHud.mobs(f, preview)).interactive()
                .where(HudWidget.Where.HUB).when(HudWidget.When.DIANA));
        HudManager.register(new HudWidget("Diana Treasures", f.treasuresX, f.treasuresY, f.treasuresScale,
                () -> f.isEnabled() && GriffinClient.shows() && f.showTreasures.get(), preview -> DianaHud.treasures(f, preview)).interactive()
                .where(HudWidget.Where.HUB).when(HudWidget.When.DIANA));
        HudManager.register(new HudWidget("Diana Stats", f.statsX, f.statsY, f.statsScale,
                () -> f.isEnabled() && GriffinClient.shows() && f.showStats.get(), preview -> DianaHud.stats(f, preview))
                .where(HudWidget.Where.HUB).when(HudWidget.When.DIANA));
        HudManager.register(new HudWidget("Crown of Avarice", f.crownX, f.crownY, f.crownScale,
                () -> f.isEnabled() && GriffinClient.shows() && f.showCrown.get(), preview -> DianaHud.crown(f, crownIcon(), preview)).interactive()
                .where(HudWidget.Where.HUB).when(HudWidget.When.DIANA));
    }

    /** Reads the Crown of Avarice's SkyBlock data: id, uuid and collected_coins. */
    private static void readHelmet(Minecraft mc) {
        ItemStack head = mc.player.getItemBySlot(EquipmentSlot.HEAD);
        CustomData data = head.isEmpty() ? null : head.get(DataComponents.CUSTOM_DATA);
        if (data == null) { feature.onHelmet(null, 0); return; }
        CompoundTag tag = data.copyTag();
        if (!CROWN_ID.equals(tag.getStringOr("id", ""))) { feature.onHelmet(null, 0); return; }
        String uuid = tag.getStringOr("uuid", "");
        long coins = tag.getLongOr("collected_coins", -1L);
        if (uuid.isEmpty() || coins < 0) {
            if (feature.debug.get()) SkyHubClient.LOGGER.info("[diana crown] crown without uuid/collected_coins: {}", tag);
            feature.onHelmet(null, 0);
            return;
        }
        lastCrown = head.copy();
        feature.onHelmet(uuid, coins);
    }

    /** The last Crown of Avarice you wore, for the crown panel's icon (a plain gold helmet before that). */
    private static ItemStack crownIcon() {
        return lastCrown != null ? lastCrown : new ItemStack(Items.GOLDEN_HELMET);
    }
}
