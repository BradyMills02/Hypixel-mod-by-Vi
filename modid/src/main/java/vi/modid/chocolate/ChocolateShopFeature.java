package vi.modid.chocolate;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.hunting.ShardData;
import vi.modid.hunting.ShardOwnership;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Events > Chocolate Factory > Chocolate Shop Shards: hovering a rabbit shard in Hoppity's Chocolate Shop shows how
 * many you still need, how many to buy now (capped by the yearly limit) and the chocolate it'll take.
 * Your counts come from the Hunting Box / Attribute Menu (shared with Hunting > Shard Planner).
 */
public class ChocolateShopFeature extends Feature {
    /** The attribute shards sold in the Chocolate Shop (Bazaar ids). */
    public static final List<String> SHOP_SHARDS = List.of(
            "SHARD_RABBIT_MAFIOSO", "SHARD_RABBIT_CAT", "SHARD_RABBIT_NEIGHBOR", "SHARD_RABBIT_GODMOTHER");
    private static final Set<String> SHOP_SET = Set.copyOf(SHOP_SHARDS);

    public final Setting.Bool showBuyNow = add(new Setting.Bool("buy_now", "Show \"Buy Now\" (yearly limit)", true));
    public final Setting.Bool showCost = add(new Setting.Bool("show_cost", "Show Chocolate to Finish", true));
    public final Setting.Bool countPurchases = add(new Setting.Bool("count_purchases", "Count Purchases from Chat", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Shop Tooltips / Purchase Chat (debug)", false));

    public ChocolateShopFeature() {
        super("chocolate_shop_shards", "Chocolate Shop Shards",
                "Shows how many rabbit shards you're missing, so you only buy what's left.", Category.EVENTS, "Chocolate Factory");
        setEnabled(true);
    }

    public static boolean isChocolateShard(ShardData.Shard s) {
        return s != null && SHOP_SET.contains(s.bazaarId);
    }

    /** One line per shop shard: "Rabbit Cat Shard: 30/64 - missing 34". */
    public static void printSummary(Consumer<Component> out) {
        ShardData data = ShardData.get();
        out.accept(Component.literal("Chocolate Shop shards:").withStyle(ChatFormatting.LIGHT_PURPLE));
        for (String id : SHOP_SHARDS) {
            ShardData.Shard s = data.byBazaarId(id);
            if (s == null) continue;
            String line = ShardOwnership.known(s.id)
                    ? " " + s.fullName() + ": " + ShardOwnership.have(s.id) + "/" + s.rarity.maxShards()
                      + " - missing " + ShardOwnership.missing(s)
                    : " " + s.fullName() + ": not read yet (open /huntingbox)";
            out.accept(Component.literal(line).withStyle(ChatFormatting.GRAY));
        }
    }
}
