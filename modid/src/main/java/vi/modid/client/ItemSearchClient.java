package vi.modid.client;

import vi.modid.core.Profiles;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.client.gui.ItemSearchScreen;
import vi.modid.client.gui.ShoppingAddScreen;
import vi.modid.client.gui.Ui;
import vi.modid.itemsearch.ItemIndex;
import vi.modid.itemsearch.ItemSearchFeature;
import vi.modid.itemsearch.ItemStacks;
import vi.modid.itemsearch.MenuNames;
import vi.modid.itemsearch.SackLines;
import vi.modid.itemsearch.ShoppingList;
import vi.modid.mixin.AbstractContainerScreenAccessor;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Item Search: learns what is in the player, their menus and their island chests, and points out where an item is.
 * It never clicks or sends anything.
 */
public final class ItemSearchClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    public static final ItemIndex INDEX = new ItemIndex();
    public static final ShoppingList LIST = new ShoppingList();

    /** A menu is read only once it has been open this long, so its items have arrived. */
    private static final int LOAD_TICKS = 10;
    private static final long CHEST_WAIT_MS = 3_000, TARGET_MS = 60_000;

    private static ItemSearchFeature feature;
    private static KeyMapping openKey;
    private static int ticks;
    private static boolean openWanted;
    private static Object lastLevel;
    private static int levelTicks;

    private static BlockPos clickedChest, clickedChest2;
    private static long clickedAt;

    // what "show me" is pointing at
    private static final Set<String> targetPlaces = new HashSet<>();
    private static String targetKey;
    private static long targetUntil;
    /** The outlined island chests: one block, or two for a double chest. */
    private static final List<BlockPos[]> targetChests = new ArrayList<>();
    private static List<BlockPos[]> visibleChests = List.of();

    private ItemSearchClient() {}

    public static void register(ItemSearchFeature f, KeyMapping.Category category, Path configDir) {
        feature = f;
        INDEX.load(configDir.resolve("skyhub_item_index.json"));
        Profiles.store(() -> {}, () -> LIST.load(Profiles.file("skyhub_shopping_list.json"))); // saved on every change
        openKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.modbyvi.item_search", InputConstants.Type.KEYBOARD, InputConstants.KEY_O, category));
        feature.key.attach(openKey);
        ClientTickEvents.END_CLIENT_TICK.register(ItemSearchClient::tick);
        // quitting must not lose the last few seconds of sack changes
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> INDEX.flush(System.currentTimeMillis(), true));
        ChatFeed.register((message, overlay) -> { if (!overlay) sackChat(message); });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() && hand == InteractionHand.MAIN_HAND) clicked(level.getBlockState(hit.getBlockPos()), hit.getBlockPos());
            return InteractionResult.PASS;
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (screen instanceof AbstractContainerScreen<?> menu) watch(menu);
        });
        WorldRender.register(frame -> {
            if (visibleChests.isEmpty() || System.currentTimeMillis() > targetUntil) return;
            WorldRender.Frame f2 = frame.occluded(); // never drawn through walls
            for (BlockPos[] chest : visibleChests) {
                for (BlockPos p : chest) f2.blockBox(p.getX(), p.getY(), p.getZ(), Ui.ACCENT, 3f);
            }
        });
    }

    public static ItemSearchFeature feature() { return feature; }

    /** Menus and inventory are only read on SkyBlock, so lobby and minigame items are not remembered. */
    public static boolean onSkyBlock() {
        return !SkyBlockLocation.island().isEmpty() || FabricLoader.getInstance().isDevelopmentEnvironment();
    }

    private static boolean ownIsland() {
        return SkyBlockLocation.is("Private Island") && SkyBlockLocation.subArea().equalsIgnoreCase("Your Island");
    }

    public static void openSearch() { Minecraft.getInstance().setScreenAndShow(new ItemSearchScreen()); }

    public static void openPicker(Screen parent) { Minecraft.getInstance().setScreenAndShow(new ShoppingAddScreen(parent, null)); }

    public static void forgetAll() {
        INDEX.forgetAll();
        INDEX.flush(System.currentTimeMillis(), true);
        clearTarget();
    }

    // ------------------------------------------------------------ sack chat

    /** Hypixel says this on joining SkyBlock and after switching profile. */
    private static final Pattern PROFILE = Pattern.compile("^Profile ID: ([0-9a-fA-F-]{32,36})$");

    /** Keeps sack counts right between openings, from the [Sacks] messages and the "Moved ... from your Sacks" line. */
    private static void sackChat(Component message) {
        String plain = Text.strip(message.getString());
        // kept even while switched off, so one profile's items never end up under another
        Matcher profile = PROFILE.matcher(plain);
        if (profile.matches()) {
            INDEX.profile(profile.group(1));
            return;
        }
        if (!feature.isEnabled()) return;
        long now = System.currentTimeMillis();
        if (plain.startsWith("[Sacks]")) {
            String hover = Text.allHoverText(message);
            if (hover == null) return;
            if (feature.debug.get()) LOGGER.info("[item search] '{}' hover={}", plain, hover.replace('\n', '|'));
            INDEX.sackMessage(SackLines.parse(hover), SackLines.window(plain), now, ItemStacks::idByName);
        } else {
            SackLines.Change out = SackLines.moved(plain);
            // with a sack menu open, the menu itself shows the new count
            if (out == null || openedMenu != null && openedMenu.kind() == ItemIndex.Kind.SACK
                    && Minecraft.getInstance().gui.screen() == openedScreen) return;
            if (feature.debug.get()) LOGGER.info("[item search] '{}'", plain);
            INDEX.movedOut(out, now, ItemStacks::idByName);
        }
    }

    // ------------------------------------------------------------ reading

    /**
     * The game's Friends List is on O too. On SkyBlock, when both share a key, Item Search gets it.
     * Called by the mixin; true stops the Friends List. The screen opens on the next tick, so the key's
     * own letter is not typed into the search box.
     */
    public static boolean takeFriendsKey() {
        Minecraft mc = Minecraft.getInstance();
        if (feature == null || !feature.isEnabled() || mc.player == null || mc.gui.screen() != null || !onSkyBlock()
                || !openKey.same(mc.options.keyFriends)) return false;
        openWanted = true;
        return true;
    }

    private static void tick(Minecraft mc) {
        boolean open = openWanted;
        openWanted = false;
        while (openKey.consumeClick()) open = true;
        if (open && feature.isEnabled() && mc.player != null && mc.gui.screen() == null) openSearch();
        if (mc.player == null || mc.level == null) {
            INDEX.flush(System.currentTimeMillis(), true);
            return;
        }
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            levelTicks = 0;
            clickedChest = null;
        }
        levelTicks++;
        ticks++;
        long now = System.currentTimeMillis();
        if (ticks % 4 == 0) visibleChests = now < targetUntil && SkyBlockLocation.is("Private Island")
                ? targetChests.stream().filter(c -> Arrays.stream(c).anyMatch(p -> inSight(mc, p))).toList()
                : List.of();
        if (!feature.isEnabled() || ticks % 20 != 0) return;
        // the island name lags a second behind a world change, and the Rift has its own inventory
        if (levelTicks > 100 && onSkyBlock() && !SkyBlockLocation.is("The Rift")) {
            readPlayer(mc.player, now);
            if (ownIsland()) dropBrokenChests(mc, now);
        }
        INDEX.flush(now, false);
    }

    private static void readPlayer(Player player, long now) {
        ItemIndex.Place inv = new ItemIndex.Place(ItemIndex.Kind.INVENTORY, "Inventory");
        Inventory items = player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE && i < items.getContainerSize(); i++) add(inv, items.getItem(i));
        add(inv, player.getItemBySlot(EquipmentSlot.OFFHAND));
        ItemIndex.Place armor = new ItemIndex.Place(ItemIndex.Kind.ARMOR, "Armor");
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET}) add(armor, player.getItemBySlot(slot));
        INDEX.put("inventory", inv, now);
        INDEX.put("armor", armor, now);
    }

    private static void add(ItemIndex.Place place, ItemStack stack) {
        ItemIndex.Item item = ItemStacks.read(stack, stack.getCount());
        if (item != null) place.items.add(item);
    }

    private static void dropBrokenChests(Minecraft mc, long now) {
        List<String> gone = new ArrayList<>();
        for (Map.Entry<String, ItemIndex.Place> e : INDEX.places().entrySet()) {
            int[] p = e.getValue().pos;
            if (e.getValue().kind != ItemIndex.Kind.CHEST || p == null) continue;
            BlockPos pos = new BlockPos(p[0], p[1], p[2]);
            // only close by, where the blocks are surely there
            if (pos.distSqr(mc.player.blockPosition()) > 256 || !mc.level.isLoaded(pos)) continue;
            if (!(mc.level.getBlockState(pos).getBlock() instanceof ChestBlock)) gone.add(e.getKey());
        }
        gone.forEach(INDEX::forget);
    }

    // ------------------------------------------------------------ island chests

    private static void clicked(BlockState state, BlockPos pos) {
        clickedChest = null;
        if (!(state.getBlock() instanceof ChestBlock) || !ownIsland()) return;
        clickedChest = pos.immutable();
        clickedChest2 = state.getValue(ChestBlock.TYPE) == ChestType.SINGLE ? null
                : ChestBlock.getConnectedBlockPos(pos, state).immutable();
        // a double chest is one place, whichever half was clicked
        if (clickedChest2 != null && clickedChest2.asLong() < clickedChest.asLong()) {
            BlockPos first = clickedChest2;
            clickedChest2 = clickedChest;
            clickedChest = first;
        }
        clickedAt = System.currentTimeMillis();
    }

    private static String chestId(BlockPos p) { return "chest_" + p.getX() + "_" + p.getY() + "_" + p.getZ(); }

    // ------------------------------------------------------------ menus

    private static MenuNames.Menu openedMenu;
    private static BlockPos openedPos, openedPos2;
    private static Screen openedScreen;
    /** What this sack menu showed at the last read. Its slots can be older than the chat, so only changes count. */
    private static final Map<String, Long> openedRead = new HashMap<>();

    private static void watch(AbstractContainerScreen<?> menu) {
        if (menu != openedScreen) { // a window resize sets the same screen up again
            openedScreen = menu;
            openedMenu = null;
            openedPos = openedPos2 = null;
            openedRead.clear();
            String title = menu.getTitle().getString();
            if (MenuNames.isChestTitle(title)) {
                if (clickedChest != null && System.currentTimeMillis() - clickedAt < CHEST_WAIT_MS) {
                    openedPos = clickedChest;
                    openedPos2 = clickedChest2;
                    openedMenu = new MenuNames.Menu(ItemIndex.Kind.CHEST, chestId(openedPos),
                            "Chest at " + openedPos.getX() + " " + openedPos.getY() + " " + openedPos.getZ());
                    clickedChest = null;
                }
            } else {
                openedMenu = MenuNames.parse(title);
            }
        }
        MenuNames.Menu place = openedMenu;
        BlockPos pos = openedPos, pos2 = openedPos2;
        int[] age = {0};
        List<Slot> lit = new ArrayList<>();
        ScreenEvents.afterTick(menu).register(s -> {
            age[0]++;
            if (age[0] % 5 == 0) light(menu, place, lit);
            if (age[0] % LOAD_TICKS == 0) read(menu, place, pos, pos2);
        });
        ScreenEvents.remove(menu).register(s -> {
            if (age[0] >= LOAD_TICKS) read(menu, place, pos, pos2);
            INDEX.flush(System.currentTimeMillis(), true);
        });
        ScreenEvents.afterExtract(menu).register((s, g, mx, my, delta) -> drawLit(menu, g, lit));
    }

    private static List<Slot> containerSlots(AbstractContainerScreen<?> menu) {
        Player player = Minecraft.getInstance().player;
        if (player == null) return List.of();
        return menu.getMenu().slots.stream().filter(s -> s.container != player.getInventory()).toList();
    }

    private static void read(AbstractContainerScreen<?> menu, MenuNames.Menu where, BlockPos pos, BlockPos pos2) {
        if (where == null || !feature.isEnabled() || !onSkyBlock()) return;
        List<Slot> slots = containerSlots(menu);
        if (slots.isEmpty()) return;
        ItemIndex.Place place = new ItemIndex.Place(where.kind(), where.label());
        if (pos != null) place.pos = new int[]{pos.getX(), pos.getY(), pos.getZ()};
        if (pos2 != null) place.pos2 = new int[]{pos2.getX(), pos2.getY(), pos2.getZ()};
        // the column of the worn set in the wardrobe: those items are already counted as armor
        int worn = -1;
        if (where.kind() == ItemIndex.Kind.WARDROBE) {
            for (int i = 0; i < slots.size(); i++) {
                if (MenuNames.isEquippedButton(slots.get(i).getItem().getHoverName().getString())) worn = i % 9;
            }
        }
        String filter = null; // the quality the gemstone sack is filtered to
        if (where.kind() == ItemIndex.Kind.SACK && where.label().startsWith("Gemstone")) {
            for (Slot slot : slots) {
                String f = MenuNames.gemFilter(Text.lore(slot.getItem()));
                if (f != null) filter = f;
            }
        }
        for (int i = 0; i < slots.size(); i++) {
            ItemStack stack = slots.get(i).getItem();
            if (stack.isEmpty()) continue;
            switch (where.kind()) {
                case CHEST -> add(place, stack);
                case SACK -> readSack(place, stack, filter);
                // the top row of a storage page is its buttons
                case ENDER_CHEST, BACKPACK -> { if (i >= 9) add(place, stack); }
                // other menus: real items have a SkyBlock id, buttons and panes don't
                default -> { if (i % 9 != worn && !Text.skyblockId(stack).isEmpty()) add(place, stack); }
            }
        }
        if (where.kind() == ItemIndex.Kind.SACK) readSackPlace(where, place, filter != null);
        else INDEX.put(where.id(), place, System.currentTimeMillis());
    }

    private static void readSackPlace(MenuNames.Menu where, ItemIndex.Place place, boolean filtered) {
        if (place.items.isEmpty()) return;
        // the first look at an unfiltered sack shows all of it; after that only the slots that changed are news
        boolean whole = openedRead.isEmpty() && !filtered;
        place.items.removeIf(i -> Long.valueOf(i.count).equals(openedRead.put(i.key, i.count)));
        INDEX.putSack(where.id(), place, whole, System.currentTimeMillis());
    }

    private static void readSack(ItemIndex.Place place, ItemStack stack, String filter) {
        List<String> lore = Text.lore(stack);
        if (place.label.startsWith("Gemstone")) {
            Map<String, Long> gems = MenuNames.gems(lore);
            long amount = MenuNames.amount(lore);
            if (gems.isEmpty() && filter != null && amount >= 0) gems = Map.of(filter, amount);
            if (gems.isEmpty()) return;
            String id = Text.skyblockId(stack);
            String gem = id.matches("(ROUGH|FLAWED|FINE)_[A-Z]+_GEM") ? id.split("_")[1]
                    : MenuNames.clean(stack.getHoverName().getString()).split(" ")[0].toUpperCase(java.util.Locale.ROOT);
            gems.forEach((quality, n) -> {
                String key = quality.toUpperCase(java.util.Locale.ROOT) + "_" + gem + "_GEM";
                place.items.add(new ItemIndex.Item(key, quality + " " + Text.titleCase(gem) + " Gemstone",
                        "minecraft:emerald", null, n));
            });
            return;
        }
        long stored = MenuNames.stored(lore);
        if (stored < 0) return;
        ItemIndex.Item item = ItemStacks.read(stack, stored);
        if (item == null) return;
        item.lore = null; // a sack slot's lore is about the sack, and its stored amount goes stale
        place.items.add(item);
    }

    // ------------------------------------------------------------ show me

    /**
     * Points out the places an item was seen: island chests are outlined when in sight, and the item lights up
     * in the other menus once you open them yourself. Sends and clicks nothing.
     */
    public static void show(ItemIndex.Item item, List<ItemIndex.Hit> hits) {
        clearTarget();
        if (hits.isEmpty()) return;
        targetKey = item.key;
        targetUntil = System.currentTimeMillis() + TARGET_MS;
        ItemIndex.Hit main = null; // the fullest place that is not on you, else the first
        for (ItemIndex.Hit hit : hits) {
            targetPlaces.add(hit.placeId());
            ItemIndex.Place p = hit.place();
            if (!p.live() && (main == null || hit.count() > main.count())) main = hit;
            if (p.kind != ItemIndex.Kind.CHEST || p.pos == null || targetChests.size() >= 16) continue;
            BlockPos first = new BlockPos(p.pos[0], p.pos[1], p.pos[2]);
            targetChests.add(p.pos2 == null ? new BlockPos[]{first}
                    : new BlockPos[]{first, new BlockPos(p.pos2[0], p.pos2[1], p.pos2[2])});
        }
        if (main == null) main = hits.getFirst();
        ItemIndex.Place p = main.place();
        int more = hits.size() - 1;
        String also = more == 0 ? "" : " and " + more + (more == 1 ? " other place" : " other places");
        if (p.kind == ItemIndex.Kind.CHEST && p.pos != null) {
            Chat.say(item.name + " is in the " + p.label.replace("Chest at", "chest at") + also + " on your island. "
                    + (SkyBlockLocation.is("Private Island") ? "Chests are outlined when you can see them." : "Go to your island to see it outlined."));
        } else if (p.live()) {
            Chat.say(item.name + " is in your " + p.label.toLowerCase(java.util.Locale.ROOT) + also + ". Open your inventory to see it lit up.");
        } else {
            Chat.say(item.name + " is in your " + p.label + also + ". Open it to see the item lit up.");
        }
    }

    private static void clearTarget() {
        targetPlaces.clear();
        targetKey = null;
        targetChests.clear();
        visibleChests = List.of();
    }

    private static boolean inSight(Minecraft mc, BlockPos pos) {
        Vec3 eye = mc.player.getEyePosition(), mid = Vec3.atCenterOf(pos);
        if (eye.distanceToSqr(mid) > 64 * 64) return false;
        // the middle and a point toward each side, so a chest that is partly behind something still counts
        double[][] offsets = {{0, 0, 0}, {0.35, 0, 0}, {-0.35, 0, 0}, {0, 0.3, 0}, {0, -0.3, 0}, {0, 0, 0.35}, {0, 0, -0.35}};
        for (double[] o : offsets) {
            BlockHitResult hit = mc.level.clip(new ClipContext(eye, mid.add(o[0], o[1], o[2]),
                    ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) return true;
        }
        return false;
    }

    private static final Pattern STORAGE_PAGE = Pattern.compile("^(?:Ender Chest Page (\\d+)|Backpack Slot (\\d+))$");

    private static void light(AbstractContainerScreen<?> menu, MenuNames.Menu where, List<Slot> lit) {
        lit.clear();
        if (targetKey == null || System.currentTimeMillis() > targetUntil) return;
        if (menu.getTitle().getString().equals("Storage")) { // the page buttons of the /storage overview
            for (Slot slot : containerSlots(menu)) {
                Matcher m = STORAGE_PAGE.matcher(Text.name(slot.getItem()));
                if (m.matches() && targetPlaces.contains((m.group(1) != null ? "ender_" + m.group(1) : "backpack_" + m.group(2)))) {
                    lit.add(slot);
                }
            }
            return;
        }
        List<Slot> look = new ArrayList<>();
        if (targetPlaces.contains("inventory") || targetPlaces.contains("armor")) {
            menu.getMenu().slots.stream()
                    .filter(s -> Minecraft.getInstance().player != null && s.container == Minecraft.getInstance().player.getInventory())
                    .forEach(look::add);
        }
        if (where != null && targetPlaces.contains(where.id())) look.addAll(containerSlots(menu));
        for (Slot slot : look) {
            ItemStack stack = slot.getItem();
            ItemIndex.Item item = ItemStacks.read(stack, 1);
            if (item == null) continue;
            boolean same = item.key.equals(targetKey)
                    || item.key.startsWith(ItemIndex.NAME_PREFIX) && targetKey.equals(ItemStacks.idByName(item.name))
                    // one gemstone sack slot holds every quality
                    || where != null && where.label().startsWith("Gemstone") && targetKey.endsWith("_GEM")
                            && item.key.endsWith(targetKey.substring(targetKey.indexOf('_')));
            if (same) lit.add(slot);
        }
    }

    private static void drawLit(AbstractContainerScreen<?> menu, GuiGraphicsExtractor g, List<Slot> lit) {
        if (lit.isEmpty() || !(menu instanceof AbstractContainerScreenAccessor box)) return;
        g.nextStratum();
        for (Slot slot : lit) {
            int x = box.modbyvi$getLeftPos() + slot.x, y = box.modbyvi$getTopPos() + slot.y;
            g.fill(x, y, x + 16, y + 16, 0x664FC3F7);
            g.fill(x - 1, y - 1, x + 17, y, Ui.ACCENT);
            g.fill(x - 1, y + 16, x + 17, y + 17, Ui.ACCENT);
            g.fill(x - 1, y, x, y + 16, Ui.ACCENT);
            g.fill(x + 16, y, x + 17, y + 16, Ui.ACCENT);
        }
    }
}
