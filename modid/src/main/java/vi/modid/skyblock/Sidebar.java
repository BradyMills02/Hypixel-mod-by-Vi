package vi.modid.skyblock;

import net.minecraft.client.Minecraft;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The sidebar scoreboard's lines as plain text (colour codes and Hypixel's hidden filler characters removed). */
public final class Sidebar {
    private Sidebar() {}

    public static List<String> lines(Minecraft mc) {
        List<String> out = new ArrayList<>();
        if (mc.level == null) return out;
        Scoreboard sb = mc.level.getScoreboard();
        Objective obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (obj == null) return out;
        // top to bottom as drawn: the game hands the scores over in no particular order
        List<PlayerScoreEntry> entries = new ArrayList<>(sb.listPlayerScores(obj));
        entries.sort(Comparator.comparingInt(PlayerScoreEntry::value).reversed()
                .thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER));
        for (PlayerScoreEntry e : entries) {
            PlayerTeam team = sb.getPlayersTeam(e.owner());
            String line = team == null ? e.owner()
                    : team.getPlayerPrefix().getString() + e.owner() + team.getPlayerSuffix().getString();
            String clean = Text.strip(line).replaceAll("[^\\p{L}\\p{N}\\p{P}\\p{S}\\p{Z}]", "").trim();
            if (!clean.isEmpty()) out.add(clean);
        }
        return out;
    }

    /** True if any sidebar line contains this text (case ignored). */
    public static boolean contains(Minecraft mc, String text) {
        String t = text.toLowerCase(java.util.Locale.ROOT);
        for (String l : lines(mc)) if (l.toLowerCase(java.util.Locale.ROOT).contains(t)) return true;
        return false;
    }
}
