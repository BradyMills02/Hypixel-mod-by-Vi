package vi.modid.client;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.items.EnchantXp;
import vi.modid.items.ItemBreakdown;
import vi.modid.items.PriceTooltipFeature;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Price breakdown of the item under the mouse, drawn as a panel beside the open inventory (not in the tooltip).
 * The hovered item is picked up from the tooltip event, so it works in every container screen without a mixin.
 */
public final class PriceBreakdownPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    /** Vanilla inventory / chest screens are 176 px wide and centred; the panel sits just outside that. */
    private static final int INVENTORY_W = 176, MARGIN = 4;
    private static final long HOVER_GRACE_MS = 150, REBUILD_MS = 1000;

    /** Experience Bottles on the Bazaar: id, short name, XP each (from the in-game item descriptions). */
    private record Bottle(String id, String name, long xp) {}
    private static final List<Bottle> BOTTLES = List.of(
            new Bottle("GRAND_EXP_BOTTLE", "Grand", 1_500),
            new Bottle("TITANIC_EXP_BOTTLE", "Titanic", 250_000),
            new Bottle("COLOSSAL_EXP_BOTTLE", "Colossal", 500_000));

    private static PriceTooltipFeature feature;
    private static final Set<String> logged = new HashSet<>();
    private static CompoundTag hoveredTag;
    private static ItemStack hoveredStack = ItemStack.EMPTY;
    private static long hoveredAt;
    private static CompoundTag builtFor;
    private static long builtAt;
    private static HudWidget.Content built;

    private PriceBreakdownPanel() {}

    static void register(PriceTooltipFeature f) {
        feature = f;
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?>)) return;
            ScreenEvents.afterExtract(screen).register((scr, g, mx, my, delta) -> draw(g));
        });
    }

    /** Called from the tooltip event for the item the mouse is over. */
    static void hovered(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return;
        CompoundTag tag = data.copyTag();
        if (feature.debug.get()) {
            String key = tag.getStringOr("id", "") + "#" + tag.hashCode();
            if (logged.add(key)) LOGGER.info("[price breakdown] {} {}", Text.name(stack), tag);
        }
        hoveredTag = tag;
        hoveredStack = stack;
        hoveredAt = System.currentTimeMillis();
    }

    private static void draw(GuiGraphicsExtractor g) {
        if (feature == null || !feature.isEnabled() || !feature.breakdown.get() || hoveredTag == null) return;
        long now = System.currentTimeMillis();
        if (now - hoveredAt > HOVER_GRACE_MS) return; // mouse left the item
        if (built == null || !hoveredTag.equals(builtFor) || now - builtAt > REBUILD_MS) {
            built = build(hoveredTag, hoveredStack);
            builtFor = hoveredTag;
            builtAt = now;
        }
        HudWidget.Content c = built;
        if (c == null) return;

        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        boolean right = "Right".equals(feature.side.get());
        int space = (sw - INVENTORY_W) / 2 - MARGIN * 2;
        float s = space >= c.width() ? 1f : Math.max(0.5f, space / (float) c.width());
        int w = Math.round(c.width() * s), h = Math.round(c.height() * s);
        int x = right ? (sw + INVENTORY_W) / 2 + MARGIN : Math.max(0, (sw - INVENTORY_W) / 2 - MARGIN - w);
        int y = Math.max(2, (sh - h) / 2);

        g.pose().pushMatrix();
        g.pose().translate((float) x, (float) y);
        g.pose().scale(s, s);
        c.draw(g);
        g.pose().popMatrix();
    }

    private static HudWidget.Content build(CompoundTag tag, ItemStack stack) {
        List<ItemBreakdown.Part> parts = ItemBreakdown.parts(tag);
        // Only worth a breakdown when something was added to the item (a plain item is just its base price).
        if (parts.stream().noneMatch(p -> p.kind() != ItemBreakdown.Kind.BASE)) return null;

        double total = 0;
        boolean missingPrice = false, missingXp = false;
        int levels = 0;
        long points = 0;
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
        boolean showXp = feature.xpLevels.get();

        Panel panel = new Panel("Price Breakdown", Panel.GOLD, stack.copyWithCount(1));
        for (ItemBreakdown.Part p : parts) {
            int colour = switch (p.kind()) {
                case BASE -> Panel.WHITE;
                case ULTIMATE -> 0xFFFF55FF;
                case ENCHANT -> Panel.BLUE;
                case UPGRADE -> 0xFFFFFF55;
            };
            String name = p.count() > 1 ? p.name() + " x" + p.count() : p.name();
            boolean enchant = p.kind() == ItemBreakdown.Kind.ENCHANT || p.kind() == ItemBreakdown.Kind.ULTIMATE;
            String xp = showXp && enchant ? (p.xpLevels() > 0 ? p.xpLevels() + " lvl" : "? lvl") : "";
            panel.line(name, colour, xp, p.xpLevels() > 0 ? Panel.GREEN : Panel.GRAY,
                    p.coins() > 0 ? Text.coins(p.coins()) : "?", Panel.GOLD);
        }
        panel.divider();
        panel.line("Total", Panel.WHITE, showXp && levels > 0 ? Text.count(levels) + " lvl" : "", Panel.GREEN,
                Text.coins(total), Panel.GOLD);
        if (missingPrice) panel.note("? = no price yet, not in the total", Panel.GRAY);

        if (showXp && levels > 0) {
            panel.divider();
            panel.line("XP needed", Panel.LABEL, "", Panel.WHITE, Text.count(points) + " XP", Panel.GREEN);
            if (missingXp) panel.note("Some enchants have no known XP cost", Panel.GRAY);
            if (feature.xpBottles.get()) bottleRows(panel, points);
        }
        return panel.build();
    }

    private static void bottleRows(Panel panel, long points) {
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
            panel.note("Experience Bottle prices not loaded yet", Panel.GRAY);
            return;
        }
        long n = (long) Math.ceil((double) points / best.xp());
        double exact = (double) points / best.xp() * ItemPricer.bazaar().instantBuy(best.id());
        panel.line("XP bottles", Panel.LABEL, Text.count(n) + "x " + best.name(), Panel.AQUA,
                Text.coins(bestCost), Panel.GOLD);
        if (exact < bestCost * 0.9) panel.note("(" + Text.coins(exact) + " if leftover XP is used later)", Panel.GRAY);
    }
}
