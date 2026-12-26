package vi.modid.client;

import vi.modid.core.Profiles;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.ItemFeed;
import vi.modid.skyblock.Text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tells {@link Profiles} which SkyBlock profile you are on. Hypixel sends two lines after every server change and right
 * after a switch: "You are playing on profile: Apple (Co-op)" (or "Your profile was changed to: ...") and "Profile ID: ...".
 */
public final class ProfilesClient {
    private static final Pattern NAME = Pattern.compile("^(?:You are playing on profile|Your profile was changed to): (.+?)(?: \\(Co-op\\))?$");
    private static final Pattern ID = Pattern.compile("^Profile ID: ([0-9a-fA-F-]{32,36})$");

    private static String name = "";

    private ProfilesClient() {}

    /** Call before the trackers register, so a line that follows the switch already counts for the new profile. */
    public static void register() {
        ChatFeed.register((message, overlay) -> {
            if (!overlay) onChat(Text.strip(message.getString()).trim());
        });
    }

    private static void onChat(String line) {
        Matcher n = NAME.matcher(line);
        if (n.matches()) {
            name = n.group(1);
            return;
        }
        Matcher id = ID.matcher(line);
        if (!id.matches()) return;
        Profiles.Change change = Profiles.playing(id.group(1), name);
        name = "";
        if (change == Profiles.Change.SWITCHED) {
            ItemFeed.profileChanged();
            Chat.say("Stats and trackers now show §e" + Profiles.currentName() + "§r.");
        } else if (change == Profiles.Change.FAILED) {
            Chat.say("§cCould not set up separate trackers for this profile. §7Everything is still saved the old way.");
        }
        String owner = Profiles.takeOwnerNotice();
        if (owner != null) {
            Chat.say("Stats and trackers are now separate for each SkyBlock profile. What you had so far went to §e" + owner
                    + "§r. §7Wrong profile? Go to the right one and type /lodestone profile claim.");
        }
    }

    /** /lodestone profile */
    static void show() { Chat.say("Stats and trackers show §e" + Profiles.currentName() + "§r."); }

    /** /lodestone profile claim */
    static void claim() {
        Chat.say(switch (Profiles.claimOldData()) {
            case DONE -> {
                ItemFeed.profileChanged();
                yield "Done. Your old stats and trackers are now on §e" + Profiles.currentName() + "§r.";
            }
            case ALREADY_HERE -> "Your old stats and trackers are already on this profile.";
            case NOTHING_OLD -> "There are no old stats and trackers to move.";
            case NO_PROFILE -> "Join SkyBlock first.";
            case FAILED -> "§cThat didn't work. §7Nothing was lost. Restart the game and try again.";
        });
    }
}
