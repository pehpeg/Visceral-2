package com.flinch.client;

import com.flinch.Flinch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityTippedArrow;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Scripted in-game test (GitHub only, recorded on video): one creature at a time, vanilla and modded, struck by a
 * stand-in player on different parts with different weapons and an arrow, seen from the side. Writes clips.txt
 * (when each creature's part of the recording starts and ends) and report.txt (how each model was read, every hit).
 */
public class AutoTest {

    private static boolean launched;
    private static int tick, phase;
    private static File out;
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<String> CLIPS = new ArrayList<>();
    private static final List<Object[]> STEPS = new ArrayList<>();
    private static int baseY = 4;

    private static final String[] MOBS = {
            "minecraft:zombie", "minecraft:skeleton", "minecraft:cow", "minecraft:spider", "minecraft:chicken",
            "minecraft:villager_golem", "minecraft:slime", "minecraft:wolf", "minecraft:enderman",
            "srparasites:sim_human", "srparasites:rupter", "srparasites:pri_longarms", "srparasites:sim_cow",
            "iceandfire:firedragon", "iceandfire:icedragon", "iceandfire:cyclops", "iceandfire:hippogryph", "iceandfire:troll",
            "lycanitesmobs:geonach", "lycanitesmobs:ventoraptor", "lycanitesmobs:jengu", "lycanitesmobs:cinder", "lycanitesmobs:grue"};

    static void note(String s) {
        REPORT.add(s);
        Flinch.LOG.info("[autotest] " + s);
    }

    private static void at(int t, Runnable r) {
        int i = 0;
        while (i < STEPS.size() && (Integer) STEPS.get(i)[0] <= t) i++;
        STEPS.add(i, new Object[]{t, (Runnable) () -> {
            try {
                r.run();
            } catch (Throwable ex) {
                note("STEP ERROR at " + t + ": " + ex);
                Flinch.LOG.error("[autotest]", ex);
            }
        }});
    }

    /** test only: hold the creature in frame (vanilla knockback flings it out of the shot); the mod itself never touches knockback */
    /** test only: the creature is put back on its spot between blows, which vanilla reads as walking (leg swing) */
    @SubscribeEvent
    public static void noWalk(net.minecraftforge.client.event.RenderLivingEvent.Pre<?> e) {
        if (current != null && e.getEntity().getEntityId() == current.getEntityId()) {
            e.getEntity().limbSwingAmount = 0;
            e.getEntity().prevLimbSwingAmount = 0;
        }
    }

    @SubscribeEvent
    public static void noFling(net.minecraftforge.event.entity.living.LivingKnockBackEvent e) {
        if (!(e.getEntity() instanceof net.minecraft.entity.player.EntityPlayer)) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        mc.gameSettings.pauseOnLostFocus = false;
        if (!launched) {
            if (mc.currentScreen instanceof GuiMainMenu) {
                launched = true;
                out = new File(mc.gameDir, "flinch-test");
                out.mkdirs();
                mc.gameSettings.renderDistanceChunks = 4;
                mc.getSaveLoader().deleteWorldDirectory("ftest");
                WorldSettings ws = new WorldSettings(1L, GameType.CREATIVE, false, false, WorldType.FLAT);
                ws.enableCommands();
                mc.launchIntegratedServer("ftest", "ftest", ws);
            }
            return;
        }
        if (mc.world == null || mc.player == null || mc.getIntegratedServer() == null) return;
        if (mc.currentScreen != null) mc.displayGuiScreen(null);
        tick++;
        if (phase == 0 && tick > 60) {
            phase = 1;
            plan();
        }
        while (!STEPS.isEmpty() && (Integer) STEPS.get(0)[0] <= tick) ((Runnable) STEPS.remove(0)[1]).run();
        measure();
    }

    // how far things actually moved after each blow (degrees), so a reaction too small to see fails the test
    private static float peakPart, peakLean;
    private static String lastBlow;
    private static int weak, measured;

    private static void measure() {
        Entity c = current;
        if (c == null) return;
        Reaction r = ClientHits.REACTIONS.get(c.getEntityId());
        if (r != null) {
            for (int i = 0; i < r.rot.length; i++) peakPart = Math.max(peakPart, Math.abs(r.rot[i] - r.target[i]));
            peakLean = Math.max(peakLean, Math.max(Math.abs(r.leanX), Math.max(Math.abs(r.leanZ), Math.abs(r.twist))));
        }
        ClientHits.Tilt t = ClientHits.TILTS.get(c.getEntityId());
        if (t != null) peakLean = Math.max(peakLean, (float) Math.sqrt(t.ax * t.ax + t.az * t.az));
    }

    private static void flushBlow() {
        if (lastBlow == null) return;
        float part = (float) Math.toDegrees(peakPart), lean = (float) Math.toDegrees(peakLean);
        boolean tooWeak = !lastBlow.startsWith("fist") && Math.max(part, lean) < 15;
        if (tooWeak) weak++;
        measured++;
        Reaction rr = current == null ? null : ClientHits.REACTIONS.get(current.getEntityId());
        String feet = rr == null ? "" : String.format(", stagger %.2f, feet planted %.0f%%, legs turned up to %.0f deg, grounded %s",
                rr.peakStagger, rr.peakPlant * 100, Math.toDegrees(rr.peakLeg), rr.grounded);
        if (rr != null) rr.peakStagger = rr.peakPlant = rr.peakLeg = 0;
        note(String.format("  moved: %s -> struck part up to %.0f deg, whole body up to %.0f deg%s%s", lastBlow, part, lean, feet, tooWeak ? "  TOO WEAK" : ""));
        lastBlow = null;
    }

    private static MinecraftServer server() {
        return Minecraft.getMinecraft().getIntegratedServer();
    }

    private static void onServer(Runnable r) {
        server().addScheduledTask(r);
    }

    private static void cmd(String c) {
        onServer(() -> server().getCommandManager().executeCommand(server(), c));
    }

    private static Entity current;
    private static FakePlayer attacker;
    private static long segStart;

    private static void plan() {
        Minecraft mc = Minecraft.getMinecraft();
        mc.gameSettings.hideGUI = true;
        mc.gameSettings.fovSetting = 60;
        cmd("gamerule doDaylightCycle false");
        cmd("gamerule doMobSpawning false");
        cmd("gamerule doWeatherCycle false");
        cmd("time set 6000");
        cmd("weather clear 100000");
        cmd("difficulty easy");
        onServer(() -> {
            WorldServer w = server().getWorld(0);
            w.getChunk(0, 0);
            baseY = w.getHeight(new net.minecraft.util.math.BlockPos(0, 0, 0)).getY();
            if (baseY <= 1) baseY = 4;   // the flat world's grass top
            // an invisible roof, so undead don't catch fire in the sun
            for (int x = -12; x <= 12; x++)
                for (int z = -12; z <= 12; z++)
                    w.setBlockState(new net.minecraft.util.math.BlockPos(x, baseY + 14, z), net.minecraft.init.Blocks.BARRIER.getDefaultState());
        });
        note("Flinch model hook active: (checked after the first hit)");
        int t = 40;
        for (String id : MOBS) {
            final int start = t;
            at(start, () -> spawn(id));
            at(start + 30, () -> segStart = System.currentTimeMillis());
            String[][] hits = {
                    {"fist", "head"}, {"sword", "chest"}, {"sword", "left"}, {"axe", "chest"}, {"sword", "legs"}, {"arrow", "side"}, {"sword", "head"}, {"axe", "right"}};
            int ht = start + 36;
            for (String[] h : hits) {
                final String weapon = h[0], where = h[1];
                at(ht, () -> strike(weapon, where));
                ht += 24;
            }
            final int end = ht + 16;
            at(end, () -> {
                flushBlow();
                long now = System.currentTimeMillis();
                if (current != null) {
                    String name = idOf(current).replace(':', '_');
                    CLIPS.add(name + "," + segStart + "," + now);
                    Entity ce = Minecraft.getMinecraft().world.getEntityByID(current.getEntityId());
                    if (ce instanceof EntityLivingBase) {
                        note(idOf(ce) + ": " + Debug.describe((EntityLivingBase) ce));
                        for (String line : Debug.parts((EntityLivingBase) ce)) note(line);
                    } else note(idOf(current) + ": not seen on the client");
                    note(String.format("  counts: server damage events %d, hits sent %d (last skip: %s), client received %d, dropped %d (%s), placed so far %d",
                            com.flinch.server.ServerHits.seen, com.flinch.server.ServerHits.sent, com.flinch.server.ServerHits.lastSkip,
                            ClientHits.received, ClientHits.dropped, ClientHits.lastDrop, ClientHits.LOG.size()));
                    int from = Math.max(0, ClientHits.LOG.size() - 8);
                    for (int i = from; i < ClientHits.LOG.size(); i++) note("  hit: " + ClientHits.LOG.get(i));
                }
                despawn();
            });
            t = end + 6;
        }
        at(t, AutoTest::finish);
    }

    private static String idOf(Entity e) {
        ResourceLocation r = EntityList.getKey(e);
        return r == null ? e.getClass().getSimpleName() : r.toString();
    }

    private static void spawn(String id) {
        current = null;
        onServer(() -> {
            WorldServer w = server().getWorld(0);
            NBTTagCompound tag = new NBTTagCompound();
            tag.setString("id", id);
            if (id.startsWith("iceandfire:") && id.endsWith("dragon")) tag.setInteger("AgeTicks", 24000 * 45);
            Entity e;
            try {
                e = EntityList.createEntityFromNBT(tag, w);
            } catch (Throwable ex) {
                e = null;
            }
            if (e == null) {
                note(id + ": not installed, skipped");
                return;
            }
            e.setPositionAndRotation(0.5, baseY, 0.5, 0f, 0f);
            if (e instanceof EntityLiving) {
                EntityLiving l = (EntityLiving) e;
                l.tasks.taskEntries.clear();
                l.targetTasks.taskEntries.clear();
                l.enablePersistence();
                l.rotationYawHead = 0;
                l.renderYawOffset = 0;
            }
            if (e instanceof EntityLivingBase) {
                EntityLivingBase lb = (EntityLivingBase) e;
                // undead burn in daylight; a helmet stops that (and shows armour moving with the head)
                if (lb.isEntityUndead()) lb.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                lb.getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(4000);
                lb.setHealth(4000);
            }
            w.spawnEntity(e);
            current = e;
            // the camera: from the front-left, far enough to see all of it
            float size = Math.max(e.width, e.height);
            if (id.contains("dragon")) size = Math.max(size, 6f);   // drawn far bigger than its hitbox
            double dist = Math.max(2.6, size * 1.6);
            double cx = 0.5 + dist * 0.75, cz = 0.5 + dist * 0.66, cy = baseY + Math.max(1.0, e.height * 0.55) + dist * 0.12;
            EntityPlayerMP p = server().getPlayerList().getPlayers().get(0);
            p.capabilities.isFlying = true;
            p.sendPlayerAbilities();
            double dx = 0.5 - cx, dz = 0.5 - cz, dy = baseY + e.height * 0.5 - cy;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
            p.connection.setPlayerLocation(cx, cy - p.getEyeHeight(), cz, yaw, pitch);
            if (attacker == null) attacker = FakePlayerFactory.getMinecraft(w);
        });
        Minecraft.getMinecraft().player.capabilities.isFlying = true;
    }

    private static void despawn() {
        Entity e = current;
        current = null;
        if (e != null) onServer(() -> {
            Entity s = server().getWorld(0).getEntityByID(e.getEntityId());
            if (s != null) s.setDead();
        });
    }

    /** The stand-in player strikes: from in front of the creature (or beside it), aimed at a part. */
    private static void strike(String weapon, String where) {
        Entity e0 = current;
        if (e0 == null) return;
        flushBlow();
        peakPart = peakLean = 0;
        lastBlow = weapon + " on " + where;
        onServer(() -> { try { strikeNow(e0, weapon, where); } catch (Throwable ex) { note("strike failed: " + ex); Flinch.LOG.error("[autotest]", ex); } });
    }

    private static Double standY;
    private static int standFor = -1;

    private static void strikeNow(Entity e0, String weapon, String where) {
        {
            WorldServer w = server().getWorld(0);
            Entity e = w.getEntityByID(e0.getEntityId());
            if (!(e instanceof EntityLivingBase)) { note("  strike: creature gone"); return; }
            EntityLivingBase mob = (EntityLivingBase) e;
            mob.setHealth(mob.getMaxHealth());
            mob.extinguish();
            // back on its spot, facing the attacker, before each blow (knockback carries it off)
            // where it actually stands (the spawn height can be above the ground; it would still be falling when struck)
            if (standY == null || standFor != mob.getEntityId()) { standY = mob.posY; standFor = mob.getEntityId(); }
            mob.setPositionAndUpdate(0.5, standY, 0.5);
            mob.motionX = mob.motionY = mob.motionZ = 0;
            mob.rotationYaw = mob.prevRotationYaw = 0;
            mob.renderYawOffset = mob.prevRenderYawOffset = 0;
            mob.rotationYawHead = mob.prevRotationYawHead = 0;
            double h = mob.height;
            double ty = mob.posY + (where.equals("head") ? h * 0.85 : where.equals("legs") ? h * 0.2 : h * 0.6);
            double side = where.equals("left") ? mob.width * 0.45 : where.equals("right") ? -mob.width * 0.45 : 0;
            double tx = mob.posX + side, tz = mob.posZ;
            if (weapon.equals("arrow")) {
                EntityTippedArrow arrow = new EntityTippedArrow(w, mob.posX + 4, ty, mob.posZ);
                arrow.shoot(-1, 0.03, 0, 2.5f, 0f);
                arrow.setDamage(1.0);
                w.spawnEntity(arrow);
                return;
            }
            FakePlayer a = attacker;
            double reach = Math.max(2.0, mob.width * 0.5 + 1.6);
            double ax = mob.posX + side * 0.5, az = mob.posZ + reach, ay = ty - a.getEyeHeight();   // a level blow at the part
            a.setPositionAndRotation(ax, ay, az, 0, 0);
            double dx = tx - ax, dy = ty - (ay + a.getEyeHeight()), dz = tz - az;
            a.rotationYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            a.rotationPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
            a.rotationYawHead = a.rotationYaw;
            a.setHeldItem(EnumHand.MAIN_HAND, weapon.equals("sword") ? new ItemStack(Items.IRON_SWORD)
                    : weapon.equals("axe") ? new ItemStack(Items.DIAMOND_AXE) : ItemStack.EMPTY);
            ObfuscationReflectionHelper.setPrivateValue(EntityLivingBase.class, a, 100, "ticksSinceLastSwing", "field_184617_aD");
            // a stand-in player never updates its gear's bonuses: set the blow's damage directly
            a.getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).setBaseValue(weapon.equals("sword") ? 6 : weapon.equals("axe") ? 9 : 1);
            float before = mob.getHealth();
            a.attackTargetEntityWithCurrentItem(mob);
            if (mob.getHealth() >= before) note("  " + weapon + " on " + where + ": no damage done (hurt time " + mob.hurtResistantTime + ")");
        }
    }

    private static void finish() {
        note("hook seen: " + Parts.seen + ", broken: " + Parts.broken());
        note("blows measured: " + measured + ", too weak to see: " + weak);
        try (FileWriter w = new FileWriter(new File(out, "report.txt"))) {
            for (String s : REPORT) w.write(s + "\n");
        } catch (Exception ex) {
            Flinch.LOG.error("[autotest] report", ex);
        }
        try (FileWriter w = new FileWriter(new File(out, "clips.txt"))) {
            for (String s : CLIPS) w.write(s + "\n");
        } catch (Exception ex) {
            Flinch.LOG.error("[autotest] clips", ex);
        }
        try {
            File r = Debug.report();
            java.nio.file.Files.copy(r.toPath(), new File(out, "rigs.txt").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
        }
        Flinch.LOG.info("[autotest] done");
        Minecraft.getMinecraft().shutdown();
    }
}
