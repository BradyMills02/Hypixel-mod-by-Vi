package vi.modid.dungeons;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Base for dungeon features: puts them in the Dungeons tab and adds the usual panel position settings on request. */
public abstract class DungeonFeature extends Feature {
    protected Setting.Group layout;

    protected DungeonFeature(String id, String name, String description, String subcategory) {
        super(id, name, description, Category.DUNGEONS, subcategory);
    }

    protected <S extends Setting<?>> S inLayout(S s) {
        if (layout == null) layout = add(new Setting.Group("layout", "Panel Position & Size"));
        s.setGroup(layout);
        return add(s);
    }
}
