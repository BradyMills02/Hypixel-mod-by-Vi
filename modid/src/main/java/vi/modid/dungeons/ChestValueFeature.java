package vi.modid.dungeons;

import vi.modid.core.Setting;

/** Reward chest value: what the items in a dungeon reward chest are worth vs what opening it costs. */
public class ChestValueFeature extends DungeonFeature {
    public final Setting.Bool lowestBin = add(new Setting.Bool("lowest_bin", "Use Auction Lowest BIN For Non-Bazaar Items", true));
    public final Setting.Bool sellOffer = add(new Setting.Bool("sell_offer", "Bazaar: Use Sell Offer Price (else Instant Sell)", false));
    public final Setting.Bool tooltip = add(new Setting.Bool("tooltip", "Price On Each Reward Item's Tooltip", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Reward Chest Items (debug)", false));
    public final Setting.Bool kismet = add(new Setting.Bool("kismet", "Count Rerolls & Kismet Feathers On The Panel", false));
    public final KismetLog kismetLog = new KismetLog();
    public final Setting.Action resetKismet = add(new Setting.Action("reset_kismet", "Reroll Count", "Reset", kismetLog::reset).askFirst());
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 80, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 20, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public ChestValueFeature() {
        super("chest_value", "Reward Chest Value (beta)",
                "When you open a dungeon reward chest (Wood to Bedrock, also from Croesus): each item's price, the "
                        + "chest's total, the opening cost and the profit. Bazaar prices, plus auction lowest BIN.", "Loot");
    }
}
