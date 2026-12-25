package vi.modid.client;

import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import vi.modid.chocolate.ChocolateShopFeature;
import vi.modid.chocolate.ShopPurchase;
import vi.modid.hunting.ShardData;
import vi.modid.hunting.ShardMenuReader;
import vi.modid.hunting.ShardOwnership;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tooltip + purchase-chat glue for {@link ChocolateShopFeature}. */
public final class ChocolateShopClient {
    private static final Pattern FRACTION = Pattern.compile("([\\d,]+)\\s*/\\s*([\\d,]+)");
    private static final Pattern REMAINING = Pattern.compile("(?i)(?:remaining|left)\\s*:?\\s*([\\d,]+)");
    private static final Pattern COST = Pattern.compile("(?i)([\\d,]+(?:\\.\\d+)?)\\s*([kmbt])?\\s+chocolate\\b");
    private static final Pattern QTY = Pattern.compile("(?i)(?:\\bx\\s?([\\d,]+)\\b|\\b([\\d,]+)\\s?x\\b)");

    private static ChocolateShopFeature feature;
    private static final Set<String> logged = new HashSet<>();

    private ChocolateShopClient() {}

    public static void register(ChocolateShopFeature f) {
        feature = f;
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
            if (feature.isEnabled()) onTooltip(stack, lines);
        });
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (!overlay && feature.isEnabled() && feature.countPurchases.get()) onChat(ShardMenuReader.strip(message.getString()));
        });
    }

    private static void onTooltip(ItemStack stack, List<Component> lines) {
        if (stack.isEmpty()) return;
        // in /huntingbox and /am the general Hunting tooltip covers these
        if (net.minecraft.client.Minecraft.getInstance().gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> cs
                && ShardMenuReader.isShardMenu(cs.getTitle().getString())) return;
        String name = ShardMenuReader.strip(stack.getHoverName().getString());
        ShardData.Shard shard = ShardData.get().findInText(name);
        if (!ChocolateShopFeature.isChocolateShard(shard)) return;
        List<String> lore = ShardMenuReader.lore(stack);
        if (feature.debug.get() && logged.add(name + lore.hashCode())) {
            SkyHubClient.LOGGER.info("[chocolate shop] '{}'\n  {}", name, String.join("\n  ", lore));
        }

        List<Component> add = new ArrayList<>();
        add.add(Component.empty());
        add.add(Component.literal("Lodestone").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
        if (!ShardOwnership.known(shard.id) && !ShardOwnership.anyKnown()) {
            add.add(Component.literal("Open /huntingbox or /am once so I can").withStyle(ChatFormatting.GRAY));
            add.add(Component.literal("count your " + shard.fullName() + "s.").withStyle(ChatFormatting.GRAY));
            lines.addAll(add);
            return;
        }

        ShardOwnership.Entry e = ShardOwnership.get(shard.id);
        int max = shard.rarity.maxShards();
        int missing = Math.max(0, max - e.have());
        add.add(Component.literal("Have: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(e.have() + "/" + max).withStyle(ChatFormatting.WHITE))
                .append(Component.literal(e.inBox > 0 ? "  (" + e.inBox + " not syphoned)" : "").withStyle(ChatFormatting.DARK_GRAY)));
        if (missing == 0) {
            add.add(Component.literal("Maxed - don't buy any more!").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
            lines.addAll(add);
            return;
        }
        add.add(Component.literal("Missing: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.valueOf(missing)).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));

        Integer yearLeft = null;
        Double cost = null;
        for (String l : lore) {
            String low = l.toLowerCase(Locale.ROOT);
            Matcher m;
            if (yearLeft == null && (low.contains("limit") || low.contains("purchas") || low.contains("bought"))
                    && (m = FRACTION.matcher(l)).find()) {
                yearLeft = Math.max(0, ShardMenuReader.num(m.group(2)) - ShardMenuReader.num(m.group(1)));
            } else if (yearLeft == null && (m = REMAINING.matcher(l)).find()) {
                yearLeft = ShardMenuReader.num(m.group(1));
            }
            if (cost == null && (m = COST.matcher(l)).find()) cost = amount(m.group(1), m.group(2));
        }
        if (feature.showBuyNow.get() && yearLeft != null) {
            add.add(Component.literal("Buy now: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(String.valueOf(Math.min(missing, yearLeft))).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                    .append(Component.literal("  (" + yearLeft + " left this year)").withStyle(ChatFormatting.DARK_GRAY)));
        }
        if (feature.showCost.get() && cost != null) {
            add.add(Component.literal("Chocolate to finish: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(HuntingClient.coins(cost * missing)).withStyle(ChatFormatting.GOLD)));
        }
        lines.addAll(add);
    }

    /** Counts a shop purchase straight away, so the tooltip updates without reopening /huntingbox. */
    private static void onChat(String msg) {
        String low = msg.toLowerCase(Locale.ROOT);
        if (!(low.contains("bought") || low.contains("purchased"))) return;
        ShardData.Shard shard = ShardData.get().findInText(msg);
        if (!ChocolateShopFeature.isChocolateShard(shard)) return;
        if (!ShopPurchase.matches(msg)) {
            if (feature.debug.get()) SkyHubClient.LOGGER.info("[chocolate shop] not counted as a shop purchase: {}", msg);
            return;
        }
        int qty = 1;
        Matcher m = QTY.matcher(msg);
        if (m.find()) qty = Math.max(1, ShardMenuReader.num(m.group(1) != null ? m.group(1) : m.group(2)));
        ShardOwnership.addToBox(shard.id, qty);
        ShardOwnership.save();
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[chocolate shop] counted purchase {}x {}: {}", qty, shard.name, msg);
    }

    private static double amount(String number, String suffix) {
        double v = Double.parseDouble(number.replace(",", ""));
        if (suffix == null) return v;
        return switch (suffix.toLowerCase(Locale.ROOT)) {
            case "k" -> v * 1e3; case "m" -> v * 1e6; case "b" -> v * 1e9; case "t" -> v * 1e12; default -> v;
        };
    }
}
