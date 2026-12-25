package vi.modid.client;

import net.fabricmc.loader.api.FabricLoader;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.lodestone.HypixelLocation;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;
import vi.modid.client.gui.PetWheelScreen;
import vi.modid.client.gui.Ui;
import vi.modid.mixin.AbstractContainerScreenAccessor;
import vi.modid.pets.PetText;
import vi.modid.pets.PetWheelFeature;
import vi.modid.pets.PetWheelStore;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.Text;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * The pet wheel's key, the reading of the Pets menu, and the highlight on the pet you picked. It never clicks
 * anything: it sends /pets for your one click and shows you where the pet is.
 */
public final class PetWheelClient {
    private static final long HIGHLIGHT_MS = 30_000;

    private static PetWheelFeature feature;
    private static KeyMapping openKey;
    private static boolean waitRelease; // the wheel key has not been let go since it was last used
    private static String wanted; // key of the pet to point out
    private static long wantedUntil;

    private PetWheelClient() {}

    public static void register(PetWheelFeature f, KeyMapping.Category category, Path configDir) {
        feature = f;
        PetWheelStore.load(configDir);
        openKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.modbyvi.pet_wheel", InputConstants.Type.KEYBOARD, InputConstants.KEY_R, category));
        feature.key.attach(openKey);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            PetWheelPassThrough.tick(mc);
            boolean down = isDown(openKey);
            if (!down) waitRelease = false;
            else if (mc.gui.screen() != null) waitRelease = true;
            while (openKey.consumeClick()) {
                if (waitRelease) continue;
                if (feature.isEnabled() && mc.player != null && mc.gui.screen() == null && onHypixel(mc)) {
                    if (feature.equipFromWheel.get()) PetWheelPassThrough.open(openKey);
                    else PetWheelScreen.open(openKey);
                    waitRelease = isDown(openKey);
                }
            }
        });

        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> menu) || !feature.isEnabled()
                    || !PetText.isPetsMenu(menu.getTitle().getString())) return;
            int[] ticks = {0};
            ScreenEvents.afterTick(screen).register(t -> { if (ticks[0]++ % 5 == 0) read(menu); });
            ScreenEvents.afterExtract(screen).register(PetWheelClient::highlight);
            PetWheelPassThrough.attach(menu);
        });

        ChatFeed.register((message, overlay) -> {
            if (overlay) return;
            String now = PetText.chat(Text.strip(message.getString()).trim());
            if (now == null) return;
            PetWheelStore.setEquipped(now);
            PetWheelStore.Pet w = wanted == null ? null : PetWheelStore.pet(wanted);
            if (w != null && w.name.equals(now)) wanted = null;
        });
    }

    private static boolean isDown(KeyMapping key) {
        var bound = KeyMappingHelper.getBoundKeyOf(key);
        return bound.getType() == InputConstants.Type.KEYBOARD && InputConstants.isKeyDown(bound.getValue());
    }

    /** By address, or because SkyBlock's tab list is there (some players join through another address). */
    private static boolean onHypixel(Minecraft mc) {
        return HypixelLocation.onHypixel(mc) || !SkyBlockLocation.island().isEmpty()
                || FabricLoader.getInstance().isDevelopmentEnvironment();
    }

    /** One command for your one click, then the pet is lit up in the menu for you to click. */
    public static void choose(PetWheelStore.Pet pet) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        wanted = pet.key;
        wantedUntil = System.currentTimeMillis() + HIGHLIGHT_MS;
        player.connection.sendCommand("pets");
    }

    /** One command for one key press: the normal Pets menu, with nothing picked out. */
    public static void openMenu() {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        wanted = null;
        player.connection.sendCommand("pets");
    }

    static List<String> lore(ItemStack stack) {
        return stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().stream()
                .map(l -> Text.strip(l.getString())).toList();
    }

    /** Which pet this stack is, as the key it is saved under, or null if it is not one of your pets. */
    static String keyOf(ItemStack stack, PetText.Name name) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null) {
            String info = data.copyTag().getStringOr("petInfo", "");
            if (!info.isEmpty()) {
                try {
                    JsonObject o = JsonParser.parseString(info).getAsJsonObject();
                    if (o.has("uuid")) return o.get("uuid").getAsString();
                    if (o.has("uniqueId")) return o.get("uniqueId").getAsString();
                    if (o.has("tier")) return name.name() + "|" + o.get("tier").getAsString();
                } catch (RuntimeException ignored) {
                    // fall back to the name
                }
            }
        }
        return name.name();
    }

    private static void read(AbstractContainerScreen<?> menu) {
        boolean changed = false;
        int page = PetText.page(menu.getTitle().getString());
        for (Slot slot : menu.getMenu().slots) {
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            PetText.Name name = PetText.item(Text.name(stack));
            if (name == null) continue;
            List<String> lore = lore(stack);
            if (!PetText.isOwnedPet(lore)) continue;
            changed |= PetWheelStore.seen(keyOf(stack, name), name.name(), name.level(), skin(stack),
                    PetText.skill(lore), name.favourite());
            changed |= PetWheelStore.seenOnPage(keyOf(stack, name), page);
            if (PetText.isEquipped(lore)) {
                PetWheelStore.setEquipped(name.name());
                GriffinClient.seenInMenu(name.name());
            }
        }
        if (changed) PetWheelStore.save();
    }

    private static String skin(ItemStack stack) {
        ResolvableProfile profile = stack.get(DataComponents.PROFILE);
        if (profile == null) return null;
        for (Property p : profile.partialProfile().properties().get("textures")) return p.value();
        return null;
    }

    /** The pet's own head, or a bone when it has not been seen with one. */
    public static ItemStack icon(PetWheelStore.Pet pet) {
        if (pet == null || pet.skin == null) return new ItemStack(Items.BONE);
        ItemStack stack = new ItemStack(Items.PLAYER_HEAD);
        Multimap<String, Property> props = LinkedHashMultimap.create();
        props.put("textures", new Property("textures", pet.skin));
        UUID id = UUID.nameUUIDFromBytes(pet.skin.getBytes(StandardCharsets.UTF_8));
        stack.set(DataComponents.PROFILE,
                ResolvableProfile.createResolved(new GameProfile(id, "", new PropertyMap(props))));
        return stack;
    }

    private static void highlight(Screen screen, GuiGraphicsExtractor g, int mx, int my, float delta) {
        if (wanted == null || System.currentTimeMillis() > wantedUntil || !feature.isEnabled()
                || !(screen instanceof AbstractContainerScreen<?> menu)
                || !(screen instanceof AbstractContainerScreenAccessor box)) return;
        PetWheelStore.Pet pet = PetWheelStore.pet(wanted);
        if (pet == null) return;
        Slot found = null, next = null, previous = null;
        for (Slot slot : menu.getMenu().slots) {
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            String title = Text.name(stack);
            PetText.Name name = PetText.item(title);
            if (name != null && wanted.equals(keyOf(stack, name))) found = slot;
            else if (title.equals("Next Page")) next = slot;
            else if (title.equals("Previous Page")) previous = slot;
        }
        int page = PetText.page(menu.getTitle().getString());
        boolean loaded = menu.getMenu().slots.stream().anyMatch(s -> PetText.item(Text.name(s.getItem())) != null);
        if (found == null && loaded && pet.page == page) pet.page = 0;
        Slot arrow = pet.page > 0 && pet.page < page && previous != null ? previous : next != null ? next : previous;
        Slot light = found != null ? found : arrow;
        String note = found != null ? "Click the lit " + pet.name + " to equip it"
                : light != null ? pet.name + " is on another page" : pet.name + " is not in this menu";
        g.nextStratum();
        var font = Minecraft.getInstance().font;
        int left = box.modbyvi$getLeftPos(), top = box.modbyvi$getTopPos();
        g.text(font, Component.literal(note), left + (box.modbyvi$getImageWidth() - font.width(note)) / 2,
                Math.max(2, top - 11), Ui.ACCENT);
        if (light == null) return;
        int x = left + light.x, y = top + light.y;
        g.fill(x, y, x + 16, y + 16, 0x664FC3F7);
        g.fill(x - 1, y - 1, x + 17, y, Ui.ACCENT);
        g.fill(x - 1, y + 16, x + 17, y + 17, Ui.ACCENT);
        g.fill(x - 1, y, x, y + 16, Ui.ACCENT);
        g.fill(x + 16, y, x + 17, y + 16, Ui.ACCENT);
    }
}
