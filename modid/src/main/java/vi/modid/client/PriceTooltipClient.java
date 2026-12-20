package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.items.EnchantXp;
import vi.modid.items.ItemBreakdown;
import vi.modid.diana.SkyBlockItems;
import vi.modid.items.PriceTooltipFeature;
import vi.modid.mining.BazaarPrices;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.LowestBinPrices;
import vi.modid.skyblock.Text;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Appends price lines to tooltips of SkyBlock items (anything with a SkyBlock item id). */
public final class PriceTooltipClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static PriceTooltipFeature feature;
    private static final Set<String> logged = new HashSet<>();

    /** Experience Bottles on the Bazaar: id, short name, XP each (from the in-game item descriptions). */
    private record Bottle(String id, String name, long xp) {}
    private static final List<Bottle> BOTTLES = List.of(
            new Bottle("GRAND_EXP_BOTTLE", "Grand", 1_500),
            new Bottle("TITANIC_EXP_BOTTLE", "Titanic", 250_000),
            new Bottle("COLOSSAL_EXP_BOTTLE", "Colossal", 500_000));

    private PriceTooltipClient() {}

    public static void register(PriceTooltipFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!feature.isEnabled()) return;
            ItemPricer.tickShared();
            if (feature.breakdown.get()) LowestBinPrices.SHARED.tick();
        });
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> onTooltip(stack, lines));
    }

    private static void onTooltip(ItemStack stack, List<Component> lines) {
        if (feature == null || !feature.isEnabled() || stack.isEmpty()) return;
        String id = Text.skyblockId(stack);
        if (id.isEmpty()) return;
        int n = Math.max(1, stack.getCount());
        boolean added = false;

        if (feature.bazaar.get()) {
            BazaarPrices bz = ItemPricer.bazaar();
            double buy = bz.price(id, true), sell = bz.price(id, false);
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
        if (feature.breakdown.get()) breakdown(stack, lines);
    }

    private static void breakdown(ItemStack stack, List<Component> lines) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return;
        CompoundTag tag = data.copyTag();
        if (feature.debug.get()) {
            String key = tag.getStringOr("id", "") + "#" + tag.hashCode();
            if (logged.add(key)) LOGGER.info("[price breakdown] {} {}", Text.name(stack), tag);
        }
        List<ItemBreakdown.Part> parts = ItemBreakdown.parts(tag);
        // Only worth a breakdown when something was added to the item (a plain item is just its base price).
        boolean upgraded = parts.stream().anyMatch(p -> p.kind() != ItemBreakdown.Kind.BASE);
        if (!upgraded) return;

        double total = 0;
        boolean missingPrice = false;
        int levels = 0;
        long points = 0;
        boolean missingXp = false;
        for (ItemBreakdown.Part p : parts) {
            total += p.coins();
            if (p.coins() <= 0) missingPrice = true;
            if (p.xpLevels() > 0) {
                levels += p.xpLevels();
                // Cheapest way: collect exactly this many levels from 0, apply, repeat.
                points += EnchantXp.pointsForLevel(p.xpLevels());
            }
            if (p.xpUnknown()) missingXp = true;
        }
        boolean showXp = feature.xpLevels.get() && levels > 0;
        boolean full = !feature.shiftOnly.get() || shiftDown();

        lines.add(Component.empty());
        if (!full) {
            MutableComponent l = Component.literal("Build cost: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(Text.coins(total) + (missingPrice ? "+" : "")).withStyle(ChatFormatting.GOLD));
            if (showXp) l.append(Component.literal("  XP: ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(Text.count(levels) + " lvl" + (missingXp ? "+" : "")).withStyle(ChatFormatting.GREEN));
            lines.add(l);
            lines.add(Component.literal("Hold Shift for the price breakdown").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }

        lines.add(Component.literal("Price Breakdown").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        for (ItemBreakdown.Part p : parts) {
            ChatFormatting nameColour = switch (p.kind()) {
                case BASE -> ChatFormatting.WHITE;
                case ULTIMATE -> ChatFormatting.LIGHT_PURPLE;
                case ENCHANT -> ChatFormatting.BLUE;
                case UPGRADE -> ChatFormatting.YELLOW;
            };
            String name = p.count() > 1 ? p.name() + " x" + p.count() : p.name();
            MutableComponent l = Component.literal(" " + name + ": ").withStyle(nameColour)
                    .append(Component.literal(p.coins() > 0 ? Text.coins(p.coins()) : "?").withStyle(ChatFormatting.GOLD));
            if (feature.xpLevels.get() && (p.kind() == ItemBreakdown.Kind.ENCHANT || p.kind() == ItemBreakdown.Kind.ULTIMATE)) {
                l.append(Component.literal(p.xpLevels() > 0 ? "  " + p.xpLevels() + " lvl" : "  ? lvl")
                        .withStyle(p.xpLevels() > 0 ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY));
            }
            lines.add(l);
        }
        lines.add(Component.literal(" Total: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(Text.coins(total)).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .append(Component.literal(missingPrice ? "  (? = no price, not counted)" : "").withStyle(ChatFormatting.DARK_GRAY)));

        if (showXp) {
            lines.add(Component.literal(" XP to apply enchants: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(Text.count(levels) + " levels").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD))
                    .append(Component.literal(" (" + Text.count(points) + " XP)").withStyle(ChatFormatting.DARK_GREEN)));
            if (missingXp) lines.add(Component.literal("  Some enchants have no known XP cost (? lvl)").withStyle(ChatFormatting.DARK_GRAY));
            if (feature.xpBottles.get()) bottleLines(points, lines);
        }
    }

    private static void bottleLines(long points, List<Component> lines) {
        String want = feature.bottleChoice.get();
        Bottle best = null;
        double bestCost = 0;
        for (Bottle b : BOTTLES) {
            double each = ItemPricer.bazaar().instantBuy(b.id());
            if (each <= 0) continue;
            if (!want.equals("Cheapest") && !want.equals(b.name())) continue;
            double cost = Math.ceil((double) points / b.xp()) * each;
            if (best == null || cost < bestCost) { best = b; bestCost = cost; }
        }
        if (best == null) {
            lines.add(Component.literal(" Experience Bottle prices not loaded yet").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        long n = (long) Math.ceil((double) points / best.xp());
        double exact = (double) points / best.xp() * ItemPricer.bazaar().instantBuy(best.id());
        lines.add(Component.literal(" Bottles: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(Text.count(n) + "x " + best.name() + " Experience Bottle").withStyle(ChatFormatting.AQUA))
                .append(Component.literal(" = ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(Text.coins(bestCost)).withStyle(ChatFormatting.GOLD)));
        if (n > 1 || exact < bestCost * 0.9) {
            lines.add(Component.literal("  (" + Text.coins(exact) + " worth of XP if leftover XP is used later)")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    /** True while either Shift key is held (reads the keyboard directly; tooltips draw on the render thread). */
    private static boolean shiftDown() {
        long w = GLFW.glfwGetCurrentContext();
        if (w == 0) return false;
        return GLFW.glfwGetKey(w, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(w, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
    }
}
