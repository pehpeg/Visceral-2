package com.sway.client;

import com.sway.Sway;
import net.minecraft.block.BlockColored;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MovementInput;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Scripted, recorded camera test (GitHub only). The player walks, strafes, sprints while turning, jumps off a
 * pillar and gets hurt, each scene once with Sway off (vanilla) and once with it on, through a course of coloured
 * pillars so the camera's movement is easy to see. Writes clips.txt (scene name, start and end, ms) and report.txt.
 */
public class AutoTest {

    private static boolean launched;
    private static int tick, phase;
    private static File out;
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<String> CLIPS = new ArrayList<>();
    private static final List<Object[]> STEPS = new ArrayList<>();
    private static final int GY = 4;

    /** what the scripted player is doing this tick */
    static float fwd, str, turnRate;
    static boolean sprint, jump;

    static final class Script extends MovementInput {
        @Override
        public void updatePlayerMoveState() {
            moveForward = fwd;
            moveStrafe = str;
            forwardKeyDown = fwd > 0;
            backKeyDown = fwd < 0;
            leftKeyDown = str > 0;
            rightKeyDown = str < 0;
            this.jump = AutoTest.jump;
            sneak = false;
        }
    }

    static void note(String s) {
        REPORT.add(s);
        Sway.LOG.info("[autotest] " + s);
    }

    private static void at(int t, Runnable r) {
        int i = 0;
        while (i < STEPS.size() && (Integer) STEPS.get(i)[0] <= t) i++;
        STEPS.add(i, new Object[]{t, (Runnable) () -> {
            try {
                r.run();
            } catch (Throwable ex) {
                note("STEP ERROR at " + t + ": " + ex);
                Sway.LOG.error("[autotest]", ex);
            }
        }});
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getMinecraft();
        mc.gameSettings.pauseOnLostFocus = false;
        if (!launched) {
            if (mc.currentScreen instanceof GuiMainMenu) {
                launched = true;
                out = new File(mc.gameDir, "sway-test");
                out.mkdirs();
                mc.gameSettings.renderDistanceChunks = 6;
                mc.gameSettings.viewBobbing = true;
                mc.gameSettings.fovSetting = 80;
                mc.getSaveLoader().deleteWorldDirectory("stest");
                WorldSettings ws = new WorldSettings(1L, GameType.SURVIVAL, false, false, WorldType.FLAT);
                ws.enableCommands();
                mc.launchIntegratedServer("stest", "stest", ws);
            }
            return;
        }
        if (mc.world == null || mc.player == null || mc.getIntegratedServer() == null) return;
        if (mc.currentScreen != null) mc.displayGuiScreen(null);
        if (!(mc.player.movementInput instanceof Script)) mc.player.movementInput = new Script();
        tick++;
        if (phase == 0 && tick > 80) {
            phase = 1;
            plan();
        }
        while (!STEPS.isEmpty() && (Integer) STEPS.get(0)[0] <= tick) ((Runnable) STEPS.remove(0)[1]).run();
        if (phase == 1) {
            mc.player.rotationYaw += turnRate / 20f;
            if (sprint && fwd > 0) mc.player.setSprinting(true);
        }
    }

    private static void server(java.util.function.Consumer<MinecraftServer> job) {
        MinecraftServer s = Minecraft.getMinecraft().getIntegratedServer();
        s.addScheduledTask(() -> job.accept(s));
    }

