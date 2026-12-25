package vi.modid.client;

import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.core.Features;
import vi.modid.dungeons.DungeonRun;
import vi.modid.dungeons.LeapHelperFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static vi.modid.hud.Panel.*;

/**
 * Spirit Leap / Infinileap menu helper. The menu shows one player head per teammate, named after the player.
 * Classes come from the dungeon tab list (DungeonRun.party). Display only: it never clicks for you.
 */
public final class LeapHelperClient {
    private static LeapHelperFeature feature;
    private static ItemStack icon;
    private static String lastLogged = "";

    private LeapHelperClient() {}

    public static void register(LeapHelperFeature f) {
        feature = f;
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> onTooltip(stack, lines));
        HudManager.register(new HudWidget("Spirit Leap Party List", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.panel.get() && leapMenu() != null, LeapHelperClient::panel)
                .interactive().where(HudWidget.Where.DUNGEONS).when(HudWidget.When.DUNGEON));
    }

    /** The open leap menu, or null. */
    private static AbstractContainerScreen<?> leapMenu() {
        Screen s = Minecraft.getInstance().gui.screen();
        if (!(s instanceof AbstractContainerScreen<?> cs)) return null;
        String t = Text.strip(cs.getTitle().getString()).toLowerCase(Locale.ROOT);
        return t.contains("spirit leap") || t.contains("infinileap") || t.contains("teleport to player") ? cs : null;
    }

    /** Dead if the tab list says so or the head's own lore does. */
    private static boolean dead(ItemStack head, DungeonRun.Member m) {
        if (m != null && m.dead) return true;
        for (String l : Text.lore(head)) if (l.toLowerCase(Locale.ROOT).matches(".*\\bdead\\b.*")) return true;
        return false;
    }

    private static DungeonRun.Member member(String headName) {
        String n = DungeonRun.clean(Text.strip(headName));
        int sp = n.lastIndexOf(' ');
        String last = sp >= 0 ? n.substring(sp + 1) : n; // heads may carry a rank prefix
        for (DungeonRun.Member m : DungeonRun.party.values())
            if (m.name.equalsIgnoreCase(n) || m.name.equalsIgnoreCase(last)) return m;
        return null;
    }

    private static void onTooltip(ItemStack stack, List<Component> lines) {
        if (feature == null || !feature.isEnabled() || !feature.tooltip.get() || stack.isEmpty()) return;
        if (!stack.is(Items.PLAYER_HEAD) || leapMenu() == null) return;
        DungeonRun.Member m = member(Text.name(stack));
        if (Features.DUNGEON_DEBUG != null && Features.DUNGEON_DEBUG.debug.get()) {
            String log = Text.name(stack) + " -> " + (m == null ? "no tab match" : m.cls);
            if (!log.equals(lastLogged)) { lastLogged = log; SkyHubClient.LOGGER.info("[dungeon] leap head {}", log); }
        }
        if (m == null || m.cls.isEmpty()) return;
        lines.add(Component.literal("Class: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(m.cls + (m.level.isEmpty() ? "" : " " + m.level)).withStyle(classStyle(m.cls))));
        if (dead(stack, m)) lines.add(Component.literal("DEAD").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
    }

    private static ChatFormatting classStyle(String cls) {
        return switch (cls) {
            case "Archer" -> ChatFormatting.RED;
            case "Berserk" -> ChatFormatting.GOLD;
            case "Healer" -> ChatFormatting.LIGHT_PURPLE;
            case "Mage" -> ChatFormatting.AQUA;
            case "Tank" -> ChatFormatting.GREEN;
            default -> ChatFormatting.GRAY;
        };
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.ENDER_PEARL);
        Panel p = new Panel("Leap To", PURPLE, icon);
        if (preview) {
            p.line("Mage", DungeonInfoClient.classColor("Mage"), "Steve", WHITE, "slot 1", GRAY);
            p.line("Healer", DungeonInfoClient.classColor("Healer"), "Alex", WHITE, "DEAD", RED);
            return p.build();
        }
        AbstractContainerScreen<?> cs = leapMenu();
        if (cs == null) return null;
        record Row(String cls, String name, int pos, boolean dead) {}
        List<Row> rows = new ArrayList<>();
        int pos = 0;
        for (Slot s : cs.getMenu().slots) {
            if (s.container instanceof Inventory) continue;
            ItemStack st = s.getItem();
            if (!st.is(Items.PLAYER_HEAD)) continue;
            pos++;
            DungeonRun.Member m = member(Text.name(st));
            rows.add(new Row(m == null || m.cls.isEmpty() ? "?" : m.cls, Text.name(st), pos, dead(st, m)));
        }
        rows.sort(Comparator.comparing(Row::cls));
        for (Row r : rows)
            p.line(r.cls(), DungeonInfoClient.classColor(r.cls()), r.name(), r.dead() ? RED : WHITE,
                    r.dead() ? "DEAD" : "head " + r.pos(), r.dead() ? RED : GRAY);
        if (p.isEmpty()) p.note("No teammates in the menu", GRAY);
        return p.build();
    }
}
