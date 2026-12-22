package vi.modid.skyblock;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.PlayerTeam;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Hypixel's tab list as plain lines in on-screen order, and its widget sections ("Commissions:", "Powders:", "Pet:").
 * Hypixel orders the entries by their team names, the same way the vanilla tab list sorts them.
 */
public final class TabList {
    private static final Pattern COLOR = Pattern.compile("§.");

    private TabList() {}

    /** Every tab list line with colour codes removed but leading spaces kept (sections indent their lines). */
    public static List<String> lines(Minecraft mc) {
        List<String> out = new ArrayList<>();
        ClientPacketListener conn = mc.getConnection();
        if (conn == null) return out;
        List<PlayerInfo> infos = new ArrayList<>(conn.getListedOnlinePlayers());
        infos.sort(Comparator.comparing(TabList::teamName).thenComparing(i -> i.getProfile().name()));
        for (PlayerInfo info : infos) {
            if (info.getTabListDisplayName() == null) continue;
            out.add(COLOR.matcher(info.getTabListDisplayName().getString()).replaceAll("").replaceAll("\\s+$", ""));
        }
        return out;
    }

    /** Every entry, including those the server gave no display name (shown as the game shows them). */
    public static List<String> all(Minecraft mc) {
        List<String> out = new ArrayList<>();
        ClientPacketListener conn = mc.getConnection();
        if (conn == null) return out;
        List<PlayerInfo> infos = new ArrayList<>(conn.getListedOnlinePlayers());
        infos.sort(Comparator.comparing(TabList::teamName).thenComparing(i -> i.getProfile().name()));
        for (PlayerInfo info : infos) {
            Component shown = info.getTabListDisplayName() != null ? info.getTabListDisplayName()
                    : PlayerTeam.formatNameForTeam(info.getTeam(), Component.literal(info.getProfile().name()));
            out.add(COLOR.matcher(shown.getString()).replaceAll("").replaceAll("\\s+$", ""));
        }
        return out;
    }

    private static String teamName(PlayerInfo i) {
        PlayerTeam t = i.getTeam();
        return t == null ? "" : t.getName();
    }

    /**
     * The lines under a section header such as "Commissions:" (header match ignores case and anything after the
     * colon). Takes the indented lines that follow; if the section isn't indented, takes up to maxLines non-empty lines
     * until the next "Something:" header. Lines come back trimmed. Empty list if the section isn't there.
     */
    public static List<String> section(List<String> lines, String header, int maxLines) {
        List<String> out = new ArrayList<>();
        String h = header.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i).trim().toLowerCase(Locale.ROOT);
            if (!l.startsWith(h + ":") && !l.equals(h)) continue;
            boolean indented = i + 1 < lines.size() && lines.get(i + 1).startsWith(" ");
            for (int j = i + 1; j < lines.size() && out.size() < maxLines; j++) {
                String raw = lines.get(j);
                String t = raw.trim();
                if (t.isEmpty()) break;
                if (indented && !raw.startsWith(" ")) break;
                if (!indented && t.endsWith(":")) break;
                out.add(t);
            }
            break;
        }
        return out;
    }
}
