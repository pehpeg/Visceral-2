package com.visceral2.client;

import com.visceral2.V2Config;
import com.visceral2.Visceral2;
import com.visceral2.common.Gore;
import com.visceral2.server.EntityCorpse;
import com.visceral2.server.ServerGore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.entity.RenderLiving;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.registry.EntityEntry;
import net.minecraftforge.fml.common.registry.EntityEntryBuilder;

import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * The scripted in-game test, run on GitHub with no screen: a stone room, then each creature is hit
 * (hit reaction), loses an arm (aimed at it, the real way), is killed with a blow to the head
 * (ragdoll), and its body is hit and harvested. Screenshots and a report come out; the game closes.
 */
public final class AutoTest {
    private AutoTest() {}

    private static final String[] MOBS = {"minecraft:zombie", "minecraft:skeleton", "minecraft:pig", "minecraft:villager",
            "minecraft:spider", "minecraft:creeper", "minecraft:cow", "minecraft:wolf", "visceral2:test_nested",
            "srparasites:sim_human", "srparasites:rupter", "srparasites:pri_longarms", "srparasites:sim_cow", "srparasites:pri_reeker"};

    private static final class Step {
        final int at;
        final Runnable r;
        Step(int at, Runnable r) { this.at = at; this.r = r; }
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int tick, phase, baseY = 4, mobId = -1;
    private static boolean launched, keepScreen;
    private static File out;

    public static void start() {
        MinecraftForge.EVENT_BUS.register(AutoTest.class);
        RenderingRegistry.registerEntityRenderingHandler(TestNested.class, RenderNested::new);
        Visceral2.LOG.info("[autotest] armed");
    }

    @SubscribeEvent
    public static void onRegisterEntities(RegistryEvent.Register<EntityEntry> e) {
        e.getRegistry().register(EntityEntryBuilder.create().entity(TestNested.class)
                .id(new ResourceLocation(Visceral2.MODID, "test_nested"), 900).name("visceral2.test_nested")
                .tracker(64, 3, true).build());
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        mc.gameSettings.pauseOnLostFocus = false;
        try {
            if (!launched) {
                if (mc.currentScreen instanceof GuiMainMenu) {
                    launched = true;
                    out = new File(mc.gameDir, "visceral2-test");
                    out.mkdirs();
                    mc.getSaveLoader().deleteWorldDirectory("v2test");
                    WorldSettings ws = new WorldSettings(1234L, GameType.CREATIVE, false, false, WorldType.FLAT);
                    ws.enableCommands();
                    mc.launchIntegratedServer("v2test", "v2test", ws);
                }
                return;
            }
            if (mc.world == null || mc.player == null || mc.getIntegratedServer() == null) return;
            if (mc.currentScreen != null && !keepScreen) mc.displayGuiScreen(null);
            tick++;
            if (phase == 0 && tick > 60) { phase = 1; plan(mc); }
            while (!STEPS.isEmpty() && STEPS.get(0).at <= tick) STEPS.remove(0).r.run();
        } catch (Throwable t) {
            note("TEST ERROR: " + t);
            Visceral2.LOG.error("[autotest] failed", t);
            finish(mc);
        }
    }

    private static void at(int t, Runnable r) {
        int i = 0;
        while (i < STEPS.size() && STEPS.get(i).at <= t) i++;
        STEPS.add(i, new Step(t, () -> {
            try {
                r.run();
            } catch (Throwable ex) {
                note("STEP ERROR at " + t + ": " + ex);
                Visceral2.LOG.error("[autotest] step failed", ex);
            }
        }));
    }

    private static void server(Runnable r) {
        Minecraft.getMinecraft().getIntegratedServer().addScheduledTask(() -> {
            try {
                r.run();
            } catch (Throwable ex) {
                note("SERVER STEP ERROR: " + ex);
                Visceral2.LOG.error("[autotest] server step failed", ex);
            }
        });
    }

    private static WorldServer sworld() {
        return Minecraft.getMinecraft().getIntegratedServer().getWorld(0);
    }

    private static EntityPlayerMP splayer() {
        return Minecraft.getMinecraft().getIntegratedServer().getPlayerList().getPlayers().get(0);
    }