    private static void place(double x, double y, double z, float yaw) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.player.setPositionAndRotation(x, y, z, yaw, 8);
        mc.player.motionX = mc.player.motionY = mc.player.motionZ = 0;
        server(s -> {
            EntityPlayerMP p = s.getPlayerList().getPlayers().get(0);
            p.connection.setPlayerLocation(x, y, z, yaw, 8);
            p.setHealth(20);
            p.getFoodStats().setFoodLevel(20);
        });
    }

    private static void idle() {
        fwd = str = turnRate = 0;
        sprint = jump = false;
    }

    private static void plan() {
        Minecraft mc = Minecraft.getMinecraft();
        server(s -> {
            WorldServer w = s.getWorld(0);
            w.getGameRules().setOrCreateGameRule("doDaylightCycle", "false");
            w.getGameRules().setOrCreateGameRule("doMobSpawning", "false");
            w.setWorldTime(6000);
            // a course: coloured pillars both sides of every lane, so camera movement is easy to see
            EnumDyeColor[] cols = {EnumDyeColor.RED, EnumDyeColor.YELLOW, EnumDyeColor.LIGHT_BLUE, EnumDyeColor.WHITE};
            for (int lane = 0; lane < 5; lane++) {
                int lx = lane * 24;
                for (int z = 4, n = 0; z <= 44; z += 4, n++) {
                    for (int side = -1; side <= 1; side += 2) {
                        int h = 2 + (n % 3);
                        for (int y = 0; y < h; y++)
                            w.setBlockState(new BlockPos(lx + side * 3, GY + y, z), Blocks.WOOL.getDefaultState().withProperty(BlockColored.COLOR, cols[(n + (side > 0 ? 1 : 0)) % 4]));
                    }
                }
            }
            // the landing lane: a 6-high pillar to walk off
            for (int y = 0; y < 6; y++) w.setBlockState(new BlockPos(72, GY + y, 0), Blocks.STONE.getDefaultState());
            EntityPlayerMP p = s.getPlayerList().getPlayers().get(0);
            p.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        });
        int t = 40;
        // each scene twice: vanilla first, then Sway, same moves
        for (boolean sway : new boolean[]{false, true}) {
            String tag = sway ? "sway" : "vanilla";
            final boolean off = !sway;
            // walk forward, then stop
            t = scene("walk_" + tag, t, off, 0.5, 0, 140, tt -> {
                fwd = tt < 90 ? 1 : 0;
            });
            // strafe right, then left
            t = scene("strafe_" + tag, t, off, 24.5, 0, 140, tt -> {
                str = tt < 60 ? -1 : tt < 120 ? 1 : 0;
                fwd = 0;
            });
            // sprint while turning one way, then the other
            t = scene("sprint_turn_" + tag, t, off, 48.5, 0, 140, tt -> {
                fwd = tt < 120 ? 1 : 0;
                sprint = tt < 120;
                turnRate = tt < 20 ? 0 : tt < 60 ? 110 : tt < 100 ? -110 : 0;
            });
            // walk off a 6-block pillar and land
            t = scene("landing_" + tag, t, off, 72.5, GY + 6 - 0.0, 120, tt -> {
                fwd = tt < 14 ? 1 : 0;
            }, 0.0);
            // get hurt twice while standing
            t = scene("damage_" + tag, t, off, 96.5, 0, 110, tt -> {
                if (tt == 20 || tt == 65) server(s -> s.getPlayerList().getPlayers().get(0).attackEntityFrom(DamageSource.GENERIC, 2f));
            });
        }
        at(t + 20, AutoTest::finish);
        at(t + 60, () -> mc.shutdown());
    }

    interface Moves {
        void at(int tt);
    }

    private static int scene(String name, int t0, boolean off, double x, double zOrY, int len, Moves m) {
        return scene(name, t0, off, x, GY, len, m, zOrY);
    }

    /** sets up at t0, starts moving 30 ticks later for len ticks; returns the next free tick */
    private static int scene(String name, int t0, boolean off, double x, double y, int len, Moves m, double z) {
        final long[] start = new long[1];
        at(t0, () -> {
            idle();
            Cam.forceOff = off;
            place(x, y, z + 0.5, 0);
        });
        at(t0 + 30, () -> {
            start[0] = System.currentTimeMillis();
            note("scene " + name + (off ? " (mod off)" : " (mod on)"));
        });
        for (int i = 0; i < len; i++) {
            final int tt = i;
            at(t0 + 30 + i, () -> m.at(tt));
        }
        at(t0 + 30 + len, () -> {
            idle();
            CLIPS.add(name + "," + start[0] + "," + System.currentTimeMillis());
        });
        return t0 + 30 + len + 10;
    }

    private static void finish() {
        try (FileWriter w = new FileWriter(new File(out, "clips.txt"))) {
            for (String c : CLIPS) w.write(c + "\n");
        } catch (Exception ex) {
            Sway.LOG.error("[autotest]", ex);
        }
        try (FileWriter w = new FileWriter(new File(out, "report.txt"))) {
            for (String r : REPORT) w.write(r + "\n");
        } catch (Exception ex) {
            Sway.LOG.error("[autotest]", ex);
        }
    }
}
