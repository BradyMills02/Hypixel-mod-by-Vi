package vi.modid.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.List;

/** A single configurable value belonging to a Feature. */
public abstract class Setting<T> {
    private final String id;
    private final String name;
    private final T defaultValue;
    protected T value;
    private boolean hidden;
    private boolean dev;
    private Group group; // null = always shown; otherwise only while that dropdown is open

    protected Setting(String id, String name, T defaultValue) {
        this.id = id;
        this.name = name;
        this.value = defaultValue;
        this.defaultValue = defaultValue;
    }

    public String id() { return id; }
    public String name() { return name; }
    public T get() { return value; }
    /** The value written in the code, whatever has been loaded since. */
    public T defaultValue() { return defaultValue; }
    public void set(T v) { this.value = v; }

    /** Put this setting inside a dropdown group (hidden until the group is opened). */
    public void setGroup(Group g) { this.group = g; }
    public Group group() { return group; }
    public boolean visible() { return !hidden && (group == null || group.get()); }

    /** Saved like any setting but never listed in the menu (it is changed by clicking a panel). */
    public void hide() { hidden = true; }
    public boolean hidden() { return hidden; }

    /** Listed on the Dev tab instead of the feature's own card, though it is still saved with the feature. */
    public void markDev() { dev = true; }
    /** Debug logs and test tools. A name ending in "(debug)" is enough; use Feature.addDev for the rest. */
    public boolean isDev() { return dev || name.endsWith("(debug)"); }

    /** Buttons return false so they aren't written to the config file. */
    public boolean persistent() { return true; }

    public abstract JsonElement toJson();
    public abstract void fromJson(JsonElement e);

    public static final class Bool extends Setting<Boolean> {
        public Bool(String id, String name, boolean def) { super(id, name, def); }
        public void toggle() { value = !value; }
        // REMOVE AT FIRST RELEASE (get and saved): Test Mode makes debug settings read as on
        @Override public Boolean get() { return value || TestMode.isDebugSetting(id()) && TestMode.on(); }
        /** What the player chose, ignoring Test Mode. The menu shows this. */
        public boolean saved() { return value; }
        @Override public JsonElement toJson() { return new JsonPrimitive(value); }
        @Override public void fromJson(JsonElement e) { value = e.getAsBoolean(); }
    }

    public static final class Slider extends Setting<Double> {
        private final double min, max, step;

        public Slider(String id, String name, double def, double min, double max, double step) {
            super(id, name, def);
            this.min = min; this.max = max; this.step = step;
        }

        public double fraction() { return (value - min) / (max - min); }

        public void setFromFraction(double t) {
            double v = min + Math.max(0, Math.min(1, t)) * (max - min);
            if (step > 0) v = Math.round((v - min) / step) * step + min;
            value = Math.max(min, Math.min(max, v));
        }

        public String display() {
            return step >= 1 ? String.valueOf(Math.round(value)) : String.format("%.2f", value);
        }

        @Override public JsonElement toJson() { return new JsonPrimitive(value); }
        @Override public void fromJson(JsonElement e) {
            value = Math.max(min, Math.min(max, e.getAsDouble()));
        }
    }

    /** A number you type in, for values that need to be exact. */
    public static final class Number extends Setting<Double> {
        private final double min, max;

        public Number(String id, String name, double def, double min, double max) {
            super(id, name, def);
            this.min = min; this.max = max;
        }

        /** Every digit that matters and no more: 1.125, 1.1, 5. */
        public String display() {
            return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        }

        /** Takes what was typed; anything that isn't a number leaves the value alone. */
        public void parse(String typed) {
            try { put(Double.parseDouble(typed.trim().replace(',', '.'))); }
            catch (NumberFormatException ignored) {}
        }

        private void put(double v) {
            if (Double.isFinite(v)) value = Math.max(min, Math.min(max, v));
        }

        @Override public JsonElement toJson() { return new JsonPrimitive(value); }
        @Override public void fromJson(JsonElement e) { put(e.getAsDouble()); }
    }

    public static final class Choice extends Setting<String> {
        private final List<String> options;
        private final java.util.Map<String, String> aliases = new java.util.HashMap<>();

        /** A value older versions saved, read as this one. */
        public Choice alias(String old, String now) { aliases.put(old, now); return this; }

        public Choice(String id, String name, List<String> options, String def) {
            super(id, name, def);
            this.options = options;
        }

        public void cycle() {
            int i = options.indexOf(value);
            value = options.get((i + 1) % options.size());
        }

        @Override public JsonElement toJson() { return new JsonPrimitive(value); }
        @Override public void fromJson(JsonElement e) {
            String s = aliases.getOrDefault(e.getAsString(), e.getAsString());
            if (options.contains(s)) value = s;
        }
    }

    /** A dropdown header: click it to show or hide the settings put in it with setGroup. Starts closed. */
    public static final class Group extends Setting<Boolean> {
        public Group(String id, String name) { super(id, name, false); }
        public void toggle() { value = !value; }
        @Override public boolean persistent() { return false; }
        @Override public JsonElement toJson() { return new JsonPrimitive(value); }
        @Override public void fromJson(JsonElement e) {}
    }

    /** Rebinds a Minecraft key from our own menu. Minecraft stores the key, so nothing is saved here. */
    public static final class Keybind extends Setting<String> {
        private KeyMapping mapping;

        public Keybind(String id, String name) { super(id, name, ""); }

        public void attach(KeyMapping m) { mapping = m; }

        public String keyName() { return mapping == null ? "?" : mapping.getTranslatedKeyMessage().getString(); }

        public void bind(InputConstants.Key key) {
            if (mapping == null) return;
            mapping.setKey(key);
            KeyMapping.resetMapping();
            Minecraft.getInstance().options.save();
        }

        @Override public boolean persistent() { return false; }
        @Override public JsonElement toJson() { return new JsonPrimitive(value); }
        @Override public void fromJson(JsonElement e) {}
    }

    /** A button that runs something when clicked (e.g. "Reset session"). */
    public static final class Action extends Setting<String> {
        private final Runnable action;
        private boolean asks;

        public Action(String id, String name, String buttonLabel, Runnable action) {
            super(id, name, buttonLabel);
            this.action = action;
        }

        public void run() { action.run(); }

        /** This button wipes something saved, so the menu asks for a second click. */
        public Action askFirst() { asks = true; return this; }

        public boolean asksFirst() { return asks; }

        @Override public boolean persistent() { return false; }
        @Override public JsonElement toJson() { return new JsonPrimitive(value); }
        @Override public void fromJson(JsonElement e) {}
    }
}
