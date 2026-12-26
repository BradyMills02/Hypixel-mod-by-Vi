package vi.modid.client;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.alerts.Alerts;
import vi.modid.client.gui.GreenhouseScreen;
import vi.modid.core.Profiles;
import vi.modid.greenhouse.Diagnostics;
import vi.modid.greenhouse.GreenhouseData;
import vi.modid.greenhouse.GreenhouseFeature;
import vi.modid.greenhouse.GreenhousePanelFeature;
import vi.modid.greenhouse.Layout;
import vi.modid.greenhouse.Plant;
import vi.modid.greenhouse.PlantNames;
import vi.modid.greenhouse.Plants;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static vi.modid.hud.Panel.*;

/**
 * The greenhouse in the world: compares the slots with the open layout, shows what is missing, and keeps the growth
 * clock from the Crop Diagnostics menu. It only looks and draws; planting and watering stay up to the player.
 */
public final class GreenhouseClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    public static final GreenhouseData DATA = new GreenhouseData();
    /** The Garden is 5 x 5 plots of 96 blocks, and a greenhouse has its slots in the middle of one. */
    private static final int PLOT = 96, GARDEN = 240, EDGE = 43, SOIL_Y = 73;
    private static final int BLUE_BOX = 0xFF4FC3F7, RED_BOX = 0xFFFF5555, BROWN_BOX = 0xFFC98A4B, GOLD_BOX = 0xFFFFD54F;

    public enum State { DONE, MISSING, WRONG, GROUND, FREE, GROWN }

    /** How one plant of the layout looks in the world. {@code found} is what stands there instead. */
    private record Spot(Layout.Piece piece, State state, String found) {}

    /** A plant that is an entity, with where it stands counted from the greenhouse's corner. */
    private record Head(String id, double x, double z) {}

    private static GreenhouseFeature feature;
    private static GreenhousePanelFeature panel;
    private static int ticks;
    private static List<Spot> spots = List.of();
    private static int plot = -1; // the greenhouse plot you are in, by row * 5 + column
    private static int cornerX, cornerZ;
    private static int lookedAt = -1; // slot under the crosshair, by z * SIZE + x
    private static String lastClickKey = "";
    private static String lastLog = "";
    private static ItemStack icon;

    private GreenhouseClient() {}

    public static void register(GreenhouseFeature f, GreenhousePanelFeature p) {
        feature = f;
        panel = p;
        Profiles.store(DATA::flush, () -> DATA.load(Profiles.file("skyhub_greenhouse.json")));
        ClientTickEvents.END_CLIENT_TICK.register(GreenhouseClient::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> DATA.flush());
        WorldRender.register(frame -> draw(frame.occluded())); // never through walls
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (screen instanceof AbstractContainerScreen<?> menu
                    && Text.strip(menu.getTitle().getString()).equalsIgnoreCase("Crop Diagnostics")) {
                String key = lastClickKey;
                int[] age = {0};
                ScreenEvents.afterTick(menu).register(s -> { if (++age[0] % 5 == 0) readMenu(menu, key); });
            }
        });
        HudManager.register(new HudWidget("Greenhouse Plan", f.x, f.y, f.scale,
                () -> feature.isEnabled() && feature.guide.get() && feature.guideList.get() && plot >= 0 && !spots.isEmpty(),
                GreenhouseClient::guidePanel).where(HudWidget.Where.GARDEN).when(HudWidget.When.ALWAYS));
        HudManager.register(new HudWidget("Greenhouse", p.x, p.y, p.scale,
                () -> panel.isEnabled() && (plot >= 0 || DATA.clock().next > 0) && (panel.everywhere.get() ? ItemSearchClient.onSkyBlock() : SkyBlockLocation.is("Garden")),
                GreenhouseClient::clockPanel).where(HudWidget.Where.GARDEN, HudWidget.Where.ANYWHERE).when(HudWidget.When.ALWAYS));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("lodestone").then(ClientCommands.literal("greenhouse").executes(ctx -> {
                    Minecraft.getInstance().schedule(GreenhouseClient::openScreen);
                    return 1;
                }).then(ClientCommands.literal("here").executes(ctx -> {
                    markHere();
                    return 1;
                })))));
    }

    public static GreenhouseFeature feature() { return feature; }

    public static void openScreen() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new GreenhouseScreen(mc.gui.screen()));
    }

    public static void forgetPlants() {
        DATA.readings().clear();
        DATA.changed();
    }

    /** For when the plan doesn't show by itself: marks the plot you stand on as a greenhouse, or takes that back. */
    private static void markHere() {
        Minecraft mc = Minecraft.getInstance();
        int here = mc.player == null || !onGarden() ? -1 : plotAt(mc.player.getX(), mc.player.getZ());
        if (here < 0) {
            Chat.say("Stand in your greenhouse on the Garden first.");
            return;
        }
        boolean added = DATA.plots().add(here);
        if (!added) DATA.plots().remove(here);
        DATA.changed();
        Chat.say(added ? "This plot is now treated as a greenhouse." : "This plot is no longer treated as a greenhouse.");
    }

    private static boolean onGarden() {
        return SkyBlockLocation.is("Garden") || FabricLoader.getInstance().isDevelopmentEnvironment();
    }

    // ------------------------------------------------------------ the world

    private static int plotAt(double x, double z) {
        int col = Math.floorDiv((int) Math.floor(x) + GARDEN, PLOT), row = Math.floorDiv((int) Math.floor(z) + GARDEN, PLOT);
        return col < 0 || row < 0 || col > 4 || row > 4 ? -1 : row * 5 + col;
    }

    private static void tick(Minecraft mc) {
        ticks++;
        if (mc.player == null || mc.level == null) {
            plot = -1;
            spots = List.of();
            if (ticks % 100 == 0) DATA.flush();
            return;
        }
        if (mc.gui.screen() == null) lookedAt = look(mc);
        if (ticks % 20 == 0) clockTick();
        if (ticks % 100 == 0) DATA.flush();
        if (ticks % 10 != 0) return;
        plot = -1;
        if (!onGarden() || !feature.isEnabled() && !panel.isEnabled()) {
            spots = List.of();
            return;
        }
        int here = plotAt(mc.player.getX(), mc.player.getZ());
        if (here >= 0 && !DATA.plots().contains(here) && ticks % 40 == 0) findCarpenter(mc, here);
        if (here < 0 || !DATA.plots().contains(here)) {
            spots = List.of();
            return;
        }
        plot = here;
        cornerX = here % 5 * PLOT - GARDEN + EDGE;
        cornerZ = here / 5 * PLOT - GARDEN + EDGE;
        scan(mc);
    }

    /** Only a plot with a greenhouse has the Carpenter on it. */
    private static void findCarpenter(Minecraft mc, int here) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == mc.player || plotAt(e.getX(), e.getZ()) != here) continue;
            if (e.getCustomName() == null || !Text.strip(e.getCustomName().getString()).equals("Carpenter")) continue;
            DATA.plots().add(here);
            DATA.changed();
            if (feature.debug.get()) LOGGER.info("[greenhouse] found a greenhouse on plot {}", here);
            return;
        }
    }

    private static void scan(Minecraft mc) {
        if (!mc.level.isLoaded(new BlockPos(cornerX, SOIL_Y, cornerZ))
                || !mc.level.isLoaded(new BlockPos(cornerX + 9, SOIL_Y, cornerZ + 9))) {
            spots = List.of();
            return;
        }
        List<Head> heads = new ArrayList<>(), unknown = new ArrayList<>();
        AABB box = new AABB(cornerX - 0.5, SOIL_Y - 3, cornerZ - 0.5, cornerX + 10.5, SOIL_Y + 8, cornerZ + 10.5);
        TreeMap<String, Integer> names = new TreeMap<>();
        for (Entity e : mc.level.getEntities(mc.player, box)) {
            if (!(e instanceof ArmorStand) && !(e instanceof Display)) continue;
            double x = e.getX() - cornerX, z = e.getZ() - cornerZ;
            boolean known = false;
            for (String name : names(e)) {
                names.merge(name, 1, Integer::sum);
                String id = PlantNames.fromName(name);
                if (id != null) {
                    heads.add(new Head(id, x, z));
                    known = true;
                }
            }
            if (!known) unknown.add(new Head("", x, z));
        }
        List<Spot> out = new ArrayList<>();
        for (Layout.Piece p : DATA.current().pieces) out.add(compare(mc, p, heads, unknown));
        spots = List.copyOf(out);
        forgetHarvested(mc, heads, unknown);
        if (feature.debug.get()) log(mc, names);
    }

    /** Every name a plant's stand can carry: its own, its items' and, for displays, the shown item's. */
    private static List<String> names(Entity e) {
        List<String> out = new ArrayList<>();
        if (e.getCustomName() != null) out.add(Text.strip(e.getCustomName().getString()));
        List<ItemStack> items = new ArrayList<>();
        if (e instanceof ArmorStand a) {
            for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) items.add(a.getItemBySlot(s));
        } else if (e instanceof Display.ItemDisplay d) items.add(d.getSlot(0).get());
        for (ItemStack i : items) if (i != null && !i.isEmpty()) out.add(Text.name(i));
        return out;
    }

    private static String block(Minecraft mc, int x, int y, int z) {
        BlockState s = mc.level.getBlockState(new BlockPos(cornerX + x, y, cornerZ + z));
        return s.isAir() ? "" : BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
    }

    private static boolean over(Head h, Layout.Piece p) {
        double s = p.plant().size();
        return h.x() >= p.x && h.x() < p.x + s && h.z() >= p.z && h.z() < p.z + s;
    }

    private static Spot compare(Minecraft mc, Layout.Piece p, List<Head> heads, List<Head> unknown) {
        Plant plant = p.plant();
        List<String> here = new ArrayList<>();
        boolean something = false, ground = true;
        for (Head h : heads) if (over(h, p)) here.add(h.id());
        for (Head h : unknown) something |= over(h, p);
        for (int dz = 0; dz < plant.size(); dz++) {
            for (int dx = 0; dx < plant.size(); dx++) {
                String b = block(mc, p.x + dx, SOIL_Y + 1, p.z + dz), id = PlantNames.fromBlock(b);
                // the block under a head only fills it out, a wild rose has wheat for example
                if (id != null && here.isEmpty()) here.add(id);
                something |= !b.isEmpty();
                ground &= PlantNames.groundOk(plant, block(mc, p.x + dx, SOIL_Y, p.z + dz));
            }
        }
        if (here.contains(p.id)) return new Spot(p, p.grows ? State.GROWN : State.DONE, "");
        if (!here.isEmpty()) return new Spot(p, State.WRONG, here.get(0));
        // something this mod can't name: better to say nothing than to call it wrong
        if (something) return new Spot(p, p.grows ? State.FREE : State.DONE, "");
        if (!ground) return new Spot(p, State.GROUND, "");
        return new Spot(p, p.grows ? State.FREE : State.MISSING, "");
    }

    /** A checked plant that is gone was harvested or dug up. */
    private static void forgetHarvested(Minecraft mc, List<Head> heads, List<Head> unknown) {
        String here = plot + ":";
        boolean gone = DATA.readings().keySet().removeIf(key -> {
            if (!key.startsWith(here)) return false;
            int c = Integer.parseInt(key.substring(here.length()));
            int x = c % Layout.SIZE, z = c / Layout.SIZE;
            if (!block(mc, x, SOIL_Y + 1, z).isEmpty()) return false;
            // a big plant's stand can be a slot or so away from the slot that was clicked
            for (List<Head> l : List.of(heads, unknown)) for (Head h : l) {
                if (Math.abs(h.x() - x - 0.5) < 2.1 && Math.abs(h.z() - z - 0.5) < 2.1) return false;
            }
            return true;
        });
        if (gone) DATA.changed();
    }

    private static void log(Minecraft mc, Map<String, Integer> names) {
        StringBuilder s = new StringBuilder("plot " + plot + " heads " + names + " slots");
        for (int z = 0; z < Layout.SIZE; z++) {
            s.append(" |");
            for (int x = 0; x < Layout.SIZE; x++) s.append(' ').append(block(mc, x, SOIL_Y, z)).append('/').append(block(mc, x, SOIL_Y + 1, z));
        }
        if (s.toString().equals(lastLog)) return;
        lastLog = s.toString();
        LOGGER.info("[greenhouse] {}", lastLog);
    }

    /** The slot under the crosshair. Also remembers it for the menu that a click on it opens. */
    private static int look(Minecraft mc) {
        HitResult hit = mc.hitResult;
        if (hit == null || hit.getType() == HitResult.Type.MISS || !onGarden()) return -1;
        double x = hit.getLocation().x, z = hit.getLocation().z;
        if (hit instanceof BlockHitResult b) {
            x = b.getBlockPos().getX();
            z = b.getBlockPos().getZ();
        } else if (hit instanceof EntityHitResult e) {
            x = e.getEntity().getX();
            z = e.getEntity().getZ();
        }
        int p = plotAt(x, z);
        if (p < 0) return -1;
        int cx = (int) Math.floor(x) - (p % 5 * PLOT - GARDEN + EDGE), cz = (int) Math.floor(z) - (p / 5 * PLOT - GARDEN + EDGE);
        if (!Layout.inside(cx, cz)) return -1;
        lastClickKey = p + ":" + (cz * Layout.SIZE + cx);
        return cz * Layout.SIZE + cx;
    }

    // ------------------------------------------------------------ drawing in the world

    private static void draw(WorldRender.Frame f) {
        if (plot < 0 || !feature.isEnabled() || !feature.guide.get()) return;
        int alpha = (int) Math.round(feature.alpha.get() * 2.55) << 24;
        for (Spot s : spots) {
            Layout.Piece p = s.piece();
            int size = p.plant().size();
            double x = cornerX + p.x, z = cornerZ + p.z, y = SOIL_Y + 1.02;
            switch (s.state()) {
                case MISSING -> {
                    f.box(new AABB(x + 0.06, y, z + 0.06, x + size - 0.06, y + 0.04, z + size - 0.06), BLUE_BOX, 2f);
                    cross(f, p.id, x, y, z, size, alpha | 0xFFFFFF);
                }
                case WRONG -> f.box(new AABB(x + 0.04, y, z + 0.04, x + size - 0.04, y + 0.9 * size, z + size - 0.04), RED_BOX, 3f);
                case GROUND -> f.box(new AABB(x + 0.06, y, z + 0.06, x + size - 0.06, y + 0.04, z + size - 0.06), BROWN_BOX, 3f);
                case FREE -> f.box(new AABB(x + 0.15, y, z + 0.15, x + size - 0.15, y + 0.02, z + size - 0.15), GOLD_BOX, 2f);
                default -> {}
            }
            if (lookedAt < 0 || !p.covers(lookedAt % Layout.SIZE, lookedAt / Layout.SIZE)) continue;
            String say = say(s);
            if (!say.isEmpty()) f.label(say, new Vec3(x + size / 2.0, y + size + 0.35, z + size / 2.0), 1f, 0xFFFFFFFF);
        }
    }

    /** The plant's picture twice, crossed like a flower. */
    private static void cross(WorldRender.Frame f, String id, double x, double y, double z, int size, int argb) {
        Identifier t = picture(id);
        double a = 0.12 * size, b = 0.88 * size, top = y + 0.8 * size;
        f.picture(t, new Vec3(x + a, top, z + a), new Vec3(x + a, y, z + a), new Vec3(x + b, y, z + b), new Vec3(x + b, top, z + b), argb);
        f.picture(t, new Vec3(x + a, top, z + b), new Vec3(x + a, y, z + b), new Vec3(x + b, y, z + a), new Vec3(x + b, top, z + a), argb);
    }

    public static Identifier picture(String id) {
        return Identifier.fromNamespaceAndPath(SkyHubClient.MOD_ID, "textures/gui/greenhouse/" + id + ".png");
    }

    private static String say(Spot s) {
        String name = s.piece().plant().name();
        return switch (s.state()) {
            case MISSING -> "Place " + name;
            case WRONG -> Plants.name(s.found()) + " here, plan says " + (s.piece().grows ? "keep free for " : "") + name;
            case GROUND -> Plant.groundName(s.piece().plant().ground()) + " for " + name;
            case FREE -> "Keep free for " + name;
            default -> "";
        };
    }

    // ------------------------------------------------------------ panels

    private static ItemStack icon() {
        if (icon == null) icon = new ItemStack(Items.FLOWERING_AZALEA);
        return icon;
    }

    private static HudWidget.Content guidePanel(boolean preview) {
        Panel p = new Panel(preview ? "Choconut" : DATA.current().name, LIME, icon());
        if (preview) {
            p.line("Placed", LABEL, "", WHITE, "20 / 28", GOLD);
            p.line("Cocoa Beans", BLUE, "", WHITE, "8 left", WHITE);
            p.line("Growing", LABEL, "", WHITE, "14 / 72", GREEN);
            return p.build();
        }
        int placed = 0, plants = 0, grown = 0, grows = 0, wrong = 0, ground = 0;
        Map<String, Integer> missing = new LinkedHashMap<>();
        for (Spot s : spots) {
            if (s.piece().grows) {
                grows++;
                if (s.state() == State.GROWN) grown++;
            } else {
                plants++;
                if (s.state() == State.DONE) placed++;
                else missing.merge(s.piece().id, 1, Integer::sum);
            }
            if (s.state() == State.WRONG) wrong++;
            if (s.state() == State.GROUND) ground++;
        }
        if (plants > 0) p.line("Placed", LABEL, "", WHITE, placed + " / " + plants, placed == plants ? GREEN : GOLD);
        int rows = 0;
        for (var m : missing.entrySet()) if (rows++ < 8) p.line(Plants.name(m.getKey()), BLUE, "", WHITE, m.getValue() + " left", WHITE);
        if (grows > 0) p.line("Growing", LABEL, "", WHITE, grown + " / " + grows, GREEN);
        if (wrong > 0) p.line("Wrong plant", RED, "", WHITE, String.valueOf(wrong), RED);
        if (ground > 0) p.line("Wrong ground", ORANGE, "", WHITE, String.valueOf(ground), ORANGE);
        return p.build();
    }

    private static HudWidget.Content clockPanel(boolean preview) {
        Panel p = new Panel("Greenhouse", LIME, icon());
        if (preview) {
            p.line("Next growth", LABEL, "", WHITE, "1h 12m", GOLD);
            p.line("Ready", LABEL, "", WHITE, "3 of 9", GREEN);
            p.line("Next ready", LABEL, "Choconut", WHITE, "3h 5m", AQUA);
            p.line("Needs water", LABEL, "Coalroot", WHITE, "42m", BLUE);
            return p.build();
        }
        long now = System.currentTimeMillis();
        if (DATA.clock().known(now)) p.line("Next growth", LABEL, "", WHITE, time(DATA.clock().next - now), GOLD);
        else p.note(DATA.clock().over ? "Grown since your last check" : "Check a plant with the", DATA.clock().over ? GOLD : LABEL)
                .note(DATA.clock().over ? "Check a plant for the next time" : "Plant Diagnostics Tool", LABEL);
        int ready = 0, dead = 0;
        String soonest = null, driest = null;
        long soon = Long.MAX_VALUE, dry = Long.MAX_VALUE;
        for (GreenhouseData.Reading r : DATA.readings().values()) {
            if (r.status.equalsIgnoreCase("DEAD")) dead++;
            else if (r.ready()) ready++;
            else {
                long at = DATA.clock().after(r.stages - r.stage);
                if (at > now && at < soon) {
                    soon = at;
                    soonest = r.name;
                }
                if (r.dryAt > 0 && r.dryAt < dry) {
                    dry = r.dryAt;
                    driest = r.name;
                }
            }
        }
        if (!DATA.readings().isEmpty()) p.line("Ready", LABEL, "", WHITE, ready + " of " + DATA.readings().size(), ready > 0 ? GREEN : WHITE);
        if (soonest != null) p.line("Next ready", LABEL, soonest, WHITE, time(soon - now), AQUA);
        if (driest != null) p.line("Needs water", LABEL, driest, WHITE, dry <= now ? "now" : time(dry - now), dry - now < 1_800_000 ? RED : BLUE);
        if (dead > 0) p.line("Dead", LABEL, "", WHITE, String.valueOf(dead), RED);
        return p.build();
    }

    private static String time(long ms) {
        long min = Math.max(0, ms) / 60_000;
        return min >= 60 ? min / 60 + "h " + min % 60 + "m" : min > 0 ? min + "m" : Math.max(0, ms) / 1000 + "s";
    }

    // ------------------------------------------------------------ growth clock

    private static void clockTick() {
        long now = System.currentTimeMillis();
        long before = DATA.clock().next;
        int cycles = DATA.advance(now);
        if (!panel.isEnabled() || !ItemSearchClient.onSkyBlock()) return;
        // only for a cycle that ended just now, not for the ones while you were away
        if (cycles > 0 && panel.growthAlert.get() && now - before < 60_000) Alerts.show("Your greenhouse grew!", LIME, panel.sound.get());
        List<String> ready = new ArrayList<>(), dry = new ArrayList<>();
        long early = Math.round(panel.waterMinutes.get()) * 60_000;
        for (GreenhouseData.Reading r : DATA.readings().values()) {
            if (r.ready() && !r.toldReady) {
                r.toldReady = true;
                DATA.changed();
                if (now - r.readAt > 5_000) ready.add(r.name); // you just saw it if it was read now
            } else if (!r.ready() && r.dryAt > 0 && now >= r.dryAt - early && !r.toldDry) {
                r.toldDry = true;
                DATA.changed();
                dry.add(r.name);
            }
        }
        if (!ready.isEmpty() && panel.readyAlert.get()) Alerts.show("Ready in the greenhouse: " + list(ready), GREEN, panel.sound.get());
        if (!dry.isEmpty() && panel.waterAlert.get()) Alerts.show("Greenhouse needs water: " + list(dry), BLUE, panel.sound.get());
    }

    private static String list(List<String> names) {
        List<String> once = names.stream().distinct().toList();
        return once.size() <= 3 ? String.join(", ", once) : once.get(0) + ", " + once.get(1) + " and " + (once.size() - 2) + " more";
    }

    private static void readMenu(AbstractContainerScreen<?> menu, String key) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !panel.isEnabled() && !feature.debug.get()) return;
        String plant = "";
        List<String> lore = new ArrayList<>();
        for (Slot s : menu.getMenu().slots) {
            if (s.container == mc.player.getInventory() || s.getItem().isEmpty()) continue;
            if (s.index == 4) plant = Text.name(s.getItem());
            lore.add(Text.name(s.getItem()));
            for (String l : Text.lore(s.getItem())) lore.add(Text.strip(l));
        }
        if (feature.debug.get()) {
            String log = "menu " + key + " '" + plant + "' " + String.join(" | ", lore);
            // the times in it count down, so they don't make it new
            if (!log.replaceAll("\\d+[hms]", "").equals(lastLog)) {
                lastLog = log.replaceAll("\\d+[hms]", "");
                LOGGER.info("[greenhouse] {}", log);
            }
        }
        long now = System.currentTimeMillis();
        Diagnostics.Result r = Diagnostics.parse(plant, lore, now);
        if (r == null) return;
        if (r.next() > 0) DATA.clock().read(r.next(), now);
        String id = PlantNames.fromName(plant);
        Plant known = id == null ? null : Plants.get(id);
        GreenhouseData.Reading reading = r.reading();
        // some can be harvested before their last stage
        if (known != null && known.stages() > 0 && reading.stages > known.stages()) reading.stages = known.stages();
        if (!key.isEmpty() && !reading.status.equalsIgnoreCase("Uncollectable")) {
            GreenhouseData.Reading old = DATA.readings().put(key, reading);
            reading.toldReady = reading.ready();
            reading.toldDry = old != null && old.toldDry && Math.abs(old.dryAt - reading.dryAt) < 600_000;
        }
        DATA.changed();
    }
}
