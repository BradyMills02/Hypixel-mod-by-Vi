package vi.modid.diana;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.Set;

/**
 * Events > Diana > Cocooned Mob Marker: when you cocoon a Diana mob, marks the spot so you can dig the next burrow
 * and still find your way back to it. Display only; the drawing is in CocoonMarkerClient.
 */
public class CocoonMarkerFeature extends Feature {
    private static final Set<String> RARE = Set.of("Minos Inquisitor", "King Minos", "Manticore");

    public final Setting.Bool onlyRare = add(new Setting.Bool("only_rare", "Only Mark Rare Mobs (Inquisitor, King Minos, Manticore)", false));
    public final Setting.Bool showBeam = add(new Setting.Bool("show_beam", "Show Beam", true));
    public final Setting.Slider keepMinutes = add(new Setting.Slider("keep_minutes", "Remove Marker After (min)", 5, 1, 15, 1));
    public final Setting.Action clear = add(new Setting.Action("clear", "Cocoon Markers", "Clear All",
            () -> vi.modid.client.CocoonMarkerClient.clear()));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Cocoon Markers (debug)", false));

    public CocoonMarkerFeature() {
        super("diana_cocoon_marker", "Cocooned Mob Marker",
                "Marks where you cocooned a Diana mob, with a hatch timer and distance, until you come back and kill it.",
                Category.EVENTS, "Diana");
        setEnabled(true);
    }

    public boolean wants(String mob) { return !onlyRare.get() || RARE.contains(mob); }
}
