package com.visceral2.server;

import com.visceral2.V2Config;
import com.visceral2.Visceral2;
import com.visceral2.common.Gore;
import com.visceral2.common.Net;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.CriticalHitEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * The server's side of the gore: works out where each hit landed and what it did, adds up the damage
 * each part has taken, decides what comes off and how, and tells every player who can see it. When a
 * creature dies it leaves a body that keeps its loot until harvested.
 */
public final class ServerGore {
    private ServerGore() {}

    private static final Random RNG = new Random();
    public static final boolean DEBUG = Boolean.getBoolean("visceral2.autotest") || Boolean.getBoolean("visceral2.debug");
    private static final UUID LEG_L = UUID.fromString("5b0e4a61-3f7c-4d0e-9a51-6f1e3c2a7b01");
    private static final UUID LEG_R = UUID.fromString("5b0e4a61-3f7c-4d0e-9a51-6f1e3c2a7b02");

    // ------------------------------------------------------------------ what players are aiming at

    private static final class AimRec {
        int entity;
        final Gore.Target at = new Gore.Target();
        long tick;
    }

    private static final Map<UUID, AimRec> AIMS = new HashMap<>();

    public static void onAim(EntityPlayerMP p, Net.Aim m) {
        AimRec a = AIMS.computeIfAbsent(p.getUniqueID(), k -> new AimRec());
        a.entity = m.entity;
        a.at.copy(m.at);
        // keep it sane: a point on (or near) the creature
        a.at.lx = MathHelper.clamp(a.at.lx, -8, 8); a.at.ly = MathHelper.clamp(a.at.ly, -2, 16); a.at.lz = MathHelper.clamp(a.at.lz, -8, 8);
        a.tick = p.world.getTotalWorldTime();
        if (DEBUG) Visceral2.LOG.info("[v2] aim from {}: entity {} part {} role {} side {}", p.getName(), m.entity, m.at.group, m.at.role, m.at.side);
    }

    private static Gore.Target freshAim(Entity attacker, Entity target) {
        if (!(attacker instanceof EntityPlayer)) return null;
        AimRec a = AIMS.get(attacker.getUniqueID());
        if (a == null || a.entity != target.getEntityId()) return null;
        if (target.world.getTotalWorldTime() - a.tick > 40) return null;
        return a.at;
    }

    // ------------------------------------------------------------------ crits

