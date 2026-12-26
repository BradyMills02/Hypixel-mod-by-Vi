package vi.modid.compat;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import vi.modid.client.Chat;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.skyblock.ChatFeed;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Other Mods Check: finds the other SkyBlock mods you have loaded and lists, in chat, the settings in them that
 * hide or change information Mod by Vi reads (chat lines, the action bar, [Sacks] messages) or that would show the same
 * thing twice. It never changes another mod's config; it only tells you what to look at.
 *
 * Since every Mod by Vi reader now listens through {@link ChatFeed} (before other mods' Fabric chat filters), most
 * hiders no longer break our trackers. The list still matters for mods that change lines with their own code, and
 * for clutter.
 */
public class OtherModsFeature extends Feature {
    public final Setting.Bool onJoin = add(new Setting.Bool("on_join", "Check Once Each Game Start", true));
    public final Setting.Action check = add(new Setting.Action("check", "Other Mods", "Check now", this::report));

    /** keyword in the mod id or name -> what to look at in that mod. */
    private record Advice(String keyword, String display, String configHint, String[] tips) {}

    private static final List<Advice> ADVICE = List.of(
            new Advice("skyhanni", "SkyHanni", "config/skyhanni/config.json", new String[]{
                    "Chat: turn off hiding or compacting [Sacks] messages (our trackers read them)",
                    "Fishing: turn off shortened / compact sea creature messages",
                    "Fishing, Mining, Slayer: hide its profit trackers where ours does the same (clutter)",
                    "Mining, Crystal Hollows: turn off Powder Chest Timer, Metal Detector Solver, Nucleus Tracker, Golden Goblin Highlight and Area Walls (we have them)",
                    "Garden: Visitor and Pest panels overlap ours; keep only one"}),
            new Advice("skyblocker", "Skyblocker", "config/skyblocker.json", new String[]{
                    "Chat: turn off options that hide ability / cooldown messages or mana use (Ability Cooldowns reads them)",
                    "Item Tooltip: turn off Bazaar / Lowest BIN price lines if Price Tooltip is on (shown twice)",
                    "Mining, Crystal Hollows Waypoints: keep Enabled Waypoints and Find Waypoints In Chat ON. Our map and route use the places it finds and gets from other Skyblocker users",
                    "Mining: turn off the Crystal Hollows Map, Wishing Compass Solver, Treasure Chest Highlighter, Powder Mining Tracker and Metal Detector Helper (we have them)",
                    "Slayer, Dungeons, Fishing: hide panels that duplicate ours"}),
            new Advice("odin", "Odin", "config/odin/", new String[]{
                    "Chat Commands / party auto-replies: OFF (auto party chat is against your rules)",
                    "Splits, Party Finder, Leap overlays: keep one set (ours or Odin's)"}),
            new Advice("skyocean", "SkyOcean", "config/skyocean/", new String[]{
                    "Chat cleanup: turn off hiding [Sacks] and RARE DROP lines",
                    "Mining: turn off the worm announcer and cooldown, metal detector and Crystal Hollows walls (we have them)",
                    "Fishing / hook timer panels duplicate ours"}),
            new Advice("sbo", "Skyblock Overhaul (SBO)", "config/sbo/", new String[]{
                    "Diana: its tracker duplicates ours; turn off any Diana chat hiding (we read the dig lines)"}),
            new Advice("enhancedchat", "Enhanced Chat", "config/", new String[]{
                    "Stacking repeated lines is fine (we read lines before it), but turn off any filter that hides [Sacks] or drop lines"}),
            new Advice("devonian", "Devonian", "config/devonian/", new String[]{
                    "Chat filters: keep [Sacks], RARE DROP, slayer and fishing catch lines visible"}),
            new Advice("feesh", "Feesh", "config/feesh/", new String[]{
                    "Compact catch messages: OFF (our fishing tracker reads the catch lines)"}),
            new Advice("iq", "IQ Addons", "config/", new String[]{
                    "Kuudra tools: our run and profit panels overlap, turn one set off. Its Custom Supply Message can hide our supply count"}),
            new Advice("hypixel", "Hypixel Mod API", "", new String[]{
                    "Keep it: Party Glow uses it"}));

    private boolean reportedThisGame;

    public OtherModsFeature() {
        super("other_mods", "Other Mods Check",
                "Lists settings in your other SkyBlock mods that hide or duplicate info Mod by Vi uses.",
                Category.GENERAL);
    }

    public void install() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> {
            if (!isEnabled() || !onJoin.get() || reportedThisGame) return;
            reportedThisGame = true;
            if (!found().isEmpty()) mc.execute(() -> Chat.say("Other SkyBlock mods found. Mod Settings > Other Mods Check > Check now lists settings to look at."));
        });
    }

    private List<Advice> found() {
        List<Advice> out = new ArrayList<>();
        for (Advice a : ADVICE) {
            for (ModContainer m : FabricLoader.getInstance().getAllMods()) {
                String id = m.getMetadata().getId().toLowerCase(Locale.ROOT);
                String name = m.getMetadata().getName().toLowerCase(Locale.ROOT).replace(" ", "");
                if (id.equals("modbyvi")) continue;
                boolean hit = a.keyword().equals("iq") ? id.startsWith("iq") || name.startsWith("iqaddons")
                        : a.keyword().equals("hypixel") ? id.contains("hypixel") && (id.contains("api") || name.contains("modapi"))
                        : id.contains(a.keyword()) || name.contains(a.keyword());
                if (hit) { out.add(a); break; }
            }
        }
        return out;
    }

    public void report() {
        List<Advice> found = found();
        if (found.isEmpty()) { Chat.say("No other SkyBlock mods found."); return; }
        Path cfg = FabricLoader.getInstance().getConfigDir();
        for (Advice a : found) {
            String file = a.configHint().isEmpty() ? "" : (Files.exists(cfg.resolve(a.configHint().replace("config/", ""))) ? " §7(" + a.configHint() + ")" : "");
            Chat.say("§e" + a.display() + "§r" + file);
            for (String t : a.tips()) Chat.say("  §7- §r" + t);
        }
        Chat.say("§7Chat lines read so far: " + ChatFeed.chatSeen + ", action bar: " + ChatFeed.actionBarSeen
                + ". On Hypixel, keep the Sack notifications chat setting ON.");
    }
}
