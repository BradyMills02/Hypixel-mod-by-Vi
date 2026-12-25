package vi.modid.diana;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Events > Diana > Burrow Finder: marks the burrows around you, and works out where the next one is from the arrow
 * over a burrow you dug and from the trail of the spade's Echo. It only reads what the game sends you. The warp key
 * sends one /warp for one press.
 */
public class BurrowFinderFeature extends Feature {
    private static final Map<String, Integer> COLORS = new java.util.LinkedHashMap<>();
    static {
        COLORS.put("Green", 0xFF55FF55); COLORS.put("Red", 0xFFFF5555); COLORS.put("Gold", 0xFFFFAA00);
        COLORS.put("Yellow", 0xFFFFFF55); COLORS.put("Aqua", 0xFF55FFFF); COLORS.put("Blue", 0xFF5577FF);
        COLORS.put("Purple", 0xFFC050FF); COLORS.put("Pink", 0xFFFF77CC); COLORS.put("White", 0xFFFFFFFF);
    }

    public final Setting.Bool near = add(new Setting.Bool("near", "Mark Burrows Near You", true));
    public final Setting.Bool arrow = add(new Setting.Bool("arrow", "Find Next Burrow From The Arrow", true));
    public final Setting.Bool learnSpots = add(new Setting.Bool("learn_spots", "Try Spots I've Found Burrows On First", true));
    public final Setting.Bool spade = add(new Setting.Bool("spade", "Find Burrow From Your Spade (Echo)", true));
    public final Setting.Bool useSpade = add(new Setting.Bool("use_spade", "Tell Me When To Use My Spade", true));
    public final Setting.Slider forgetMinutes = add(new Setting.Slider("forget_min", "Forget Burrows After Leaving The Hub (min, 0 = at once)", 2, 0, 30, 1));
    public final Setting.Action clear = add(new Setting.Action("clear", "Marked Burrows", "Clear All",
            () -> vi.modid.client.BurrowFinderClient.clear()));

    public final Setting.Action forgetSpots = add(new Setting.Action("forget_spots", "Remembered Burrow Spots", "Forget",
            () -> vi.modid.client.BurrowSpeedClient.forgetSpots()).askFirst());

    public final Setting.Group look = add(new Setting.Group("look", "Look"));
    public final Setting.Bool line = in(look, new Setting.Bool("line", "Line To The Next Burrow", true));
    public final Setting.Bool orderLines = in(look, new Setting.Bool("order_lines", "Lines In Digging Order", false));
    public final Setting.Bool beam = in(look, new Setting.Bool("beam", "Show Beam", true));
    public final Setting.Slider beamFrom = in(look, new Setting.Slider("beam_from", "Hide Beam Closer Than", 8, 0, 50, 1));
    public final Setting.Bool text = in(look, new Setting.Bool("text", "Show Name And Distance", true));
    public final Setting.Slider textSize = in(look, new Setting.Slider("text_size", "Text Size", 1, 0.5, 2, 0.1));
    public final Setting.Slider lineWidth = in(look, new Setting.Slider("line_width", "Line Width", 4, 1, 10, 1));
    public final Setting.Bool step = in(look, new Setting.Bool("step", "Show Chain Step (3/10)", true));
    public final Setting.Bool others = in(look, new Setting.Bool("others", "Show Other Spots An Arrow Fits", false));

    public final Setting.Group colors = add(new Setting.Group("colors", "Colors"));
    public final Setting.Choice startColor = color("start_color", "Start Burrow", "Green");
    public final Setting.Choice mobColor = color("mob_color", "Mob Burrow", "Red");
    public final Setting.Choice treasureColor = color("treasure_color", "Treasure Burrow", "Gold");
    public final Setting.Choice guessColor = color("guess_color", "Guess", "Aqua");
    public final Setting.Choice nextColor = color("next_color", "Guess You Go To Next", "Purple");
    public final Setting.Choice lastColor = color("last_color", "Last Of A Chain", "Yellow");

    public final Setting.Group warps = add(new Setting.Group("warps", "Warps"));
    public final Setting.Keybind warpKey = in(warps, new Setting.Keybind("warp_key", "Warp Key"));
    public final Setting.Bool warpHint = in(warps, new Setting.Bool("warp_hint", "Show The Best Warp", true));
    public final Setting.Slider warpSaves = in(warps, new Setting.Slider("warp_saves_sec", "Only If It Saves (seconds)", 0.5, 0, 5, 0.1));
    public final Setting.Action forgetTravel = in(warps, new Setting.Action("forget_travel", "Learned Travel Times", "Forget",
            () -> vi.modid.client.BurrowSpeedClient.forgetTravel()).askFirst());
    private final Map<HubWarp, Setting.Bool> allowed = new EnumMap<>(HubWarp.class);

    public final Setting.Slider hintX = add(new Setting.Slider("hint_x", "Burrow Warp X (%)", 50, 0, 100, 1));
    public final Setting.Slider hintY = add(new Setting.Slider("hint_y", "Burrow Warp Y (%)", 30, 0, 100, 1));
    public final Setting.Slider hintScale = add(new Setting.Slider("hint_scale", "Burrow Warp Size", 1.2, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Burrow Finder (debug)", false));

    public BurrowFinderFeature() {
        super("diana_burrow_finder", "Burrow Finder",
                "Marks burrows near you and shows where the next one is, from the arrow over a dug burrow and from your spade's Echo.",
                Category.EVENTS, "Diana");
        for (HubWarp w : HubWarp.values()) {
            boolean on = w != HubWarp.TAYLOR && w != HubWarp.DARK_AUCTION;
            allowed.put(w, in(warps, new Setting.Bool("warp_" + w.command, "Use " + w.label + " Warp", on)));
        }
        setEnabled(true);
    }

    private <S extends Setting<?>> S in(Setting.Group g, S s) { s.setGroup(g); return add(s); }

    private Setting.Choice color(String id, String name, String def) {
        return in(colors, new Setting.Choice(id, name, List.copyOf(COLORS.keySet()), def));
    }

    public static int argb(Setting.Choice c) { return COLORS.get(c.get()); }

    public List<HubWarp> allowedWarps() {
        List<HubWarp> out = new ArrayList<>();
        allowed.forEach((w, on) -> { if (on.get()) out.add(w); });
        return out;
    }

    public void disallow(HubWarp w) { allowed.get(w).set(false); }

    public int colorOf(BurrowBook.Target t, boolean isNext) {
        if (t.last()) return argb(lastColor);
        if (t.type == null) return argb(isNext && !t.seen() ? nextColor : guessColor);
        return switch (t.type) {
            case START -> argb(startColor);
            case MOB -> argb(mobColor);
            case TREASURE -> argb(treasureColor);
        };
    }
}
