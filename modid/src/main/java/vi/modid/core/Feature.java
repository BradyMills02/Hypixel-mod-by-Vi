package vi.modid.core;

import java.util.ArrayList;
import java.util.List;

/**
 * One toggleable module (e.g. "Slayer Boss Timer"). Subclass it and override
 * onEnable/onDisable, or just read isEnabled() and your settings from your own event hooks.
 */
public class Feature {
    private final String id;
    private final String name;
    private final String description;
    private final Category category;
    private final String subcategory; // null = no subcategory
    private final List<Setting<?>> settings = new ArrayList<>();
    private boolean enabled;
    private boolean settingsOnly;

    public Feature(String id, String name, String description, Category category, String subcategory) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.category = category;
        this.subcategory = subcategory;
    }

    public Feature(String id, String name, String description, Category category) {
        this(id, name, description, category, null);
    }

    /** Adds a setting and returns it so you can keep a reference to read it later. */
    public <S extends Setting<?>> S add(S setting) {
        settings.add(setting);
        return setting;
    }

    /** Adds a setting that shows on the Dev tab. Not needed for names ending in "(debug)", which go there anyway. */
    public <S extends Setting<?>> S addDev(S setting) {
        setting.markDev();
        return add(setting);
    }

    public void setEnabled(boolean enabled) {
        if (this.enabled == enabled) return;
        this.enabled = enabled;
        if (enabled) onEnable(); else onDisable();
    }

    protected void onEnable() {}
    protected void onDisable() {}

    public String id() { return id; }
    public String name() { return name; }
    public String description() { return description; }
    public Category category() { return category; }
    public String subcategory() { return subcategory; }
    /** A settingsOnly feature has no on/off switch; it is always active and its settings are always shown. */
    public Feature settingsOnly() { this.settingsOnly = true; return this; }
    public boolean isSettingsOnly() { return settingsOnly; }
    public boolean isEnabled() { return settingsOnly || enabled; }
    public List<Setting<?>> settings() { return settings; }

    /** The settings on this feature's own card: everything but the ones on the Dev tab. */
    public List<Setting<?>> menuSettings() {
        return settings().stream().filter(s -> !s.isDev()).toList();
    }
}
