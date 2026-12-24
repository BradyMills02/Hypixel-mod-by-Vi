package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import vi.modid.diana.SkyBlockItems;
import vi.modid.items.ItemBreakdown;
import vi.modid.items.PriceTooltipFeature;
import vi.modid.mining.BazaarPrices;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.LowestBinPrices;
import vi.modid.skyblock.Text;

import java.util.List;

/** Appends price lines to tooltips of SkyBlock items (anything with a SkyBlock item id). */
public final class PriceTooltipClient {
    private static PriceTooltipFeature feature;

    private PriceTooltipClient() {}

    public static void register(PriceTooltipFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!feature.isEnabled()) return;
            ItemPricer.tickShared();
            if (feature.breakdown.get()) LowestBinPrices.SHARED.tick();
        });
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> onTooltip(stack, lines));
        PriceBreakdownPanel.register(f);
    }

    private static void onTooltip(ItemStack stack, List<Component> lines) {
        if (feature == null || !feature.isEnabled() || stack.isEmpty()) return;
        String id = Text.skyblockId(stack);
        if (id.isEmpty()) return;
        if (feature.breakdown.get()) PriceBreakdownPanel.hovered(stack);
        int n = Math.max(1, stack.getCount());
        boolean added = false;

        if (feature.bazaar.get()) {
            BazaarPrices bz = ItemPricer.bazaar();
            String bzId = ItemBreakdown.bazaarId(stack.get(DataComponents.CUSTOM_DATA).copyTag());
            double buy = bz.price(bzId, true), sell = bz.price(bzId, false);
            if (buy > 0 || sell > 0) {
                lines.add(Component.empty());
                added = true;
                lines.add(Component.literal("Bazaar buy: ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(buy > 0 ? Text.coins(buy) : "-").withStyle(ChatFormatting.GOLD))
                        .append(Component.literal("  sell: ").withStyle(ChatFormatting.GRAY))
                        .append(Component.literal(sell > 0 ? Text.coins(sell) : "-").withStyle(ChatFormatting.GOLD)));
                if (feature.stack.get() && n > 1) {
                    lines.add(Component.literal("Stack of " + n + ": ").withStyle(ChatFormatting.DARK_GRAY)
                            .append(Component.literal(Text.coins(buy * n) + " / " + Text.coins(sell * n)).withStyle(ChatFormatting.YELLOW)));
                }
            }
        }
        if (feature.npc.get()) {
            SkyBlockItems.Info info = ItemPricer.items().byId(id);
            if (info != null && info.npcPrice() > 0) {
                if (!added) lines.add(Component.empty());
                String stackPart = feature.stack.get() && n > 1 ? "  (stack " + Text.coins(info.npcPrice() * n) + ")" : "";
                lines.add(Component.literal("NPC sell: ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(Text.coins(info.npcPrice()) + stackPart).withStyle(ChatFormatting.GOLD)));
            }
        }
    }
}