    private static final Map<UUID, long[]> CRITS = new HashMap<>();   // player -> {target id, tick}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCrit(CriticalHitEvent e) {
        if (e.getEntityPlayer().world.isRemote) return;
        boolean crit = e.getResult() == Event.Result.ALLOW || (e.getResult() == Event.Result.DEFAULT && e.isVanillaCritical());
        Entity t = e.getTarget() instanceof CorpsePart ? ((CorpsePart) e.getTarget()).body : e.getTarget();
        if (crit) CRITS.put(e.getEntityPlayer().getUniqueID(), new long[]{t.getEntityId(), e.getEntityPlayer().world.getTotalWorldTime()});
        else CRITS.remove(e.getEntityPlayer().getUniqueID());
    }

    private static boolean wasCrit(DamageSource src, Entity attacker, Entity immediate, Entity target) {
        if (immediate instanceof EntityArrow && immediate != attacker) return ((EntityArrow) immediate).getIsCritical();
        if (!(attacker instanceof EntityPlayer) || immediate != attacker) return false;
        long[] c = CRITS.get(attacker.getUniqueID());
        return c != null && c[0] == target.getEntityId() && target.world.getTotalWorldTime() - c[1] <= 1;
    }

    // ------------------------------------------------------------------ weapons

    public static int weapon(DamageSource src, Entity attacker, Entity immediate) {
        if (src.isExplosion()) return Gore.BLAST;
        if (immediate != null && immediate != attacker && !(immediate instanceof EntityLivingBase)) return Gore.PIERCE;
        if (src.isFireDamage() || src.isMagicDamage()) return Gore.MAGIC;
        if (attacker instanceof EntityLivingBase) return weaponOf(((EntityLivingBase) attacker).getHeldItemMainhand());
        return Gore.BLUNT;
    }

    public static int weaponOf(ItemStack st) {
        if (st.isEmpty()) return Gore.BLUNT;
        if (st.getItem() instanceof ItemSword) return Gore.SHARP;
        if (st.getItem() instanceof ItemAxe || st.getItem().getToolClasses(st).contains("axe")) return Gore.CHOP;
        String n = (String.valueOf(st.getItem().getRegistryName()) + " " + st.getItem().getTranslationKey(st)).toLowerCase(Locale.ROOT);
        for (String k : new String[]{"hammer", "mace", "club", "maul", "flail", "warhammer", "cudgel", "morning", "bat", "staff", "rod", "shield"})
            if (n.contains(k)) return Gore.BLUNT;
        for (String k : new String[]{"spear", "lance", "trident", "pike", "rapier", "javelin", "dagger", "stiletto"})
            if (n.contains(k)) return Gore.PIERCE;
        for (String k : new String[]{"axe", "halberd", "cleaver", "hatchet", "glaive", "scythe", "sickle", "bardiche"})
            if (n.contains(k)) return Gore.CHOP;
        for (String k : new String[]{"sword", "blade", "katana", "saber", "sabre", "cutlass", "machete", "knife", "longsword", "claymore", "scimitar", "tachi", "wakizashi", "edge"})
            if (n.contains(k)) return Gore.SHARP;
        if (st.getItem() instanceof ItemPickaxe || st.getItem().getToolClasses(st).contains("pickaxe")) return Gore.PIERCE;
        return Gore.BLUNT;
    }

    // ------------------------------------------------------------------ where a hit landed

    /** The point the attack hit on the box, and the direction it was going. */
    private static Vec3d[] impact(DamageSource src, Entity attacker, Entity immediate, Entity target) {
        AxisAlignedBB bb = target.getEntityBoundingBox();
        Vec3d c = new Vec3d((bb.minX + bb.maxX) / 2, (bb.minY + bb.maxY) / 2, (bb.minZ + bb.maxZ) / 2);
        if (attacker != null && immediate == attacker) {
            Vec3d eye = attacker.getPositionEyes(1f), look = attacker.getLook(1f);
            RayTraceResult r = bb.grow(0.15).calculateIntercept(eye, eye.add(look.scale(12)));
            Vec3d p;
            if (r != null && r.hitVec != null) p = r.hitVec;
            else {   // the closest point of the box to the line of the swing
                double t = Math.max(0, c.subtract(eye).dotProduct(look));
                p = clampTo(bb, eye.add(look.scale(t)));
            }
            return new Vec3d[]{p, look};
        }
        if (immediate != null) {
            Vec3d from = immediate.getPositionVector().add(0, immediate.height / 2, 0);
            Vec3d dir = new Vec3d(immediate.motionX, immediate.motionY, immediate.motionZ);
            if (dir.lengthSquared() < 1e-4) dir = c.subtract(from);
            dir = dir.lengthSquared() < 1e-6 ? new Vec3d(0, -1, 0) : dir.normalize();
            RayTraceResult r = bb.grow(0.1).calculateIntercept(from.subtract(dir.scale(2)), from.add(dir.scale(4)));
            Vec3d p = r != null && r.hitVec != null ? r.hitVec : clampTo(bb, from);
            return new Vec3d[]{p, dir};
        }
        if (src == DamageSource.FALL) return new Vec3d[]{new Vec3d(c.x, bb.minY + 0.05, c.z), new Vec3d(0, -1, 0)};
        Vec3d p = new Vec3d(bb.minX + RNG.nextDouble() * (bb.maxX - bb.minX), bb.minY + RNG.nextDouble() * (bb.maxY - bb.minY), bb.minZ + RNG.nextDouble() * (bb.maxZ - bb.minZ));
        Vec3d d = p.subtract(c);
        return new Vec3d[]{p, d.lengthSquared() < 1e-6 ? new Vec3d(0, 1, 0) : d.normalize()};
    }

    private static Vec3d clampTo(AxisAlignedBB bb, Vec3d p) {
        return new Vec3d(MathHelper.clamp(p.x, bb.minX, bb.maxX), MathHelper.clamp(p.y, bb.minY, bb.maxY), MathHelper.clamp(p.z, bb.minZ, bb.maxZ));
    }

    // ------------------------------------------------------------------ stored per creature

    private static NBTTagCompound data(Entity e) {
        NBTTagCompound root = e.getEntityData();
        if (!root.hasKey(Visceral2.MODID)) root.setTag(Visceral2.MODID, new NBTTagCompound());
        return root.getCompoundTag(Visceral2.MODID);
    }

    public static List<Gore.Sever> severs(Entity e) {
        List<Gore.Sever> out = new ArrayList<>();
        NBTTagCompound d = e.getEntityData().getCompoundTag(Visceral2.MODID);
        NBTTagList l = d.getTagList("sev", 10);
        for (int i = 0; i < l.tagCount(); i++) out.add(Gore.Sever.fromNbt(l.getCompoundTagAt(i)));
        return out;
    }

    private static boolean has(Entity e, Gore.Target t) {
        for (Gore.Sever s : severs(e)) {
            if (s.key().equals(t.key())) return true;
            if ((t.role == Gore.HEAD || t.role == Gore.CORE) && s.role == t.role) return true;
        }
        return false;
    }

    private static void store(Entity e, Gore.Sever s) {
        NBTTagCompound d = data(e);
        NBTTagList l = d.getTagList("sev", 10);
        l.appendTag(s.toNbt());
        d.setTag("sev", l);
    }

    private static float addDamage(Entity e, String key, float amount) {
        NBTTagCompound dm = data(e).getCompoundTag("dmg");
        float v = dm.getFloat(key) + amount;
        dm.setFloat(key, v);
        data(e).setTag("dmg", dm);
        return v;
    }

    /** Last hit, for which way the body goes when it dies. */
    static final class LastHit {
        Vec3d point, dir;
        float strength;
        long tick;
    }

    static final Map<Entity, LastHit> LAST = new WeakHashMap<>();

    // ------------------------------------------------------------------ hits on living creatures

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent e) {
        EntityLivingBase target = e.getEntityLiving();
        if (target.world.isRemote || e.getAmount() <= 0f || target instanceof EntityArmorStand) return;
        try {
            hitLiving(e, target);
        } catch (Throwable t) {
            Visceral2.LOG.error("Visceral 2: a hit went wrong; skipping its gore", t);
        }
    }

    private static void hitLiving(LivingDamageEvent e, EntityLivingBase target) {
        DamageSource src = e.getSource();
        Entity attacker = src.getTrueSource(), immediate = src.getImmediateSource();
        float amount = e.getAmount(), max = Math.max(1f, target.getMaxHealth()), health = target.getHealth();
        boolean crit = wasCrit(src, attacker, immediate, target);
        int weapon = weapon(src, attacker, immediate);
        Vec3d[] im = impact(src, attacker, immediate, target);
        float yaw = target.renderYawOffset;

        Gore.Target at = new Gore.Target();
        float[] l = Gore.toLocal(im[0].x, im[0].y, im[0].z, target.posX, target.posY, target.posZ, yaw);
        at.lx = l[0]; at.ly = l[1]; at.lz = l[2];
        Gore.guessRegion(at, target.width, target.height);
        Gore.Target aim = immediate == attacker ? freshAim(attacker, target) : null;
        if (aim != null) {
            at.copy(aim);
            if (at.role == Gore.OTHER) at.role = Gore.LIMB;   // a tail, a wing, a fin: it can come off like a limb
        }

        boolean canSever = !Gore.keepsOwnBody(target) && target.isNonBoss()
                && (!(target instanceof EntityPlayer) || V2Config.gameplay.dismemberPlayers);
        boolean lethal = amount >= health;
        List<Gore.Sever> out = new ArrayList<>();
        int seed = RNG.nextInt();
        Random r = new Random(seed);

        if (canSever && weapon != Gore.MAGIC) {
            float acc = addDamage(target, at.key(), amount);
            if (at.role == Gore.LIMB && !has(target, at)) {
                boolean critCut = crit && V2Config.gameplay.critsSever && amount >= V2Config.gameplay.critMinDamage * max;
                if (critCut || acc >= V2Config.gameplay.limbDamage * max || (lethal && weapon == Gore.BLAST)) {
                    out.add(sever(at, limbMode(weapon, r), weapon, r));
                }
            } else if (at.role == Gore.HEAD && !has(target, at)) {
                boolean critHead = crit && V2Config.gameplay.critHeadDamage > 0 && amount >= V2Config.gameplay.critHeadDamage * max;
                boolean killer = lethal && (crit || amount >= 0.3f * max || weapon == Gore.PIERCE || weapon == Gore.BLAST || r.nextFloat() < 0.4f);
                if (critHead || killer || acc >= V2Config.gameplay.headDamage * max) {
                    out.add(headSever(at, weapon, crit, r));
                }
            } else if (at.role == Gore.CORE && lethal && !has(target, at)) {
                if (crit || weapon == Gore.BLAST || amount >= 0.35f * max || (weapon == Gore.BLUNT && r.nextFloat() < 0.3f)) {
                    Gore.Sever s = sever(at, Gore.CRUSH, weapon, r);
                    out.add(s);
                }
            }
            // explosions and long falls tear creatures apart
            if (lethal && (weapon == Gore.BLAST || (src == DamageSource.FALL && target.fallDistance > 14))) {
                if (!has(target, coreAt(at))) out.add(sever(coreAt(at), Gore.CRUSH, weapon, r));
                if (weapon == Gore.BLAST) {
                    int n = 1 + r.nextInt(3);
                    for (int i = 0; i < n; i++) {
                        Gore.Target lt = new Gore.Target();
                        lt.role = Gore.LIMB; lt.side = r.nextBoolean() ? 1 : -1; lt.upper = r.nextBoolean();
                        lt.lx = lt.side * target.width * 0.4f; lt.ly = target.height * (lt.upper ? 0.6f : 0.2f); lt.lz = 0;
                        if (!has(target, lt) && !contains(out, lt)) out.add(sever(lt, Gore.RIP, weapon, r));
                    }
                }
            }
            // losing the head kills
            for (Gore.Sever s : out) {
                if (s.role == Gore.HEAD && !lethal) {
                    e.setAmount(health + 1000f);
                    lethal = true;
                }
            }
        }

        if (DEBUG) Visceral2.LOG.info("[v2] hit {} for {} ({} of {}), crit {}, weapon {}, aim {}, part {} role {} key {}, lethal {}, severs {}",
                Gore.id(target), amount, health, max, crit, weapon, aim != null, at.group, at.role, at.key(), lethal, out.size());
        LastHit lh = new LastHit();
        lh.point = im[0]; lh.dir = im[1]; lh.tick = target.world.getTotalWorldTime();
        lh.strength = Math.min(3f, 0.4f + amount / max * 3f + (crit ? 0.6f : 0f) + (weapon == Gore.BLAST ? 1.5f : 0f));
        LAST.put(target, lh);

        Net.Hit m = new Net.Hit();
        m.entity = target.getEntityId();
        m.at.copy(at);
        m.dx = (float) im[1].x; m.dy = (float) im[1].y; m.dz = (float) im[1].z;
        m.damage = amount; m.maxHealth = max; m.health = Math.max(0, health - amount);
        m.crit = crit; m.lethal = lethal; m.weapon = weapon; m.seed = seed;
        m.attacker = attacker == null ? -1 : attacker.getEntityId();
        Net.toWatchers(m, target);

        for (Gore.Sever s : out) {
            store(target, s);
            Net.SeverMsg sm = new Net.SeverMsg();
            sm.entity = target.getEntityId();
            copySever(sm.s, s);
            sm.dx = m.dx; sm.dy = m.dy; sm.dz = m.dz;
            sm.force = lh.strength;
            sm.weapon = weapon;
            Net.toWatchers(sm, target);
            if (!lethal) limbLoss(target, s);
        }
    }

    private static Gore.Target coreAt(Gore.Target at) {
        Gore.Target t = new Gore.Target();
        t.role = Gore.CORE; t.side = 0; t.lx = at.lx; t.ly = at.ly; t.lz = at.lz;
        return t;
    }

    private static boolean contains(List<Gore.Sever> l, Gore.Target t) {
        for (Gore.Sever s : l) if (s.key().equals(t.key())) return true;
        return false;
    }

    static void copySever(Gore.Sever to, Gore.Sever s) {
        to.copy(s);
        to.mode = s.mode; to.frac = s.frac; to.seed = s.seed;
    }

    private static int limbMode(int weapon, Random r) {
        if (weapon == Gore.SHARP || weapon == Gore.CHOP) return Gore.CUT;
        return Gore.RIP;
    }

    private static Gore.Sever sever(Gore.Target at, int mode, int weapon, Random r) {
        Gore.Sever s = new Gore.Sever();
        s.copy(at);
        s.mode = mode;
        s.seed = r.nextInt();
        if (mode == Gore.CUT) s.frac = weapon == Gore.CHOP ? 0.06f + r.nextFloat() * 0.15f : 0.3f + r.nextFloat() * 0.35f;
        else if (mode == Gore.RIP) s.frac = 0.08f + r.nextFloat() * 0.1f;
        else s.frac = 0.5f;
        return s;
    }

    private static Gore.Sever headSever(Gore.Target at, int weapon, boolean crit, Random r) {
        if (weapon == Gore.SHARP || weapon == Gore.CHOP) {
            Gore.Sever s = sever(at, Gore.CUT, weapon, r);
            // most blades take the head at the neck; a sword crit sometimes slices it in half
            s.frac = weapon == Gore.SHARP && crit && r.nextFloat() < 0.35f ? 0.45f + r.nextFloat() * 0.15f : 0.03f;
            return s;
        }
        if (weapon == Gore.BLUNT && !crit && r.nextFloat() < 0.25f) {
            Gore.Sever s = sever(at, Gore.RIP, weapon, r);   // knocked clean off
            s.frac = 0.03f;
            return s;
        }
        return sever(at, Gore.CRUSH, weapon, r);
    }

    /** Lost an arm: whatever that hand held is gone. Lost a leg: slower. */
    private static void limbLoss(EntityLivingBase e, Gore.Sever s) {
        if (!V2Config.gameplay.limbLossEffects || s.role != Gore.LIMB) return;
        boolean upright = e.height > e.width * 1.25f;
        if (s.upper && upright) {
            if (e instanceof EntityPlayer) return;   // players keep their items
            EnumHand hand = s.side < 0 ? EnumHand.MAIN_HAND : EnumHand.OFF_HAND;
            e.setHeldItem(hand, ItemStack.EMPTY);
        } else {
            IAttributeInstance sp = e.getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED);
            if (sp == null) return;
            UUID id = s.side > 0 ? LEG_L : LEG_R;
            if (sp.getModifier(id) == null) sp.applyModifier(new AttributeModifier(id, "visceral2 lost leg", -0.35, 2));
        }
    }

    // ------------------------------------------------------------------ players coming near

    @SubscribeEvent
    public static void onTrack(PlayerEvent.StartTracking e) {
        Entity t = e.getTarget();
        if (t.world.isRemote || !(t instanceof EntityLivingBase) || !(e.getEntityPlayer() instanceof EntityPlayerMP)) return;
        List<Gore.Sever> l = severs(t);
        if (l.isEmpty()) return;
        Net.State m = new Net.State();
        m.entity = t.getEntityId();
        m.severs.addAll(l);
        Net.CH.sendTo(m, (EntityPlayerMP) e.getEntityPlayer());
    }

    // ------------------------------------------------------------------ death: bodies and their loot

    private static final Map<Entity, EntityCorpse> PENDING = new WeakHashMap<>();

    public static boolean leavesBody(EntityLivingBase e) {
        if (!V2Config.gameplay.bodies || !(e instanceof EntityLiving) || !e.isNonBoss()) return false;
        if (Gore.keepsOwnBody(e)) return false;
        String id = Gore.id(e);
        if (id == null || V2Config.matches(V2Config.gameplay.noBody, id)) return false;
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent e) {
        EntityLivingBase d = e.getEntityLiving();
        if (d.world.isRemote || !leavesBody(d)) return;
        if (data(d).getBoolean("body")) return;   // one body per death
        data(d).setBoolean("body", true);
        try {
            EntityCorpse c = EntityCorpse.of(d, LAST.get(d), severs(d));
            if (c == null) return;
            EntityCorpse.limit(d.world);
            if (d.world.spawnEntity(c)) {
                EntityCorpse.track(c);
                PENDING.put(d, c);
            }
        } catch (Throwable t) {
            Visceral2.LOG.error("Visceral 2: couldn't leave a body for {}", d, t);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDrops(LivingDropsEvent e) {
        EntityCorpse c = PENDING.remove(e.getEntityLiving());
        if (c == null || !V2Config.gameplay.harvestBodies || c.isDead) return;
        for (EntityItem it : e.getDrops()) if (!it.getItem().isEmpty()) c.loot.add(it.getItem().copy());
        e.getDrops().clear();
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        if (!PENDING.isEmpty()) PENDING.clear();   // drops come in the same tick as the death
    }

    // ------------------------------------------------------------------ hits on bodies

    public static void hitBody(EntityCorpse c, DamageSource src, float amount) {
        Entity attacker = src.getTrueSource(), immediate = src.getImmediateSource();
        boolean crit = wasCrit(src, attacker, immediate, c);
        int weapon = weapon(src, attacker, immediate);
        Vec3d[] im = impact(src, attacker, immediate, c);
        float max = Math.max(1f, c.maxHealth);

        // it gets knocked about
        float push = MathHelper.clamp(0.12f + amount * 0.035f + (crit ? 0.15f : 0f), 0.1f, 1.4f);
        c.motionX += im[1].x * push;
        c.motionZ += im[1].z * push;
        c.motionY += Math.max(0.05, im[1].y * push * 0.5 + 0.12 * push);
        c.velocityChanged = true;

        Gore.Target at = new Gore.Target();
        float[] l = Gore.toLocal(im[0].x, im[0].y, im[0].z, c.posX, c.posY, c.posZ, c.bodyYaw);
        at.lx = l[0]; at.ly = l[1]; at.lz = l[2];
        at.role = Gore.OTHER; at.group = -1;
        Gore.Target aim = immediate == attacker ? freshAim(attacker, c) : null;
        if (aim != null) {
            at.copy(aim);
            if (at.role == Gore.OTHER) at.role = Gore.LIMB;
        }

        int seed = RNG.nextInt();
        Random r = new Random(seed);
        List<Gore.Sever> out = new ArrayList<>();
        if (at.group >= 0 && weapon != Gore.MAGIC && !c.hasSever(at)) {
            float acc = c.addDamage(at.key(), amount);
            boolean critCut = crit && amount >= V2Config.gameplay.critMinDamage * max * 0.5f;
            if (at.role == Gore.LIMB && (critCut || acc >= V2Config.gameplay.limbDamage * max * 0.5f)) {
                out.add(sever(at, limbMode(weapon, r), weapon, r));
            } else if (at.role == Gore.HEAD && (critCut || acc >= V2Config.gameplay.headDamage * max * 0.5f)) {
                out.add(headSever(at, weapon, crit, r));
            } else if (at.role == Gore.CORE && (weapon == Gore.BLUNT || weapon == Gore.BLAST || crit) && (critCut || acc >= max * 0.7f)) {
                out.add(sever(at, Gore.CRUSH, weapon, r));
            }
        }

        Net.Hit m = new Net.Hit();
        m.entity = c.getEntityId();
        m.at.copy(at);
        m.dx = (float) im[1].x; m.dy = (float) im[1].y; m.dz = (float) im[1].z;
        m.damage = amount; m.maxHealth = max; m.health = 0;
        m.crit = crit; m.weapon = weapon; m.seed = seed; m.body = true;
        m.attacker = attacker == null ? -1 : attacker.getEntityId();
        Net.toWatchers(m, c);

        for (Gore.Sever s : out) {
            c.addSever(s);
            Net.SeverMsg sm = new Net.SeverMsg();
            sm.entity = c.getEntityId();
            copySever(sm.s, s);
            sm.dx = m.dx; sm.dy = m.dy; sm.dz = m.dz; sm.force = push * 2f; sm.weapon = weapon;
            Net.toWatchers(sm, c);
        }
    }

    /** Right-clicking a body: its loot comes out and its belly is opened. */
    public static void harvest(EntityCorpse c, EntityPlayer p) {
        if (!V2Config.gameplay.harvestBodies || c.harvested() || c.loot.isEmpty()) {
            // nothing in it: a poke
            c.motionY += 0.08;
            c.velocityChanged = true;
            return;
        }
        for (ItemStack st : c.loot) {
            EntityItem it = new EntityItem(c.world, c.posX, c.posY + 0.3, c.posZ, st.copy());
            it.motionX = (RNG.nextDouble() - 0.5) * 0.2;
            it.motionY = 0.2 + RNG.nextDouble() * 0.15;
            it.motionZ = (RNG.nextDouble() - 0.5) * 0.2;
            it.setDefaultPickupDelay();
            c.world.spawnEntity(it);
        }
        c.loot.clear();
        c.setHarvested();
        Gore.Sever s = new Gore.Sever();
        s.role = Gore.CORE; s.group = -1; s.side = 0; s.mode = Gore.CRUSH; s.seed = RNG.nextInt(); s.frac = 0.5f;
        s.ly = c.height * 0.5f;
        if (!c.hasSever(s)) c.addSever(s);
        Net.SeverMsg sm = new Net.SeverMsg();
        sm.entity = c.getEntityId();
        copySever(sm.s, s);
        Vec3d look = p.getLook(1f);
        sm.dx = (float) look.x; sm.dy = (float) look.y; sm.dz = (float) look.z; sm.force = 0.6f; sm.weapon = Gore.SHARP;
        sm.harvest = true;
        Net.toWatchers(sm, c);
    }

    /** "Clear gore": every body in the player's world goes (their loot drops). Operators, or the owner in single player. */
    public static void clearBodies(EntityPlayerMP p) {
        net.minecraft.server.MinecraftServer srv = p.getServer();
        boolean allowed = srv != null && (!srv.isDedicatedServer() && srv.getServerOwner() != null && srv.getServerOwner().equals(p.getName())
                || p.canUseCommand(2, "visceral2"));
        if (!allowed) {
            p.sendMessage(new net.minecraft.util.text.TextComponentString("[Visceral 2] blood and loose parts cleared; only operators can clear bodies"));
            return;
        }
        int n = 0;
        for (Entity e : new ArrayList<>(p.world.loadedEntityList)) {
            if (e instanceof EntityCorpse && !e.isDead) { ((EntityCorpse) e).goAway(); n++; }
        }
        p.sendMessage(new net.minecraft.util.text.TextComponentString("[Visceral 2] gore cleared (" + n + " bodies)"));
    }
}
