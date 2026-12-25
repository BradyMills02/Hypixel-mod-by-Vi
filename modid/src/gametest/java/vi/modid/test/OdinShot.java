package vi.modid.test;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import vi.modid.core.*;
import vi.modid.dungeons.*;
import java.util.*;
public class OdinShot implements FabricClientGameTest {
    static Object get(Class<?> k, String f) { try { var x = k.getDeclaredField(f); x.setAccessible(true); return x.get(null); } catch (Exception e) { throw new RuntimeException(e); } }
    static void map(String m) { try { var x = vi.modid.lodestone.HypixelLocation.class.getDeclaredMethod("setMap", String.class); x.setAccessible(true); x.invoke(null, m); } catch (Exception e) { throw new RuntimeException(e); } }
    static String wp(int x, int y, int z, String color, boolean fill, String box, String title) { return "{\"blockPos\":{\"x\":"+x+",\"y\":"+y+",\"z\":"+z+"},\"color\":\""+color+"\",\"filled\":"+fill+",\"depth\":false,\"aabb\":"+box+",\"title\":\""+title+"\"}"; }
    static String sec(int x, int y, int z, String title) { return wp(x, y, z, "#76FF55FF", false, FULL, title).replace("\"title\"", "\"type\":\"SECRET\",\"title\""); }
    static String left(String... all) { var r = DungeonRooms.current(); StringBuilder b = new StringBuilder(); for (var x : Features.DUNGEON_WAYPOINTS.in(r.name())) if (x.secret() && !vi.modid.client.SecretsTaken.taken(r.name(), x)) b.append(x.title()).append(','); return b.toString(); }
    static void is(String want, String m) { check(left().equals(want), m + " left=" + left()); }
    static void click(net.minecraft.client.Minecraft mc, int x, int y, int z) { var p = new net.minecraft.core.BlockPos(x, y, z); mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(p), net.minecraft.core.Direction.UP, p, false)); }
    static void bat(net.minecraft.client.Minecraft mc, double x, double y, double z, float vol) { mc.getConnection().handleSoundEvent(new net.minecraft.network.protocol.game.ClientboundSoundPacket(net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(net.minecraft.sounds.SoundEvents.BAT_DEATH), net.minecraft.sounds.SoundSource.HOSTILE, x, y, z, vol, 1f, 0L)); }
    static void chat(String m) { try { var x = DungeonRun.class.getDeclaredMethod("chat", String.class); x.setAccessible(true); x.invoke(null, m); } catch (Exception e) { throw new RuntimeException(e); } }
    static final String FULL = "{\"minX\":0,\"minY\":0,\"minZ\":0,\"maxX\":1,\"maxY\":1,\"maxZ\":1}", THIN = "{\"minX\":0,\"minY\":0,\"minZ\":0.4,\"maxX\":1,\"maxY\":1,\"maxZ\":0.6}";
    static void check(boolean b, String m) { System.out.println("ODINCHECK " + (b ? "ok " : "FAIL ") + m + " " + DungeonRooms.current()); }
    @SuppressWarnings("unchecked") static void name(int cell, String name, String shape) {
        int core = ((int[]) get(DungeonRooms.class, "logged"))[cell];
        System.out.println("ODINCHECK core " + cell + " " + core);
        ((Map<Integer, DungeonRooms.Info>) get(DungeonRooms.class, "byCore")).put(core, new DungeonRooms.Info(name, shape, new int[]{core}));
    }
    @Override public void runTest(ClientGameTestContext c) {
        try (var w = c.worldBuilder().create()) {
            var s = w.getServer();
            c.runOnClient(mc -> { mc.options.guiScale().set(2); mc.options.fov().set(80); });
            s.runCommand("gamemode creative @a");
            s.runCommand("time set noon");
            s.runCommand("tp @a -121 71 -115 180 15");
            c.waitTicks(60);
            // one cell room at cell 2,2 (centre -121,-121), turned WEST: own corner at -106,-136
            s.runCommand("fill -137 69 -137 -106 69 -106 stone_bricks");
            s.runCommand("fill -137 70 -137 -106 89 -106 air");
            s.runCommand("fill -137 70 -137 -106 80 -137 polished_andesite");
            s.runCommand("setblock -121 90 -121 stone"); s.runCommand("setblock -106 90 -136 blue_terracotta");
            // room 9,70,15 -> world -121,70,-127 etc: x = -106 - z, z = -136 + x
            s.runCommand("setblock -121 70 -127 chest[facing=south]");
            s.runCommand("setblock -118 71 -127 gold_block"); s.runCommand("fill -120 70 -128 -116 73 -128 stone"); s.runCommand("setblock -118 71 -129 diamond_block"); s.runCommand("tp @a -118.5 71 -118 180 8");
            // L room missing its top left cell: cells 1,3 0,4 1,4, so EAST with its own corner at cell 0,4 (-200,-42)
            for (int[] k : new int[][]{{1, 3}, {0, 4}, {1, 4}}) s.runCommand("setblock " + RoomShape.center(k[0]) + " 95 " + RoomShape.center(k[1]) + " emerald_block");
            c.waitTicks(40);
            c.runOnClient(mc -> { Features.DUNGEON_DEBUG.debug.set(true); Features.DUNGEON_WAYPOINTS.setEnabled(true);
                check(DungeonRooms.current() == null, "nothing outside dungeons"); map("Dungeon"); });
            c.waitTicks(15);
            c.runOnClient(mc -> { check(DungeonRooms.current() == null, "unknown room"); name(14, "Test One", "1x1"); name(19, "Test L", "L");
                mc.keyboardHandler.setClipboard("{\"Test One\":[" + wp(9, 70, 15, "#76FF55FF", false, FULL, "s1") + "," + wp(9, 71, 12, "#F600FFFF", true, FULL, "t1") + ","
                    + wp(7, 71, 12, "#FE3C3CFF", false, FULL, "HIDDEN BEHIND WALL") + "," + wp(9, 70, 18, "#FE3C3CFF", false, THIN, "thin, east-west flat") + "," + wp(6, 72, 19, "#FFFFFF00", false, FULL, "only a name")
                    + ","+sec(17,70,13,"c1")+","+sec(17,70,11,"c2")+","+sec(17,70,9,"lever")+","+sec(19,70,17,"item")+","+sec(5,72,15,"bat (hyp)")+"],\"Test L\":[" + wp(5, 70, 7, "#76FF55FF", false, FULL, "L spot") + "],\"No Such Room\":[" + wp(1, 1, 1, "#76FF55FF", false, FULL, "") + "]}");
                mc.player.connection.sendCommand("vidwp import"); });
            c.waitTicks(20);
            c.runOnClient(mc -> { check(DungeonRooms.current() != null && DungeonRooms.current().placement().equals(new RoomShape.Placement(RoomShape.Turn.WEST, -106, -136)), "one cell room"); });
            c.takeScreenshot("odin-room");
            s.runCommand("setblock -119 70 -119 chest"); s.runCommand("setblock -117 70 -119 chest"); s.runCommand("setblock -115 70 -119 lever[face=floor]");
            s.runCommand("summon item -122.5 70 -116.5 {Item:{id:\"minecraft:stick\"},PickupDelay:32767,Motion:[0.0,0.0,0.0]}");
            c.waitTicks(10); c.takeScreenshot("odin-secrets-before");
            c.runOnClient(mc -> { is("c1,c2,lever,item,bat (hyp),", "all there"); click(mc, -119, 70, -119); is("c2,lever,item,bat (hyp),", "chest clicked"); });
            c.waitTicks(10); c.setScreen(() -> null);
            c.runOnClient(mc -> { is("c2,lever,item,bat (hyp),", "still taken"); chat("That chest is locked!"); is("c1,c2,lever,item,bat (hyp),", "locked, back"); });
            c.waitTicks(30);
            c.runOnClient(mc -> { click(mc, -115, 70, -119); is("c1,c2,item,bat (hyp),", "lever");
                bat(mc, -121, 74, -128, 1f); is("c1,c2,item,bat (hyp),", "loud bat ignored"); bat(mc, -118, 74, -128, .1f); is("c1,c2,item,", "bat"); });
            s.runCommand("kill @e[type=item]"); c.waitTicks(10);
            c.runOnClient(mc -> { is("c1,c2,", "item"); mc.level.blockEvent(new net.minecraft.core.BlockPos(-117, 70, -119), net.minecraft.world.level.block.Blocks.CHEST, 1, 1); });
            c.waitTicks(20); c.runOnClient(mc -> is("c1,", "someone else's chest")); c.takeScreenshot("odin-secrets-after");
            c.runOnClient(mc -> { DungeonRun.bossEntry = 1; }); c.waitTicks(10);
            c.runOnClient(mc -> { check(DungeonRooms.current() == null, "nothing in boss"); DungeonRun.bossEntry = 0; });
            s.runCommand("fill -195 69 -62 -170 69 -36 stone_bricks"); s.runCommand("fill -195 70 -62 -170 78 -36 air");
            // room 5,70,7 -> x = -200 + 7, z = -42 - 5
            s.runCommand("setblock -193 70 -47 chest"); s.runCommand("tp @a -186 71 -47 90 20");
            c.waitTicks(60);
            c.runOnClient(mc -> check(DungeonRooms.current() != null && DungeonRooms.current().placement().equals(new RoomShape.Placement(RoomShape.Turn.EAST, -200, -42)), "L room"));
            c.takeScreenshot("odin-L");
            c.runOnClient(mc -> { map("Hub"); }); c.waitTicks(10);
            c.runOnClient(mc -> { check(DungeonRooms.current() == null, "gone outside dungeons"); mc.setScreenAndShow(new vi.modid.client.gui.SkyHubScreen()); });
        }
    }
}
