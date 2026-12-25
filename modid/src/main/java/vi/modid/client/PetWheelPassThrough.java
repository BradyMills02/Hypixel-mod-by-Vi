package vi.modid.client;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import vi.modid.client.gui.PetWheelEditScreen;
import vi.modid.client.gui.PetWheelScreen;
import vi.modid.pets.PetText;
import vi.modid.pets.PetWheelStore;
import vi.modid.skyblock.Text;

/**
 * The optional "Equip From The Wheel" mode (off by default; Hypixel may not allow it). The wheel is drawn over the
 * real Pets menu and one click on a slice is passed on as one click on that pet, or on the page arrow when the pet
 * is on another page. It never clicks on its own, never waits and clicks again, and never queues a click.
 */
public final class PetWheelPassThrough {
    private static final long WAIT_FOR_MENU_MS = 5_000, PAGE_TURN_MS = 3_000, SETTLE_MS = 250, AFTER_PICK_MS = 1_500;

    private static KeyMapping key;
    private static PetWheelScreen view; // the wheel while it is over the menu, else null
    private static Screen menuScreen;
    private static long armedUntil, ignoreUntil;
    private static long pickedUntil; // after the pet click: the menu stays hidden while the server closes it
    private static int ticksGone; // since the menu under the wheel was last the open screen

    private PetWheelPassThrough() {}

    /** The wheel key: one command for one press, the wheel then sits over the menu that opens. */
    static void open(KeyMapping openKey) {
        var player = Minecraft.getInstance().player;
        if (player == null || view != null && System.currentTimeMillis() < armedUntil) return;
        key = openKey;
        view = PetWheelScreen.over(openKey, new PetWheelScreen.Host() {
            @Override
            public void pick(PetWheelStore.Pet pet) { click(pet); }

            @Override
            public void edit() {
                PetWheelStore.Wheel wheel = view == null ? null : view.current();
                dismiss();
                player.closeContainer();
                Minecraft.getInstance().setScreenAndShow(new PetWheelEditScreen(null, wheel));
            }
        });
        armedUntil = System.currentTimeMillis() + WAIT_FOR_MENU_MS;
        menuScreen = null;
        player.connection.sendCommand("pets");
    }

    /** True while the wheel is standing in front of this screen, so the menu itself is not drawn. */
    public static boolean hides(Object screen) { return view != null && screen == menuScreen; }

    private static void dismiss() {
        view = null;
        menuScreen = null;
        armedUntil = 0;
        pickedUntil = 0;
    }

    /** Once the menu under the wheel has closed, the next Pets menu is left alone. */
    static void tick(Minecraft mc) {
        if (view == null) return;
        if (pickedUntil > 0 && System.currentTimeMillis() > pickedUntil) {
            dismiss(); // the server left the menu open, so show it
        } else if (armedUntil > 0) {
            if (System.currentTimeMillis() > armedUntil) dismiss(); // no menu ever opened
        } else if (mc.gui.screen() == menuScreen) {
            ticksGone = 0;
        } else if (++ticksGone > 5) {
            dismiss();
        }
    }

    /** Called for every Pets menu that opens; does nothing unless the wheel key opened it (or turned its page). */
    static void attach(AbstractContainerScreen<?> menu) {
        long now = System.currentTimeMillis();
        boolean opening = now < armedUntil, turningPage = menuScreen != null;
        if (view == null || !opening && !turningPage) {
            dismiss();
            return;
        }
        armedUntil = 0;
        menuScreen = menu;
        ticksGone = 0;
        ignoreUntil = now + SETTLE_MS; // the items arrive just after the menu does

        ScreenEvents.afterExtract(menu).register((s, g, mx, my, delta) -> {
            if (!hides(s)) return;
            view.width = s.width;
            view.height = s.height;
            if (pickedUntil > 0) return; // picked: nothing to draw while the menu closes
            g.nextStratum();
            view.extractBackground(g, mx, my, delta);
            view.extractRenderState(g, mx, my, delta);
        });
        ScreenMouseEvents.allowMouseClick(menu).register((s, event) -> {
            if (!hides(s)) return true;
            // a quick second click must not reach the hidden menu
            if (pickedUntil == 0) view.mouseClicked(event, false);
            return false;
        });
        // nothing else may reach the hidden menu
        ScreenMouseEvents.allowMouseRelease(menu).register((s, event) -> !hides(s));
        ScreenMouseEvents.allowMouseDrag(menu).register((s, event, dx, dy) -> !hides(s));
        ScreenMouseEvents.allowMouseScroll(menu).register((s, mx, my, dx, dy) -> !hides(s));
        ScreenKeyboardEvents.allowKeyPress(menu).register((s, event) -> {
            if (!hides(s)) return true;
            if (key.matches(event)) { // the wheel key again: show the normal menu
                if (view.stillHeld()) return false;
                dismiss();
                return false;
            }
            if (event.isEscape() || Minecraft.getInstance().options.keyInventory.matches(event)) {
                dismiss();
                return true; // closes the menu as usual
            }
            return false;
        });
    }

    /** One click from you: on the pet if it is on this page, else on the arrow towards it. */
    private static void click(PetWheelStore.Pet pet) {
        Minecraft mc = Minecraft.getInstance();
        if (!(menuScreen instanceof AbstractContainerScreen<?> menu) || mc.player == null || mc.gameMode == null
                || System.currentTimeMillis() < ignoreUntil || !menu.getMenu().getCarried().isEmpty()) return;
        int page = PetText.page(menu.getTitle().getString());
        Slot next = null, previous = null, found = null;
        for (Slot slot : menu.getMenu().slots) {
            var stack = slot.getItem();
            if (stack.isEmpty() || slot.container == mc.player.getInventory()) continue;
            String title = Text.name(stack);
            PetText.Name name = PetText.item(title);
            if (name != null && pet.key.equals(PetWheelClient.keyOf(stack, name))) found = slot;
            else if (title.equals("Next Page")) next = slot;
            else if (title.equals("Previous Page")) previous = slot;
        }
        if (found != null) {
            // only a pet that says it can be summoned: never despawns one, and not in any other click mode
            var lore = PetWheelClient.lore(found.getItem());
            if (!PetText.canSummon(lore)) {
                Chat.say(PetText.isEquipped(lore) ? pet.name + " is already equipped."
                        : "That click would not summon " + pet.name + ", so nothing was clicked.");
                return;
            }
            send(menu, found);
            pickedUntil = System.currentTimeMillis() + AFTER_PICK_MS;
            return;
        }
        if (pet.page == page) pet.page = 0; // it has moved since it was last seen
        Slot arrow = pet.page > 0 && pet.page < page ? previous : next != null ? next : previous;
        if (arrow == null) {
            Chat.say(pet.name + " is not in your Pets menu.");
            return;
        }
        send(menu, arrow);
        view.clickAgain(pet.key);
        // wait for the new page, so a fast second click cannot turn two pages
        ignoreUntil = System.currentTimeMillis() + PAGE_TURN_MS;
    }

    private static void send(AbstractContainerScreen<?> menu, Slot slot) {
        Minecraft mc = Minecraft.getInstance();
        // 0 is the server's number for a left click, whatever the mouse's own number is
        mc.gameMode.handleContainerInput(menu.getMenu().containerId, slot.index, 0, ContainerInput.PICKUP, mc.player);
    }
}