    private static void plan(Minecraft mc) {
        mc.gameSettings.hideGUI = true;
        mc.gameSettings.chatVisibility = net.minecraft.entity.player.EntityPlayer.EnumChatVisibility.HIDDEN;
        mc.gameSettings.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        V2Config.visuals.screenShake = false;
        int t = tick;
        at(t, () -> server(() -> {
            MinecraftServer s = Minecraft.getMinecraft().getIntegratedServer();
            for (String c : new String[]{"gamerule doMobSpawning false", "gamerule doDaylightCycle false", "time set 6000",
                    "weather clear", "kill @e[type=!player]"}) {
                s.getCommandManager().executeCommand(s, c);
            }
            WorldServer w = sworld();
            for (int x = -4; x <= 4; x++) {
                for (int y = 0; y < 4; y++) w.setBlockState(new BlockPos(x, baseY + y, 6), Blocks.STONE.getDefaultState());
                for (int z = 1; z <= 6; z++) w.setBlockState(new BlockPos(x, baseY + 3, z), Blocks.COBBLESTONE.getDefaultState());
                for (int z = -2; z <= 6; z++) w.setBlockState(new BlockPos(x, baseY - 1, z), Blocks.STONE.getDefaultState());
            }
            for (int z = 0; z <= 6; z++) {
                for (int y = 0; y < 3; y++) {
                    w.setBlockState(new BlockPos(-4, baseY + y, z), Blocks.STONE.getDefaultState());
                    w.setBlockState(new BlockPos(4, baseY + y, z), Blocks.STONE.getDefaultState());
                }
            }
            w.setBlockState(new BlockPos(-3, baseY + 3, 3), Blocks.GLOWSTONE.getDefaultState());
            w.setBlockState(new BlockPos(3, baseY + 3, 3), Blocks.GLOWSTONE.getDefaultState());
            w.setBlockState(new BlockPos(2, baseY, 4), Blocks.STONE_SLAB.getDefaultState());
            EntityPlayerMP p = splayer();
            p.inventory.setInventorySlotContents(0, ItemStack.EMPTY);
            p.inventory.setInventorySlotContents(1, new ItemStack(Items.IRON_SWORD));
            p.inventory.setInventorySlotContents(2, new ItemStack(Items.IRON_AXE));
            p.inventory.currentItem = 1;
            p.connection.setPlayerLocation(0.5, baseY, -0.2, 0f, 8f);
        }));
        t += 40;
        for (int i = 0; i < MOBS.length; i++) {
            final String id = MOBS[i];
            final String tag = String.format("%02d_%s", i + 1, id.substring(id.indexOf(':') + 1));
            final int slot = i % 3 == 2 ? 0 : i % 3 == 1 ? 2 : 1;   // sword, axe, bare hands in turn
            at(t, () -> { spawn(id); hold(slot); });
            at(t + 20, () -> { inspect(tag); shot(tag + "_0_standing"); side(tag + "_0_standing_side"); });
            // a hit to the head: it snaps back
            at(t + 22, () -> aimAt(Gore.HEAD, 0));
            at(t + 25, AutoTest::attack);
            at(t + 27, () -> { side(tag + "_1_hit_head_side"); reaction(tag + " head hit +2"); });
            at(t + 29, () -> { side(tag + "_1_hit_head_side_b"); reaction(tag + " head hit +4"); });
            // a hit to the body: it leans away
            at(t + 40, () -> aimAt(Gore.CORE, 0));
            at(t + 44, AutoTest::attack);
            at(t + 46, () -> { side(tag + "_2_hit_body_side"); reaction(tag + " body hit +2"); });
            // a critical hit on its right arm (or a leg): off it comes
            at(t + 52, () -> heal());
            at(t + 55, () -> aimAt(Gore.LIMB, -1));
            at(t + 57, () -> { EntityLivingBase e = target(); if (e != null) note(tag + " aim: " + Aim.debug(e) + " eye=" + Minecraft.getMinecraft().player.getPositionEyes(1f) + " look=" + Minecraft.getMinecraft().player.getLook(1f)); });
            at(t + 58, AutoTest::critAttack);
            at(t + 60, () -> hurt(0.42f));
            at(t + 62, () -> { shot(tag + "_3_limb"); side(tag + "_3_limb_side"); });
            at(t + 78, () -> { shot(tag + "_3_limb_later"); side(tag + "_3_limb_later_side"); limbReport(tag); });
            // the killing blow to the head
            at(t + 80, () -> heal());
            at(t + 85, () -> aimAt(Gore.HEAD, 0));
            at(t + 88, () -> hurt(100f));
            at(t + 90, () -> shot(tag + "_4_kill"));
            at(t + 100, () -> { shot(tag + "_5_ragdoll"); side(tag + "_5_ragdoll_side"); });
            at(t + 124, AutoTest::snapBodies);
            at(t + 130, () -> { shot(tag + "_6_ragdoll_settled"); side(tag + "_6_ragdoll_settled_side"); bodyReport(tag); note(tag + ": ragdoll jitter over 6 ticks after settling: " + jitter()); });
            at(t + 131, AutoTest::lookAtBody);
            at(t + 134, () -> partReport(tag));
            at(t + 135, AutoTest::lookAtBody);
            at(t + 138, AutoTest::attackBody);
            at(t + 141, () -> shot(tag + "_7_body_hit"));
            at(t + 150, AutoTest::lookAtBody);
            at(t + 152, AutoTest::harvest);
            at(t + 157, () -> shot(tag + "_8_harvested"));
            at(t + 165, () -> lootReport(tag));
            at(t + 168, AutoTest::clear);
            t += 175;
        }
        t = special(t);
        at(t, () -> server(() -> splayer().connection.setPlayerLocation(0.5, baseY + 1, -2.5, 0f, 22f)));
        at(t + 20, () -> shot("99_overview"));
        at(t + 22, () -> server(() -> splayer().connection.setPlayerLocation(-2.5, baseY + 1, 0.5, -35f, 30f)));
        at(t + 40, () -> shot("99_overview_side"));
        at(t + 42, () -> server(() -> splayer().connection.setPlayerLocation(0.5, baseY, 4.2, 0f, 0f)));
        at(t + 60, () -> shot("99_wall"));
        at(t + 62, () -> server(() -> splayer().connection.setPlayerLocation(0.5, baseY + 0.2, 2.2, 180f, 85f)));
        at(t + 80, () -> shot("99_floor"));
        at(t + 82, () -> note(String.format("end: stains=%d droplets=%d gibs=%d bodies=%d", Blood.stains(), Blood.DROPS.size(), gibCount(), ClientGore.BODIES.size())));
        t += 85;
        // debug: boxes in the world, F3 lines and a report about a creature
        at(t, () -> { spawn("minecraft:zombie"); com.visceral2.V2Config.visuals.debug = true; });
        at(t + 2, () -> server(() -> { spawnAt("minecraft:pig", 1.8, 2.6); }));
        at(t + 20, () -> server(() -> { Entity e = sworld().getEntityByID(mobId - 0); }));
        at(t + 25, () -> aimAt(Gore.HEAD, 0));
        at(t + 30, () -> { Minecraft.getMinecraft().gameSettings.showDebugInfo = true; Minecraft.getMinecraft().gameSettings.hideGUI = false; });
        at(t + 34, () -> shot("97_debug"));
        at(t + 36, () -> {
            java.io.File f = Debug.write();
            note("report written: " + (f != null && f.exists()));
            try {
                if (f != null) java.nio.file.Files.copy(f.toPath(), new File(out, "visceral2-report.txt").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception ex) {
                note("report copy failed " + ex);
            }
        });
        at(t + 40, () -> { Minecraft.getMinecraft().gameSettings.showDebugInfo = false; com.visceral2.V2Config.visuals.debug = false; });
        // the pause menu buttons, then Clear gore
        at(t + 42, () -> server(() -> { for (Entity e : new ArrayList<>(sworld().loadedEntityList)) if (e instanceof EntityLiving) ((EntityLiving) e).attackEntityFrom(DamageSource.causePlayerDamage(splayer()), 1000f); }));
        at(t + 70, () -> { keepScreen = true; Minecraft.getMinecraft().displayGuiScreen(new net.minecraft.client.gui.GuiIngameMenu()); });
        at(t + 74, () -> shot("98_pause_menu"));
        at(t + 78, () -> {
            Minecraft m = Minecraft.getMinecraft();
            note("before clear: bodies " + ClientGore.BODIES.size() + ", stains " + Blood.stains() + ", gibs " + gibCount());
            for (net.minecraft.client.gui.GuiButton b : buttons(m.currentScreen)) if ("Clear gore".equals(b.displayString)) click(m.currentScreen, b);
        });
        at(t + 90, () -> { keepScreen = false; Minecraft.getMinecraft().displayGuiScreen(null); Minecraft.getMinecraft().gameSettings.hideGUI = true; });
        at(t + 100, () -> note("after clear: bodies " + ClientGore.BODIES.size() + ", stains " + Blood.stains() + ", gibs " + gibCount()));
        at(t + 104, () -> finish(Minecraft.getMinecraft()));
    }

    private static int special(int t) {
        // a bare-handed (blunt) crushing blow to a zombie's head
        at(t, () -> { spawn("minecraft:zombie"); hold(0); });
        at(t + 20, () -> aimAt(Gore.HEAD, 0));
        at(t + 23, () -> hurt(100f));
        at(t + 25, () -> shot("50_skull_crush"));
        at(t + 45, () -> { shot("50_skull_crush_later"); bodyReport("skull crush"); });
        at(t + 50, AutoTest::clear);
        t += 55;
        // an explosion next to a pig: torso crushed, limbs ripped off
        at(t, () -> spawn("minecraft:pig"));
        at(t + 20, () -> server(() -> sworld().createExplosion(null, 1.6, baseY + 0.3, 2.9, 2.5f, false)));
        at(t + 23, () -> shot("51_explosion"));
        at(t + 45, () -> { shot("51_explosion_later"); bodyReport("explosion"); });
        at(t + 50, AutoTest::clear);
        t += 55;
        // an arrow to the head of a skeleton
        at(t, () -> spawn("minecraft:skeleton"));
        at(t + 17, () -> server(() -> {
            Entity e = sworld().getEntityByID(mobId);
            if (e instanceof EntityLivingBase) ((EntityLivingBase) e).setHealth(2f);
        }));
        at(t + 20, () -> server(() -> {
            WorldServer w = sworld();
            EntityLivingBase z = (EntityLivingBase) w.getEntityByID(mobId);
            net.minecraft.entity.projectile.EntityTippedArrow arrow = new net.minecraft.entity.projectile.EntityTippedArrow(w, splayer());
            arrow.setPosition(0.5, z.posY + z.getEyeHeight(), 0.6);
            arrow.shoot(0, 0, 1, 2.6f, 0f);
            arrow.setDamage(3.0);
            w.spawnEntity(arrow);
        }));
        at(t + 24, () -> shot("52_arrow_headshot"));
        at(t + 45, () -> { shot("52_arrow_later"); bodyReport("arrow"); });
        at(t + 50, AutoTest::clear);
        t += 55;
        // a pile of bodies, kicked about
        at(t, () -> { for (int k = 0; k < 3; k++) { final int kk = k; server(() -> spawnAt("minecraft:zombie", -1.5 + kk * 1.5, 3.0)); } });
        at(t + 15, () -> server(() -> {
            for (Entity e : new ArrayList<>(sworld().loadedEntityList)) {
                if (e instanceof EntityZombie) { ((EntityLivingBase) e).hurtResistantTime = 0; e.attackEntityFrom(DamageSource.causePlayerDamage(splayer()), 1000f); }
            }
        }));
        at(t + 60, () -> shot("53_pile"));
        at(t + 62, () -> server(() -> {
            int n = 0;
            for (Entity e : sworld().loadedEntityList) if (e instanceof EntityCorpse) n++;
            note("pile: bodies on the server " + n);
        }));
        at(t + 64, AutoTest::lookAtBody);
        at(t + 66, AutoTest::attackBody);
        at(t + 68, AutoTest::attackBody);
        at(t + 72, () -> shot("53_pile_kicked"));
        // walking through a body: you pass right through it
        at(t + 80, () -> { server(() -> splayer().connection.setPlayerLocation(0.5, baseY, 1.0, 0f, 30f)); pushStart = centres(); });
        at(t + 85, () -> walk(true));
        at(t + 110, () -> walk(false));
        at(t + 112, () -> note(String.format("walked through: player now at z=%.2f (bodies at z~3); bodies moved by walking: %s", Minecraft.getMinecraft().player.posZ, moved(pushStart, centres()))));
        at(t + 114, () -> shot("54_walked_through"));
        at(t + 120, AutoTest::clear);
        at(t + 121, () -> server(() -> splayer().connection.setPlayerLocation(0.5, baseY, -0.2, 0f, 8f)));
        t += 125;
        // a body's time runs out: it sinks away (short time for the test)
        at(t, () -> { V2Config.gameplay.bodySeconds = 6; spawn("minecraft:cow"); });
        at(t + 15, () -> hurt(100f));
        at(t + 60, () -> shot("55_before_sinking"));
        at(t + 125, () -> shot("55_sinking"));
        at(t + 150, () -> server(() -> {
            int n = 0, items = 0;
            for (Entity e : sworld().loadedEntityList) { if (e instanceof EntityCorpse) n++; if (e instanceof EntityItem) items++; }
            note("timeout: bodies left " + n + ", loot dropped as items " + items);
        }));
        at(t + 152, () -> { V2Config.gameplay.bodySeconds = 90; clear(); });
        t += 160;
        // loot the vanilla way
        at(t, () -> { V2Config.gameplay.harvestBodies = false; spawn("minecraft:cow"); });
        at(t + 15, () -> hurt(100f));
        at(t + 25, () -> server(() -> {
            int items = 0;
            for (Entity e : sworld().loadedEntityList) if (e instanceof EntityItem) items++;
            note("harvest off: loot on the ground right away " + items);
        }));
        at(t + 27, () -> { V2Config.gameplay.harvestBodies = true; clear(); });
        return t + 35;
    }

    // ------------------------------------------------------------------ helpers

    private static void spawn(String id) {
        server(() -> {
            spawnAt(id, 0.5, 2.4);
            splayer().connection.setPlayerLocation(0.5, baseY, -0.2, 0f, 8f);
        });
    }

    private static void spawnAt(String id, double x, double z) {
        WorldServer w = sworld();
        Entity e = EntityList.createEntityByIDFromName(new ResourceLocation(id), w);
        if (e == null) { note(id + ": could not create"); return; }
        e.setLocationAndAngles(x, baseY, z, 180f, 0f);
        if (e instanceof EntityLiving) ((EntityLiving) e).setNoAI(true);
        if (e instanceof EntityLiving && id.contains("zombie")) e.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SHOVEL));
        if (e instanceof EntityLivingBase) {
            ((EntityLivingBase) e).rotationYawHead = 180f;
            ((EntityLivingBase) e).renderYawOffset = 180f;
        }
        w.spawnEntity(e);
        mobId = e.getEntityId();
    }

