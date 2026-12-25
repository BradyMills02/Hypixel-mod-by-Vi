package vi.modid.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import vi.modid.alerts.Alerts;
import vi.modid.core.Features;
import vi.modid.dungeons.DungeonRun;
import vi.modid.dungeons.PartyFinderFeature;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Party Finder helper. Display only: it never kicks, invites or chats for you.
 *  - Group tooltips in the "Party Finder" menu: member lines look like " Name: Mage (32)" (wording from memory).
 *  - Joins: "Party Finder > Name joined the dungeon group! (Mage Level 32)".
 *  - Avoid list: /viavoid add <name> [note], /viavoid remove <name>, /viavoid list (config/skyhub_pf_avoid.txt).
 */
public final class PartyFinderClient {
    private static final Pattern MEMBER = Pattern.compile("^(\\w{1,16}): (Archer|Berserk|Healer|Mage|Tank) \\((\\d+)\\)$");
    private static final Pattern JOIN = Pattern.compile("^Party Finder > (\\w{1,16}) joined the dungeon group! \\((\\w+) Level (\\d+)\\)$");
    private static final Pattern LEFT = Pattern.compile("^(?:\\[[^]]+] )?(\\w{1,16}) (?:has left the party|has been removed from the party|was removed from your party).*$");
    private static final Pattern KICKED_OFFLINE = Pattern.compile("^Kicked (?:\\[[^]]+] )?(\\w{1,16}) because they were offline\\.?$");
    private static final Pattern DISBAND = Pattern.compile("^(?:You left the party\\.?|The party was disbanded.*|.*has disbanded the party!?|You have been kicked from the party.*|You have joined .*'s? party!)$");

    private static PartyFinderFeature feature;
    /** Joiners seen since the party formed: name -> "Mage 32". */
    private static final Map<String, String[]> joined = new LinkedHashMap<>();

    private PartyFinderClient() {}

