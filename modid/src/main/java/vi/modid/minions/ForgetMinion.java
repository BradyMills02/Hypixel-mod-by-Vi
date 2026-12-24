package vi.modid.minions;

import vi.modid.core.Setting;
import vi.modid.minions.MinionStore.Minion;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The "Forget One Minion" dropdown of the fuel and profit trackers: a button for each minion we know, for the ones
 * you moved or picked up. The one you haven't opened for longest comes first, since that is usually the one.
 */
final class ForgetMinion {
    private final Setting.Group group;
    private Map<String, Setting.Action> buttons = Map.of(); // by label

    ForgetMinion(Setting.Group group) { this.group = group; }

    /** Makes the buttons in a feature's settings match the minions. Called each time the settings are asked for. */
    List<Setting<?>> update(List<Setting<?>> settings) {
        List<Minion> minions = MinionStore.all();
        minions.sort(Comparator.comparingLong(Minion::lastOpened));
        Map<String, Setting.Action> wanted = new LinkedHashMap<>();
        for (Minion m : minions) {
            String label = m.shortName() + " at " + m.x + ", " + m.y + ", " + m.z;
            long days = (System.currentTimeMillis() - m.lastOpened()) / MinionFuel.DAY;
            if (days > 0 && m.lastOpened() > 0) label += ", last opened " + days + "d ago";
            Setting.Action old = buttons.get(label);
            wanted.put(label, old != null ? old : button(label, MinionStore.key(m.x, m.y, m.z)));
        }
        if (!wanted.keySet().equals(buttons.keySet())) {
            settings.removeAll(buttons.values());
            settings.addAll(settings.indexOf(group) + 1, wanted.values());
            buttons = wanted;
        }
        return settings;
    }

    private Setting.Action button(String label, String key) {
        Setting.Action a = new Setting.Action("forget_" + key, label, "Forget", () -> MinionStore.forget(key)).askFirst();
        a.setGroup(group);
        return a;
    }
}