    private static void hold(int slot) {
        server(() -> splayer().inventory.currentItem = slot);
        Minecraft.getMinecraft().player.inventory.currentItem = slot;
    }

    private static EntityLivingBase target() {
        Entity e = Minecraft.getMinecraft().world.getEntityByID(mobId);
        return e instanceof EntityLivingBase ? (EntityLivingBase) e : null;
    }

    /** Turns you to look at a part of the creature (role, and side for limbs), so your aim is on it. */
    private static void aimAt(int role, int side) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityLivingBase e = target();
        if (e == null) return;
        double tx = e.posX, ty = e.posY + e.height * 0.6, tz = e.posZ;
        Rig.Pose p = Rig.pose(e, 1f);
        if (p != null) {
            Rig.Part best = null;
            for (Rig.Part part : p.rig.parts) {
                if (part.role != role) continue;
                if (role == Gore.LIMB && side != 0 && part.side != side && best != null && best.side == side) continue;
                if (best == null || (role == Gore.LIMB && part.side == side && (best.side != side || part.upper && !best.upper))
                        || (role == Gore.HEAD && part.vol > best.vol)) best = part;
            }
            if (best != null) {
                float[] c = M.apply(p.mats[best.index], best.cx, best.cy, best.cz);
                tx = p.x + c[0]; ty = p.y + c[1]; tz = p.z + c[2];
                if (role == Gore.LIMB) {
                    // the inner edge of the limb, inside the creature's hit box (as a player would aim)
                    tx = tx + (e.posX - tx) * 0.18; tz = tz + (e.posZ - tz) * 0.18;
                }
            }
        }
        look(tx, ty, tz);
    }

    private static void look(double tx, double ty, double tz) {
        Minecraft mc = Minecraft.getMinecraft();
        double dx = tx - mc.player.posX, dz = tz - mc.player.posZ;
        double dy = ty - (mc.player.posY + mc.player.getEyeHeight());
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        mc.player.rotationYaw = mc.player.prevRotationYaw = yaw;
        mc.player.rotationPitch = mc.player.prevRotationPitch = pitch;
        server(() -> splayer().connection.setPlayerLocation(splayer().posX, splayer().posY, splayer().posZ, yaw, pitch));
    }

    private static void attack() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityLivingBase e = target();
        if (e == null) return;
        mc.player.resetCooldown();
        mc.playerController.attackEntity(mc.player, e);
        mc.player.swingArm(EnumHand.MAIN_HAND);
    }

    /** A blow worth `share` of its max health (100 = certain death), dealt by you on the server, aimed where you're looking. */
    private static void hurt(float share) {
        server(() -> {
            Entity e = sworld().getEntityByID(mobId);
            if (!(e instanceof EntityLivingBase)) return;
            EntityLivingBase l = (EntityLivingBase) e;
            l.hurtResistantTime = 0;
            float dmg = share >= 50f ? 1000f : l.getMaxHealth() * share;
            l.attackEntityFrom(DamageSource.causePlayerDamage(splayer()), dmg);
        });
    }

    private static java.util.Map<Ragdoll.Body, double[]> snap = new java.util.IdentityHashMap<>();

    private static void snapBodies() {
        snap.clear();
        for (ClientGore.BodyState bs : ClientGore.BODIES.values()) if (bs.rd != null) for (Ragdoll.Body b : bs.rd.bodies) snap.put(b, b.x.clone());
    }

    private static String jitter() {
        double mx = 0;
        for (java.util.Map.Entry<Ragdoll.Body, double[]> en : snap.entrySet()) {
            double[] a = en.getValue(), b = en.getKey().x;
            mx = Math.max(mx, Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2])));
        }
        return String.format("%.3f blocks (largest part movement)", mx);
    }

    private static java.util.Map<Integer, double[]> pushStart;

    private static java.util.Map<Integer, double[]> centres() {
        java.util.Map<Integer, double[]> m = new java.util.HashMap<>();
        for (java.util.Map.Entry<Integer, ClientGore.BodyState> en : ClientGore.BODIES.entrySet()) if (en.getValue().rd != null) m.put(en.getKey(), en.getValue().rd.centre());
        return m;
    }

    private static String moved(java.util.Map<Integer, double[]> a, java.util.Map<Integer, double[]> b) {
        StringBuilder s = new StringBuilder();
        if (a == null) return "?";
        for (java.util.Map.Entry<Integer, double[]> en : a.entrySet()) {
            double[] p = en.getValue(), q = b.get(en.getKey());
            if (q == null) continue;
            s.append(String.format("%.2f ", Math.sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[2] - q[2]) * (p[2] - q[2]))));
        }
        return s.toString();
    }

    private static int gibCount() {
        int n = 0;
        for (Entity e : Minecraft.getMinecraft().world.loadedEntityList) if (e instanceof EntityGib) n++;
        return n;
    }

    @SuppressWarnings("unchecked")
    private static List<net.minecraft.client.gui.GuiButton> buttons(net.minecraft.client.gui.GuiScreen g) {
        try {
            java.lang.reflect.Field f = net.minecraftforge.fml.common.ObfuscationReflectionHelper.findField(net.minecraft.client.gui.GuiScreen.class, "field_146292_n");
            return (List<net.minecraft.client.gui.GuiButton>) f.get(g);
        } catch (Throwable t) {
            note("no buttons: " + t);
            return new ArrayList<>();
        }
    }

    private static void click(net.minecraft.client.gui.GuiScreen g, net.minecraft.client.gui.GuiButton b) {
        net.minecraftforge.client.event.GuiScreenEvent.ActionPerformedEvent.Pre ev = new net.minecraftforge.client.event.GuiScreenEvent.ActionPerformedEvent.Pre(g, b, buttons(g));
        MinecraftForge.EVENT_BUS.post(ev);
        note("clicked " + b.displayString);
    }

    /** What's under the crosshair now that you look at the body: one of its part hit boxes? */
    private static void partReport(String tag) {
        Minecraft mc = Minecraft.getMinecraft();
        net.minecraft.util.math.RayTraceResult r = mc.objectMouseOver;
        Entity t = r == null ? null : r.entityHit;
        String what = t == null ? "nothing" : t instanceof com.visceral2.server.CorpsePart ? "body part box " + ((com.visceral2.server.CorpsePart) t).slot
                + String.format(" (%.2f wide)", t.getEntityBoundingBox().maxX - t.getEntityBoundingBox().minX) : t.getClass().getSimpleName();
        note(tag + ": crosshair on " + what + ", aimed " + Aim.lastDescription);
    }

    private static void heal() {
        server(() -> {
            Entity e = sworld().getEntityByID(mobId);
            if (e instanceof EntityLivingBase) ((EntityLivingBase) e).setHealth(((EntityLivingBase) e).getMaxHealth());
        });
    }

    /** A real critical hit: you, falling, swinging at it with what you hold (the server's own attack code). */
    private static void critAttack() {
        server(() -> {
            Entity e = sworld().getEntityByID(mobId);
            if (e == null) return;
            EntityPlayerMP p = splayer();
            ((EntityLivingBase) e).hurtResistantTime = 0;
            p.fallDistance = 1f;
            p.onGround = false;
            p.setSprinting(false);
            p.attackTargetEntityWithCurrentItem(e);
            p.fallDistance = 0f;
        });
    }

    private static void reaction(String what) {
        EntityLivingBase e = target();
        ClientGore.Living L = e == null ? null : ClientGore.LIVING.get(e.getEntityId());
        if (L == null) { note(what + ": no reaction state"); return; }
        Rig rig = Rig.of(e);
        StringBuilder b = new StringBuilder(what).append(String.format(": lean=(%.2f %.2f %.2f)", L.lean[0], L.lean[1], L.lean[2]));
        if (L.ang != null && rig != null) {
            for (int i = 0; i < L.ang.length; i++) {
                float m = Math.abs(L.ang[i][0]) + Math.abs(L.ang[i][1]) + Math.abs(L.ang[i][2]);
                if (m > 0.02f) b.append(String.format(" part%d(%s)=(%.2f %.2f %.2f)", i, rig.parts.get(i).role, L.ang[i][0], L.ang[i][1], L.ang[i][2]));
            }
        }
        note(b.toString());
    }

    private static void limbReport(String tag) {
        EntityLivingBase e = target();
        ClientGore.Living L = e == null ? null : ClientGore.LIVING.get(e.getEntityId());
        note(tag + ": cuts on the living creature " + (L == null ? 0 : L.cuts.size()) + (e == null ? " (dead)" : "") + ", gibs " + gibCount());
        server(() -> note(tag + ": server severs " + (sworld().getEntityByID(mobId) == null ? "-" : String.valueOf(ServerGore.severs(sworld().getEntityByID(mobId)).size()))));
    }

    // ------------------------------------------------------------------ a second camera, beside the creature

    private static net.minecraft.entity.item.EntityArmorStand cam;
    private static final List<String> SIDE = new ArrayList<>();

    private static void side(String name) {
        SIDE.add(name);
    }

    @SubscribeEvent
    public static void onRenderStart(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.START || SIDE.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null) return;
        if (cam == null || cam.world != mc.world) cam = new net.minecraft.entity.item.EntityArmorStand(mc.world);
        cam.setInvisible(true);
        double x = 2.6, y = baseY - 0.2, z = 2.4;
        cam.setLocationAndAngles(x, y, z, 90f, 12f);
        cam.prevPosX = cam.lastTickPosX = x; cam.prevPosY = cam.lastTickPosY = y; cam.prevPosZ = cam.lastTickPosZ = z;
        cam.prevRotationYaw = 90f; cam.prevRotationPitch = 12f;
        cam.rotationYawHead = cam.prevRotationYawHead = 90f;
        mc.setRenderViewEntity(cam);
        sideActive = true;
    }

    private static boolean sideActive;

    private static EntityCorpse nearestBody() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityCorpse best = null;
        double bd = 1e9;
        for (Entity e : mc.world.loadedEntityList) {
            if (!(e instanceof EntityCorpse)) continue;
            double d = e.getDistanceSq(mc.player);
            if (d < bd) { bd = d; best = (EntityCorpse) e; }
        }
        return best;
    }

    private static void lookAtBody() {
        EntityCorpse c = nearestBody();
        if (c == null) { note("no body to look at"); return; }
        ClientGore.BodyState bs = ClientGore.BODIES.get(c.getEntityId());
        if (bs != null && bs.rd != null) {
            double[] ce = bs.rd.centre();
            look(ce[0], ce[1], ce[2]);
        } else look(c.posX, c.posY + c.height / 2, c.posZ);
    }

    private static void attackBody() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityCorpse c = nearestBody();
        if (c == null) return;
        mc.player.resetCooldown();
        mc.playerController.attackEntity(mc.player, c);
        mc.player.swingArm(EnumHand.MAIN_HAND);
    }

    private static void harvest() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityCorpse c = nearestBody();
        if (c == null) { note("no body to harvest"); return; }
        mc.playerController.interactWithEntity(mc.player, c, EnumHand.MAIN_HAND);
    }

    private static void walk(boolean on) {
        Minecraft mc = Minecraft.getMinecraft();
        net.minecraft.client.settings.KeyBinding.setKeyBindState(mc.gameSettings.keyBindForward.getKeyCode(), on);
    }

    private static void clear() {
        server(() -> {
            for (Entity e : new ArrayList<>(sworld().loadedEntityList)) {
                if (e instanceof EntityCorpse || e instanceof EntityItem || (e instanceof EntityLiving)) e.setDead();
            }
            splayer().connection.setPlayerLocation(0.5, baseY, -0.2, 0f, 8f);
        });
    }

    // ------------------------------------------------------------------ reports

    private static final List<String> SHOTS = new ArrayList<>();

    private static void shot(String name) {
        SHOTS.add(name);
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (sideActive) {
            for (String name : SIDE) ScreenShotHelper.saveScreenshot(out, name + ".png", mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            SIDE.clear();
            sideActive = false;
            mc.setRenderViewEntity(mc.player);
            return;   // the front shots on the next frame
        }
        if (SHOTS.isEmpty()) return;
        for (String name : SHOTS) ScreenShotHelper.saveScreenshot(out, name + ".png", mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
        SHOTS.clear();
    }

    private static void inspect(String tag) {
        EntityLivingBase e = target();
        if (e == null) { note(tag + ": not on the client"); return; }
        StringBuilder b = new StringBuilder(tag).append(": blood=").append(BloodType.of(e));
        Rig rig = Rig.of(e);
        if (rig == null) b.append(" rig=NONE");
        else {
            b.append(" parts=").append(rig.parts.size()).append(" [");
            for (Rig.Part p : rig.parts) {
                b.append(p.role == Gore.HEAD ? "H" : p.role == Gore.CORE ? "B" : p.role == Gore.LIMB ? "L" : "o");
                b.append(p.side > 0 ? "l" : p.side < 0 ? "r" : "").append(p.upper ? "^" : "v").append(p.parent >= 0 ? ">" + p.parent : "").append(' ');
            }
            b.append("]");
        }
        note(b.toString());
    }

    private static void bodyReport(String tag) {
        Minecraft mc = Minecraft.getMinecraft();
        StringBuilder b = new StringBuilder(tag).append(": ");
        EntityCorpse c = nearestBody();
        if (c == null) { note(b.append("NO BODY").toString()); return; }
        ClientGore.BodyState bs = ClientGore.BODIES.get(c.getEntityId());
        if (bs == null) { note(b.append("body not built").toString()); return; }
        if (bs.rd == null) { note(b.append("fallback body (no rig)").toString()); return; }
        int cut = 0, crushed = 0, loose = 0;
        double minY = 1e9, maxY = -1e9;
        for (Ragdoll.Body r : bs.rd.bodies) {
            if (r.keep != null && !r.farCap) cut++;
            if (r.farCap) loose++;
            if (r.crushed) crushed++;
            minY = Math.min(minY, r.x[1]); maxY = Math.max(maxY, r.x[1]);
        }
        b.append(String.format("ragdoll parts=%d joints=%d cut=%d crushed=%d loose=%d asleep=%s y=%.2f..%.2f (ground %d) severs=%d gibs=%d stains=%d",
                bs.rd.bodies.size(), bs.rd.joints.size(), cut, crushed, loose, bs.rd.asleep, minY, maxY, baseY, c.severs.size(), gibCount(), Blood.stains()));
        note(b.toString());
    }

    private static void lootReport(String tag) {
        server(() -> {
            int items = 0, bodies = 0;
            StringBuilder names = new StringBuilder();
            for (Entity e : sworld().loadedEntityList) {
                if (e instanceof EntityItem) { items++; names.append(((EntityItem) e).getItem().getDisplayName()).append(' '); }
                if (e instanceof EntityCorpse) bodies++;
            }
            note(tag + ": after harvest items=" + items + " [" + names.toString().trim() + "] bodies=" + bodies);
        });
    }

    static synchronized void note(String s) {
        REPORT.add(s);
        Visceral2.LOG.info("[autotest] " + s);
    }

    private static void finish(Minecraft mc) {
        STEPS.clear();
        try (PrintWriter w = new PrintWriter(new File(out == null ? new File(mc.gameDir, "visceral2-test") : out, "report.txt"), "UTF-8")) {
            for (String s : REPORT) w.println(s);
        } catch (Exception ex) {
            Visceral2.LOG.error("[autotest] couldn't write the report", ex);
        }
        Visceral2.LOG.info("[autotest] done");
        mc.shutdown();
    }

    // ------------------------------------------------------------------ a creature with a nested model

    public static class TestNested extends EntityZombie {
        public TestNested(World w) { super(w); }
    }

    static final class ModelNested extends ModelBase {
        final ModelRenderer root, body, head, jaw, armR, foreR, armL, foreL, legR, shinR, legL, shinL;

        ModelNested() {
            textureWidth = 64; textureHeight = 64;
            root = new ModelRenderer(this, 0, 0); root.setRotationPoint(0f, 24f, 0f);
            body = part(16, 16, -4f, -12f, -2f, 8, 12, 4, 0f, -12f, 0f); root.addChild(body);
            head = part(0, 0, -4f, -8f, -4f, 8, 8, 8, 0f, -12f, 0f); body.addChild(head);
            jaw = part(32, 0, -2f, -1f, -5f, 4, 2, 2, 0f, -1f, 0f); head.addChild(jaw);
            armR = part(40, 16, -3f, -2f, -2f, 4, 6, 4, -5f, -10f, 0f); body.addChild(armR);
            foreR = part(40, 26, -2f, 0f, -2f, 4, 6, 4, -1f, 4f, 0f); armR.addChild(foreR);
            armL = part(40, 16, -1f, -2f, -2f, 4, 6, 4, 5f, -10f, 0f); body.addChild(armL);
            foreL = part(40, 26, -2f, 0f, -2f, 4, 6, 4, 1f, 4f, 0f); armL.addChild(foreL);
            legR = part(0, 16, -2f, 0f, -2f, 4, 6, 4, -2f, 0f, 0f); body.addChild(legR);
            shinR = part(0, 26, -2f, 0f, -2f, 4, 6, 4, 0f, 6f, 0f); legR.addChild(shinR);
            legL = part(0, 16, -2f, 0f, -2f, 4, 6, 4, 2f, 0f, 0f); body.addChild(legL);
            shinL = part(0, 26, -2f, 0f, -2f, 4, 6, 4, 0f, 6f, 0f); legL.addChild(shinL);
        }

        private ModelRenderer part(int u, int v, float x, float y, float z, int w, int h, int d, float px, float py, float pz) {
            ModelRenderer m = new ModelRenderer(this, u, v);
            m.addBox(x, y, z, w, h, d);
            m.setRotationPoint(px, py, pz);
            return m;
        }

        @Override
        public void render(Entity e, float ls, float lsa, float age, float yaw, float pitch, float scale) {
            setRotationAngles(ls, lsa, age, yaw, pitch, scale, e);
            root.render(scale);
        }

        @Override
        public void setRotationAngles(float ls, float lsa, float age, float yaw, float pitch, float scale, Entity e) {
            head.rotateAngleY = yaw * 0.017453292f;
            head.rotateAngleX = pitch * 0.017453292f;
            float sw = (float) Math.cos(ls * 0.6662f) * 1.2f * lsa;
            armR.rotateAngleX = sw; armL.rotateAngleX = -sw;
            legR.rotateAngleX = -sw; legL.rotateAngleX = sw;
        }
    }

    static final class RenderNested extends RenderLiving<TestNested> {
        private static final ResourceLocation TEX = new ResourceLocation("textures/entity/zombie/zombie.png");

        RenderNested(RenderManager m) { super(m, new ModelNested(), 0.5f); }

        @Override
        protected ResourceLocation getEntityTexture(TestNested e) { return TEX; }
    }
}
