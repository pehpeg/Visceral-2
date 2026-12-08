package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.opengl.GL11;

import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;

/** Scripted in-game test (GitHub only): scenes with the shaders off and on, the cost of each quality, the menus. */
public class AutoTest {

    private static boolean launched, keepScreen;
    private static int tick, phase;
    private static File out;
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Object[]> STEPS = new ArrayList<>();
    private static final List<String> SHOTS = new ArrayList<>();
    private static BlockPos base;

    static void note(String s) {
        REPORT.add(s);
        Vesper.LOG.info("[autotest] " + s);
    }

    private static void at(int t, Runnable r) {
        int i = 0;
        while (i < STEPS.size() && (Integer) STEPS.get(i)[0] <= t) i++;
        STEPS.add(i, new Object[]{t, (Runnable) () -> {
            try { r.run(); } catch (Throwable ex) { note("STEP ERROR at " + t + ": " + ex); Vesper.LOG.error("[autotest]", ex); }
        }});
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        mc.gameSettings.pauseOnLostFocus = false;
        if (!launched) {
            if (mc.currentScreen instanceof GuiMainMenu) {
                launched = true;
                out = new File(mc.gameDir, "vesper-test");
                out.mkdirs();
                mc.gameSettings.renderDistanceChunks = 8;
                mc.getSaveLoader().deleteWorldDirectory("vtest");
                WorldSettings ws = new WorldSettings(20251207L, GameType.CREATIVE, false, false, WorldType.DEFAULT);
                ws.enableCommands();
                mc.launchIntegratedServer("vtest", "vtest", ws);
            }
            return;
        }
        if (mc.world == null || mc.player == null || mc.getIntegratedServer() == null) return;
        if (mc.currentScreen != null && !keepScreen) mc.displayGuiScreen(null);
        tick++;
        if (phase == 0 && tick > 40) { phase = 1; plan(); }
        while (!STEPS.isEmpty() && (Integer) STEPS.get(0)[0] <= tick) ((Runnable) STEPS.remove(0)[1]).run();
    }

    private static void server(Runnable r) {
        Minecraft.getMinecraft().getIntegratedServer().addScheduledTask(r);
    }

    private static void cmd(String c) {
        server(() -> {
            MinecraftServer s = Minecraft.getMinecraft().getIntegratedServer();
            s.getCommandManager().executeCommand(s, c);
        });
    }

    private static void place(double dx, double dy, double dz, float yaw, float pitch) {
        server(() -> {
            EntityPlayerMP p = Minecraft.getMinecraft().getIntegratedServer().getPlayerList().getPlayers().get(0);
            p.capabilities.isFlying = true;
            p.sendPlayerAbilities();
            p.connection.setPlayerLocation(base.getX() + dx, base.getY() + dy, base.getZ() + dz, yaw, pitch);
        });
        Minecraft.getMinecraft().player.capabilities.isFlying = true;
    }