    public static void register(PartyFinderFeature f) {
        feature = f;
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> onTooltip(stack, lines));
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (!overlay && feature.isEnabled()) onChat(DungeonRun.clean(Text.strip(message.getString())));
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("viavoid")
                        .executes(ctx -> { help(); return 1; })
                        .then(ClientCommands.literal("add")
                                .then(ClientCommands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> { add(StringArgumentType.getString(ctx, "name"), ""); return 1; })
                                        .then(ClientCommands.argument("note", StringArgumentType.greedyString())
                                                .executes(ctx -> {
                                                    add(StringArgumentType.getString(ctx, "name"), StringArgumentType.getString(ctx, "note"));
                                                    return 1;
                                                }))))
                        .then(ClientCommands.literal("remove")
                                .then(ClientCommands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            String n = StringArgumentType.getString(ctx, "name");
                                            Chat.say(feature.removeAvoid(n) ? "Removed " + n + " from your avoid list." : n + " isn't on your avoid list.");
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("list").executes(ctx -> { list(); return 1; }))));
    }

    private static void help() {
        Chat.say("§7/viavoid add <name> [note]§r, §7/viavoid remove <name>§r, §7/viavoid list§r. "
                + "Party Finder Helper warns you when someone on the list joins.");
    }

    private static void add(String name, String note) {
        feature.addAvoid(name, note);
        Chat.say("Added §c" + name + "§r to your avoid list" + (note.isEmpty() ? "." : " (" + note + ")."));
    }

    private static void list() {
        if (feature.avoidList().isEmpty()) { Chat.say("Your avoid list is empty."); return; }
        Chat.say("Avoid list (" + feature.avoidList().size() + "):");
        for (var e : feature.avoidList().entrySet())
            Chat.say(" §c" + e.getKey() + "§7" + (e.getValue().isEmpty() ? "" : " - " + e.getValue()));
    }

    private static boolean inPartyFinderMenu() {
        Screen s = Minecraft.getInstance().gui.screen();
        if (!(s instanceof AbstractContainerScreen<?> cs)) return false;
        return Text.strip(cs.getTitle().getString()).toLowerCase(Locale.ROOT).contains("party finder");
    }

    private static void onTooltip(ItemStack stack, List<Component> lines) {
        if (feature == null || !feature.isEnabled() || !feature.tooltip.get() || stack.isEmpty()) return;
        if (!inPartyFinderMenu()) return;
        List<String> lore = Text.lore(stack);
        List<String> classes = new ArrayList<>();
        List<String> avoided = new ArrayList<>();
        int members = 0;
        for (String l : lore) {
            Matcher m = MEMBER.matcher(DungeonRun.clean(l));
            if (!m.matches()) continue;
            members++;
            classes.add(m.group(2));
            String note = feature.avoidNote(m.group(1));
            if (note != null) avoided.add(m.group(1) + (note.isEmpty() ? "" : " (" + note + ")"));
        }
        if (members == 0) return;
        if (Features.DUNGEON_DEBUG != null && Features.DUNGEON_DEBUG.debug.get())
            SkyHubClient.LOGGER.info("[dungeon] party finder group lore: {}", String.join(" | ", lore));
        List<String> missing = new ArrayList<>();
        for (String c : PartyFinderFeature.CLASSES) if (!classes.contains(c)) missing.add(c);
        lines.add(Component.empty());
        lines.add(Component.literal("Missing: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(missing.isEmpty() ? "none (all classes taken)" : String.join(", ", missing))
                        .withStyle(missing.isEmpty() ? ChatFormatting.DARK_GRAY : ChatFormatting.GREEN)));
        String mine = feature.myClass.get();
        if (!mine.equals("Any")) {
            boolean taken = classes.contains(mine);
            lines.add(Component.literal(taken ? "Your class (" + mine + ") is taken" : "Your class (" + mine + ") is free")
                    .withStyle(taken ? ChatFormatting.RED : ChatFormatting.GREEN));
        }
        for (String a : avoided)
            lines.add(Component.literal("⚠ On your avoid list: " + a).withStyle(ChatFormatting.RED));
    }

    private static void onChat(String s) {
        Matcher m;
        if ((m = JOIN.matcher(s)).matches()) {
            String name = m.group(1), cls = Text.titleCase(m.group(2));
            int lvl = Integer.parseInt(m.group(3));
            joined.put(name, new String[]{cls, String.valueOf(lvl)});
            String note = feature.avoidNote(name);
            if (note != null && feature.avoidAlert.get())
                Alerts.show(name + " is on your avoid list!", RED, true);
            else if (feature.dupeAlert.get() && cls.equalsIgnoreCase(feature.myClass.get()))
                Alerts.show(name + " joined as " + cls + " (your class)", GOLD, true);
            else if (feature.minLevel.get() > 0 && lvl < feature.minLevel.get())
                Alerts.show(name + ": " + cls + " " + lvl + " (below " + Math.round(feature.minLevel.get()) + ")", GOLD, true);
            if (feature.joinChat.get()) {
                StringBuilder b = new StringBuilder("Party: ");
                List<String> have = new ArrayList<>();
                for (var e : joined.entrySet()) {
                    if (have.size() > 0) b.append("§7, ");
                    b.append("§f").append(e.getKey()).append(" §7").append(e.getValue()[0]).append(" ").append(e.getValue()[1]);
                    have.add(e.getValue()[0]);
                }
                // you are in the party too, even though no join line was seen for you
                var me = Minecraft.getInstance().player;
                String mine = feature.myClass.get();
                if (!mine.equals("Any") && me != null && !joined.containsKey(me.getName().getString())) have.add(mine);
                List<String> missing = new ArrayList<>();
                for (String c : PartyFinderFeature.CLASSES) if (!have.contains(c)) missing.add(c);
                if (!missing.isEmpty()) b.append(" §8| missing ").append(String.join(", ", missing));
                if (note != null) b.append(" §c(").append(name).append(" is on your avoid list").append(note.isEmpty() ? "" : ": " + note).append(")");
                Chat.say(b.toString());
            }
        } else if ((m = LEFT.matcher(s)).matches() || (m = KICKED_OFFLINE.matcher(s)).matches()) {
            joined.remove(m.group(1));
        } else if (DISBAND.matcher(s).matches()) {
            joined.clear();
        }
    }
}