    private static void plan() {
        Minecraft mc = Minecraft.getMinecraft();
        mc.gameSettings.hideGUI = true;
        note("GL: " + GL11.glGetString(GL11.GL_VERSION) + " | " + GL11.glGetString(GL11.GL_RENDERER));
        note("Relictium (vintagium) loaded: " + Loader.isModLoaded("vintagium") + " | Simplify loaded: " + Loader.isModLoaded("simplify"));
        cmd("gamerule doDaylightCycle false");
        cmd("gamerule doWeatherCycle false");
        cmd("gamerule doMobSpawning false");
        cmd("weather clear 100000");
        // a small set: a stone corner (ambient occlusion), lights for bloom, a pool
        server(() -> {
            WorldServer w = Minecraft.getMinecraft().getIntegratedServer().getWorld(0);
            BlockPos sp = w.getSpawnPoint();
            BlockPos top = w.getHeight(sp);
            base = top;
            for (int x = -2; x <= 14; x++)
                for (int z = -2; z <= 14; z++) {
                    for (int y = -3; y < 0; y++) w.setBlockState(top.add(x, y, z), Blocks.STONE.getDefaultState());
                    w.setBlockState(top.add(x, -1, z), Blocks.GRASS.getDefaultState());
                    for (int y = 0; y < 10; y++) w.setBlockState(top.add(x, y, z), Blocks.AIR.getDefaultState());
                }
            // corner walls
            for (int i = 0; i < 7; i++)
                for (int y = 0; y < 4; y++) {
                    w.setBlockState(top.add(i, y, 0), Blocks.STONEBRICK.getDefaultState());
                    w.setBlockState(top.add(0, y, i), Blocks.STONEBRICK.getDefaultState());
                }
            for (int i = 1; i < 4; i++) w.setBlockState(top.add(i, 0, 2), Blocks.COBBLESTONE.getDefaultState());
            w.setBlockState(top.add(2, 1, 2), Blocks.COBBLESTONE.getDefaultState());
            // lights
            w.setBlockState(top.add(9, 0, 4), Blocks.GLOWSTONE.getDefaultState());
            w.setBlockState(top.add(11, 0, 6), Blocks.TORCH.getDefaultState());
            w.setBlockState(top.add(7, 0, 7), Blocks.TORCH.getDefaultState());
            w.setBlockState(top.add(10, -1, 9), Blocks.LAVA.getDefaultState());
            w.setBlockState(top.add(11, -1, 9), Blocks.LAVA.getDefaultState());
            w.setBlockState(top.add(5, 0, 11), Blocks.SEA_LANTERN.getDefaultState());
            for (int x = 2; x < 5; x++) for (int z = 7; z < 10; z++) w.setBlockState(top.add(x, -1, z), Blocks.WATER.getDefaultState());
        });

        // a roofed room for the moving lights (dark even at noon)
        server(() -> {
            WorldServer w = Minecraft.getMinecraft().getIntegratedServer().getWorld(0);
            BlockPos o = base.add(-2, 0, 16);
            for (int x = 0; x < 11; x++)
                for (int z = 0; z < 11; z++)
                    for (int y = -1; y < 6; y++) {
                        boolean shell = x == 0 || z == 0 || x == 10 || z == 10 || y == -1 || y == 5;
                        w.setBlockState(o.add(x, y, z), shell ? (y == -1 ? Blocks.PLANKS.getDefaultState() : Blocks.STONEBRICK.getDefaultState()) : Blocks.AIR.getDefaultState());
                    }
            w.setBlockState(o.add(3, 0, 7), Blocks.CRAFTING_TABLE.getDefaultState());
            w.setBlockState(o.add(6, 0, 8), Blocks.WOOL.getStateFromMeta(14));
            w.setBlockState(o.add(7, 0, 8), Blocks.WOOL.getStateFromMeta(14));
            w.setBlockState(o.add(7, 1, 8), Blocks.WOOL.getStateFromMeta(14));
        });

        int t = 40;
        // scene: time, where, look
        t = scene(t, "1_morning_sun", 1000, 7, 3, 7, -90, -20);
        t = scene(t, "2_noon_landscape", 6000, 7, 30, 7, 0, 12);
        t = scene(t, "3_noon_corner_ao", 6000, 5, 2.2, 5, 135, 25);
        t = scene(t, "4_sunset", 12100, 7, 6, 7, 90, -6);
        t = scene(t, "5_night_lights", 18000, 8, 3, 1, 10, 30);
        t = scene(t, "6_trees_against_sun", 1500, 7, 11, 7, -90, -4);

        // moving lights in the dark room: torch in hand, a dropped glowstone, a burning zombie
        at(t, () -> {
            cmd("time set 18000");
            place(3, 1.2, 18.5, 0, 22);
            server(() -> {
                EntityPlayerMP p = Minecraft.getMinecraft().getIntegratedServer().getPlayerList().getPlayers().get(0);
                p.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, new net.minecraft.item.ItemStack(Blocks.TORCH));
                WorldServer w = (WorldServer) p.world;
                net.minecraft.entity.item.EntityItem gl = new net.minecraft.entity.item.EntityItem(w, base.getX() + 1.5, base.getY() + 0.2, base.getZ() + 23.5,
                        new net.minecraft.item.ItemStack(Blocks.GLOWSTONE));
                gl.setInfinitePickupDelay();
                w.spawnEntity(gl);
                net.minecraft.entity.monster.EntityZombie z = new net.minecraft.entity.monster.EntityZombie(w);
                z.setPosition(base.getX() + 5.5, base.getY(), base.getZ() + 24.5);
                z.setNoAI(true);
                z.setFire(1000);
                z.setEntityInvulnerable(true);
                w.spawnEntity(z);
            });
        });
        at(t + 60, () -> { VConfig.enabled = false; shot("7_moving_lights_a_off"); });
        at(t + 70, () -> VConfig.enabled = true);
        at(t + 78, () -> { shot("7_moving_lights_b_on"); note("moving lights found: " + Lights.count); 
            float[] v = Post.view;
            note(String.format("modelview translation %.3f %.3f %.3f | rows %.2f %.2f %.2f / %.2f %.2f %.2f / %.2f %.2f %.2f", v[12], v[13], v[14], v[0], v[4], v[8], v[1], v[5], v[9], v[2], v[6], v[10]));
            for (int i = 0; i < Lights.count; i++) note(String.format("light %d at %.2f %.2f %.2f reach %.1f color %.2f %.2f %.2f x%.2f", i,
                    Lights.POS[i * 4], Lights.POS[i * 4 + 1], Lights.POS[i * 4 + 2], Lights.POS[i * 4 + 3], Lights.COL[i * 4], Lights.COL[i * 4 + 1], Lights.COL[i * 4 + 2], Lights.COL[i * 4 + 3]));
        });
        at(t + 84, () -> Post.debugView = 6);
        at(t + 92, () -> shot("debug_6_lights"));
        at(t + 104, () -> Post.debugView = 5);
        at(t + 112, () -> shot("debug_5_bounce"));
        at(t + 124, () -> { Post.debugView = 0;
            server(() -> Minecraft.getMinecraft().getIntegratedServer().getPlayerList().getPlayers().get(0)
                    .setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, net.minecraft.item.ItemStack.EMPTY)); });
        t += 130;

        // the same torch placed, then held: they should light the room the same
        at(t, () -> { cmd("kill @e[type=zombie]"); cmd("kill @e[type=item]"); });
        at(t + 2, () -> {
            place(3.5, 0, 18.5, 0, 22);
            server(() -> {
                EntityPlayerMP p = Minecraft.getMinecraft().getIntegratedServer().getPlayerList().getPlayers().get(0);
                p.capabilities.isFlying = false;
                p.sendPlayerAbilities();
            });
            Minecraft.getMinecraft().player.capabilities.isFlying = false;
        });
        // a torch on a block one step behind the player, at the height a held one is (chest)
        at(t + 4, () -> server(() -> {
            WorldServer w = Minecraft.getMinecraft().getIntegratedServer().getWorld(0);
            w.setBlockState(base.add(3, 0, 17), Blocks.COBBLESTONE.getDefaultState(), 3);
            w.setBlockState(base.add(3, 1, 17), Blocks.TORCH.getDefaultState(), 3);
        }));
        at(t + 6, () -> VConfig.dynamicLights = false);
        at(t + 50, () -> shot("8_torch_placed"));
        at(t + 60, () -> {
            server(() -> {
                Minecraft.getMinecraft().getIntegratedServer().getWorld(0).setBlockState(base.add(3, 1, 17), Blocks.AIR.getDefaultState(), 3);
                Minecraft.getMinecraft().getIntegratedServer().getPlayerList().getPlayers().get(0)
                        .setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, new net.minecraft.item.ItemStack(Blocks.TORCH));
            });
            VConfig.dynamicLights = true;
        });
        at(t + 110, () -> { shot("8_torch_held"); note("held torch: lights " + Lights.count + ", exact (light cube) " + LightVolume.ready()); });
        at(t + 116, () -> server(() -> Minecraft.getMinecraft().getIntegratedServer().getPlayerList().getPlayers().get(0)
                .setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, net.minecraft.item.ItemStack.EMPTY)));
        t += 120;

        // what the effects see, for finding artifacts
        at(t, () -> { cmd("time set 6000"); place(5, 2.2, 5, 135, 25); });
        for (int v = 1; v <= 3; v++) {
            final int view = v;
            at(t + 50 + v * 6, () -> Post.debugView = view);
            at(t + 50 + v * 6 + 4, () -> shot("debug_" + view + "_corner"));
        }
        at(t + 50 + 4 * 6, () -> { cmd("time set 18000"); place(8, 3, 1, 10, 30); });
        for (int v = 1; v <= 3; v++) {
            final int view = v;
            at(t + 100 + v * 6, () -> Post.debugView = view);
            at(t + 100 + v * 6 + 4, () -> shot("debug_" + view + "_floor"));
        }
        at(t + 112, () -> { cmd("time set 1000"); place(7, 3, 7, -90, -20); });
        at(t + 150, () -> Post.debugView = 4);
        at(t + 154, () -> { shot("debug_4_clouds"); note("camera y " + Minecraft.getMinecraft().player.posY + ", cloud height " + Minecraft.getMinecraft().world.provider.getCloudHeight()); });
        at(t + 156, () -> { Post.debugView = 0; cmd("time set 12100"); place(7, 6, 7, 90, -6); });
        at(t + 158 + 40, () -> Post.debugView = 4);
        at(t + 158 + 44, () -> shot("debug_4_clouds_sunset"));
        at(t + 158 + 48, () -> Post.debugView = 0);
        t += 210;

        // cost of each quality, measured in the noon landscape
        at(t, () -> { cmd("time set 6000"); place(7, 30, 7, 0, 12); });
        t += 40;
        for (VConfig.Quality q : VConfig.Quality.values()) {
            final int start = t;
            at(start, () -> { VConfig.quality = q; Post.TIMER.avg = -1; });
            at(start + 60, () -> note("cost " + q + ": " + (Post.TIMER.avg < 0 ? "no timer on this driver" : String.format("%.2f ms/frame", Post.TIMER.avg))
                    + " | status " + Post.status + " | depth " + Gl.name(Post.depthFormat) + (Post.blitDepth ? " blit" : " copy")));
            t += 64;
        }
        at(t, () -> VConfig.quality = VConfig.Quality.MEDIUM);

        // looks
        for (VConfig.Look l : new VConfig.Look[]{VConfig.Look.NATURAL, VConfig.Look.GRIM, VConfig.Look.DARK_FANTASY}) {
            at(t + 4, () -> VConfig.look = l);
            at(t + 8, () -> shot("7_look_" + l.name().toLowerCase()));
            t += 10;
        }

        // F3 line and the pause menu button
        at(t, () -> { mc.gameSettings.hideGUI = false; mc.gameSettings.showDebugInfo = true; });
        at(t + 10, () -> shot("8_f3"));
        at(t + 14, () -> { mc.gameSettings.showDebugInfo = false; keepScreen = true; mc.displayGuiScreen(new GuiIngameMenu()); });
        at(t + 24, () -> shot("9_pause_menu"));
        at(t + 28, () -> {
            java.util.List<net.minecraft.client.gui.GuiButton> bl = mc.currentScreen == null ? java.util.Collections.emptyList()
                    : net.minecraftforge.fml.common.ObfuscationReflectionHelper.getPrivateValue(net.minecraft.client.gui.GuiScreen.class, mc.currentScreen, "buttonList", "field_146292_n");
            boolean found = bl.stream().anyMatch(b -> "Shaders...".equals(b.displayString));
            note("pause menu Shaders button: " + found);
            mc.displayGuiScreen(GuiFactory.screen(mc.currentScreen));
        });
        at(t + 38, () -> { shot("9_settings"); note("settings screen: " + (mc.currentScreen == null ? "none" : mc.currentScreen.getClass().getSimpleName())); });
        at(t + 40, () -> mc.displayGuiScreen(new GuiResolution(null)));
        at(t + 43, () -> { shot("9_resolution"); note("display modes listed: " + Resolution.modes().size() + " " + Resolution.modes().keySet()); });
        at(t + 46, () -> { keepScreen = false; mc.displayGuiScreen(null); });
        at(t + 48, () -> note("resolution button on the pause menu checked with the menu: see 9_pause_menu"));
        at(t + 50, () -> note("frames with effects: " + Post.frames + " | final status: " + Post.status));
        at(t + 52, AutoTest::finish);
    }

    private static int scene(int t, String name, int time, double x, double y, double z, float yaw, float pitch) {
        at(t, () -> { cmd("time set " + time); place(x, y, z, yaw, pitch); });
        at(t + 60, () -> { VConfig.enabled = false; shot(name + "_a_off"); });
        at(t + 72, () -> { VConfig.enabled = true; });
        at(t + 80, () -> shot(name + "_b_on"));
        return t + 92;
    }

    private static void shot(String name) {
        SHOTS.add(name);
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.END || SHOTS.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        for (String n : SHOTS) ScreenShotHelper.saveScreenshot(out, n + ".png", mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
        SHOTS.clear();
    }

    private static void finish() {
        try (FileWriter w = new FileWriter(new File(out, "report.txt"))) {
            for (String s : REPORT) w.write(s + "\n");
        } catch (Exception ex) {
            Vesper.LOG.error("[autotest] report", ex);
        }
        Vesper.LOG.info("[autotest] done");
        Minecraft.getMinecraft().shutdown();
    }
}
