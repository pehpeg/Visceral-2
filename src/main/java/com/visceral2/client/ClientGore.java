package com.visceral2.client;

import com.visceral2.V2Config;
import com.visceral2.Visceral2;
import com.visceral2.common.Gore;
import com.visceral2.common.Net;
import com.visceral2.server.CorpsePart;
import com.visceral2.server.EntityCorpse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderLivingBase;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Each player's side of the gore: acts on what the server reports (hits, parts coming off), keeps
 * the hit reactions and cuts of living creatures, builds and runs the ragdolls of bodies, and draws
 * the gore. Your own hits react the moment you swing (the server's news of them is only used for the
 * blood and what comes off), so hits feel immediate.
 */
public final class ClientGore {
    private ClientGore() {}

    // ------------------------------------------------------------------ state

    static final class Cut {
        int part, mode;
        float[] plane;
    }

    static final class Living {
        final int id;
        final List<Cut> cuts = new ArrayList<>();
        final Set<Integer> crushed = new HashSet<>();
        float[][] ang, vel, off, offV;
        final float[] lean = new float[3], leanV = new float[3];
        long last;
        int bleed, spurt;
        long predicted = -100;

        Living(int id) {
            this.id = id;
        }

        boolean cut(int part) {
            for (Cut c : cuts) if (c.part == part) return true;
            return false;
        }

        void size(int n) {
            if (ang == null || ang.length != n) { ang = new float[n][3]; vel = new float[n][3]; off = new float[n][3]; offV = new float[n][3]; }
        }

        boolean moving() {
            if (sum(lean) + sum(leanV) > 1e-3) return true;
            if (ang != null) for (int i = 0; i < ang.length; i++) if (sum(ang[i]) + sum(vel[i]) + sum(off[i]) + sum(offV[i]) > 1e-3) return true;
            return false;
        }
    }

    static float sum(float[] a) {
        return Math.abs(a[0]) + Math.abs(a[1]) + Math.abs(a[2]);
    }

    static final class BodyState {
        Ragdoll rd;
        Rig rig;
        String why = "";
        int bleed, fallSound = -1;
        BloodType blood = BloodType.RED;
        long predicted = -100;
    }

    static final Map<Integer, Living> LIVING = new HashMap<>();
    static final Map<Integer, BodyState> BODIES = new HashMap<>();
    /** The GL texture each creature was last really drawn with. */
    static final Map<Integer, Integer> TEX = new HashMap<>();
    private static final List<Integer> NEW_BODIES = new ArrayList<>();
    private static final Random RNG = new Random();

    private static Living living(int id) {
        return LIVING.computeIfAbsent(id, Living::new);
    }

    private static void guard(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Visceral2.LOG.error("Visceral 2: {} went wrong", what, t);
            Debug.error(what, t);
        }
    }

    static void init() {
        EntityCorpse.renderBox = c -> {
            BodyState bs = BODIES.get(c.getEntityId());
            if (bs == null || bs.rd == null) return null;
            AxisAlignedBB bb = bs.rd.bounds();
            return bb == null ? null : bb.grow(0.25);
        };
    }

    // ------------------------------------------------------------------ your own hits, right away

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttack(AttackEntityEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!e.getEntityPlayer().world.isRemote || e.getEntityPlayer() != mc.player) return;
        guard("your hit", () -> predict(mc.player, e.getTarget()));
    }

    private static void predict(EntityPlayer p, Entity target) {
        float strength = p.getCooledAttackStrength(0.5f);
        float dmg = (float) p.getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).getAttributeValue() * (0.2f + strength * strength * 0.8f);
        boolean crit = strength > 0.9f && p.fallDistance > 0 && !p.onGround && !p.isOnLadder() && !p.isInWater() && !p.isRiding();
        if (crit) dmg *= 1.5f;
        Vec3d eye = p.getPositionEyes(1f), look = p.getLook(1f);
        if (target instanceof CorpsePart) target = ((CorpsePart) target).body;
        if (target instanceof EntityCorpse) {
            BodyState bs = BODIES.get(target.getEntityId());
            if (bs == null || bs.rd == null) return;
            Vec3d hp = Aim.lastPoint != null && Aim.lastEntity == target.getEntityId() ? Aim.lastPoint : eye.add(look.scale(2));
            float s = 1f + Math.min(1.5f, dmg * 0.1f) + (crit ? 0.6f : 0f);
            bs.rd.impulse(hp.x, hp.y, hp.z, look.x * (2.5 + s * 2.5), look.y * (2.5 + s * 2.5) + 1.2, look.z * (2.5 + s * 2.5));
            bs.predicted = p.world.getTotalWorldTime();
            return;
        }
        if (!(target instanceof EntityLivingBase)) return;
        EntityLivingBase l = (EntityLivingBase) target;
        Gore.Target at = Aim.targetFor(l);
        if (at == null) {
            at = new Gore.Target();
            net.minecraft.util.math.RayTraceResult r = l.getEntityBoundingBox().grow(0.15).calculateIntercept(eye, eye.add(look.scale(8)));
            Vec3d hp = r != null ? r.hitVec : l.getPositionVector().add(0, l.height * 0.6, 0);
            float[] loc = Gore.toLocal(hp.x, hp.y, hp.z, l.posX, l.posY, l.posZ, l.renderYawOffset);
            at.lx = loc[0]; at.ly = loc[1]; at.lz = loc[2];
            Gore.guessRegion(at, l.width, l.height);
        }
        Living L = living(l.getEntityId());
        react(L, l, at, look.x, look.y, look.z, strengthOf(dmg, l.getMaxHealth(), crit));
        L.predicted = p.world.getTotalWorldTime();
    }

    static float strengthOf(float damage, float maxHealth, boolean crit) {
        return 1f + Math.min(1.2f, damage / Math.max(1f, maxHealth) * 3f) + (crit ? 0.5f : 0f);
    }

    // ------------------------------------------------------------------ news from the server

    static void onHit(Net.Hit m) {
        guard("a hit", () -> hit(m));
    }

    private static void hit(Net.Hit m) {
        Minecraft mc = Minecraft.getMinecraft();
        World w = mc.world;
        if (w == null) return;
        Entity e = w.getEntityByID(m.entity);
        if (e == null) return;
        float yaw;
        BloodType bt;
        BodyState bs = null;
        if (e instanceof EntityCorpse) {
            yaw = ((EntityCorpse) e).bodyYaw;
            bs = BODIES.get(e.getEntityId());
            bt = bs != null ? bs.blood : BloodType.RED;
        } else if (e instanceof EntityLivingBase) {
            yaw = ((EntityLivingBase) e).renderYawOffset;
            bt = BloodType.of(e);
        } else return;
        Vec3d p = Gore.toWorld(m.at.lx, m.at.ly, m.at.lz, e.posX, e.posY, e.posZ, yaw);
        if (bs != null && bs.rd != null) {
            Ragdoll.Body b = m.at.group >= 0 ? bs.rd.bodyOf(m.at.group) : null;
            if (b == null) b = bs.rd.nearest(p.x, p.y, p.z);
            if (b != null && m.at.group < 0) p = new Vec3d(b.x[0], b.x[1], b.x[2]);
        }
        float s = MathHelper.clamp(0.3f + m.damage / Math.max(1f, m.maxHealth) * 3f + (m.crit ? 0.8f : 0f), 0.3f, 3f);
        Blood.spray(p.x, p.y, p.z, m.dx, m.dy, m.dz, bt, s, m.seed, 0.45f);
        Fx.hit(p.x, p.y, p.z, m.dx, m.dy, m.dz, m.weapon, m.crit, bt, m.seed, s);
        Snd.hit(w, p.x, p.y, p.z, bt, m.weapon, m.crit, s, m.body, m.seed);
        boolean mine = mc.player != null && m.attacker == mc.player.getEntityId();
        if (mine && (m.crit || m.lethal)) Fx.shake(m.crit ? 0.8f : 0.45f);
        Debug.lastHit = Debug.name(e) + " part " + m.at.group + " role " + m.at.role + String.format(" dmg %.1f", m.damage) + (m.crit ? " CRIT" : "") + " weapon " + m.weapon + (m.lethal ? " lethal" : "");
        Debug.event("hit " + Debug.lastHit);
        long now = w.getTotalWorldTime();
        if (bs != null) {
            if (bs.rd != null && !(mine && now - bs.predicted < 10)) {
                bs.rd.impulse(p.x, p.y, p.z, m.dx * (2 + s * 2.5), m.dy * (2 + s * 2.5) + 1.2, m.dz * (2 + s * 2.5));
            }
            bs.bleed = Math.max(bs.bleed, 40);
            return;
        }
        Living L = living(m.entity);
        if (!(mine && now - L.predicted < 10)) react(L, (EntityLivingBase) e, m.at, m.dx, m.dy, m.dz, strengthOf(m.damage, m.maxHealth, m.crit));
        if (m.health < m.maxHealth * 0.5f) L.bleed = Math.max(L.bleed, 80);
    }

    /**
     * A hit throws the part it landed on away from the blow (turned about its joint and shoved back),
     * the head snaps, and the whole body rocks back. Strength 1 is a punch; 3 a crushing crit.
     */
    static void react(Living L, EntityLivingBase e, Gore.Target at, double dx, double dy, double dz, float s) {
        float k = (float) V2Config.visuals.hitReactions;
        if (k <= 0) return;
        float yaw = e.renderYawOffset;
        float[] d = Gore.toLocal(e.posX + dx, e.posY + dy, e.posZ + dz, e.posX, e.posY, e.posZ, yaw);
        float dl = M.len(d[0], d[1], d[2]) + 1e-6f;
        d[0] /= dl; d[1] /= dl; d[2] /= dl;
        float hx = at.lx, hy = at.ly, hz = at.lz;
        // the whole body rocks back from the blow
        float[] tl = cross(hx, hy, hz, d[0], d[1], d[2]);
        float lk = 3.5f * s * k / Math.max(0.6f, e.height);
        L.leanV[0] += tl[0] * lk; L.leanV[1] += tl[1] * lk * 0.4f; L.leanV[2] += tl[2] * lk;
        Rig rig = Rig.of(e);
        if (rig == null) return;
        L.size(rig.parts.size());
        int i = rig.resolve(at);
        if (i < 0) return;
        Rig.Part p = rig.parts.get(i);
        float rx = hx - p.restJoint[0], ry = hy - p.restJoint[1], rz = hz - p.restJoint[2];
        float[] t = cross(rx, ry, rz, d[0], d[1], d[2]);
        float tn = M.len(t[0], t[1], t[2]);
        // short parts still swing hard: the turn comes from where it was hit, at least a little
        float pk = 40f * s * k * (p.role == Gore.CORE ? 0.35f : 1f) / Math.max(0.6f, Math.min(1.6f, tn * 4f));
        // the creature's frame (x left, y up, z forward) as model angles (x left, y down, z back)
        L.vel[i][0] += t[0] * pk; L.vel[i][1] -= t[1] * pk; L.vel[i][2] -= t[2] * pk;
        // and shoved back along the blow (model pixels)
        float sk = (p.role == Gore.CORE ? 45f : 30f) * s * k;
        L.offV[i][0] += d[0] * sk; L.offV[i][1] -= d[1] * sk; L.offV[i][2] -= d[2] * sk;
        if (rig.head >= 0 && rig.head != i && (p.role == Gore.CORE || p.parent == rig.head || rig.parts.get(rig.head).parent == i)) {
            // the head whips with a blow to the body
            float hk = 0.8f * pk;
            L.vel[rig.head][0] += t[0] * hk; L.vel[rig.head][2] -= t[2] * hk;
        }
        L.last = System.nanoTime();
    }

    private static float[] cross(float ax, float ay, float az, float bx, float by, float bz) {
        return new float[]{ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx};
    }

    static void onSever(Net.SeverMsg m) {
        guard("a part coming off", () -> sever(m));
    }

    private static void sever(Net.SeverMsg m) {
        World w = Minecraft.getMinecraft().world;
        if (w == null) return;
        Entity e = w.getEntityByID(m.entity);
        if (e instanceof EntityCorpse) {
            severBody((EntityCorpse) e, m);
            return;
        }
        if (!(e instanceof EntityLivingBase)) return;
        EntityLivingBase l = (EntityLivingBase) e;
        BloodType bt = BloodType.of(l);
        Living L = living(l.getEntityId());
        Rig rig = Rig.of(l);
        int i = rig == null ? -1 : rig.resolve(m.s);
        Vec3d p = Gore.toWorld(m.s.lx, m.s.ly, m.s.lz, l.posX, l.posY, l.posZ, l.renderYawOffset);
        Random r = new Random(m.s.seed);
        Snd.sever(w, p.x, p.y, p.z, bt, m.s.mode, false, m.s.seed);
        Debug.event("sever " + Debug.name(l) + " part " + i + " mode " + m.s.mode + String.format(" at %.2f", m.s.frac));
        if (m.s.mode == Gore.CRUSH) {
            if (i >= 0) {
                L.crushed.add(i);
                Rig.Pose pose = Rig.pose(l, 1f);
                if (pose != null) {
                    Rig.Part part = rig.parts.get(i);
                    float[] c = M.apply(pose.mats[i], part.cx, part.cy, part.cz);
                    p = new Vec3d(pose.x + c[0], pose.y + c[1], pose.z + c[2]);
                }
            }
            Blood.chunks(p.x, p.y, p.z, m.dx, m.dy, m.dz, bt, 10 + r.nextInt(6), m.s.seed);
            Blood.spray(p.x, p.y, p.z, m.dx, m.dy + 0.4, m.dz, bt, 3f, m.s.seed + 1, 0.9f);
            return;
        }
        if (i < 0 || L.cut(i)) {
            Blood.spray(p.x, p.y, p.z, m.dx, m.dy, m.dz, bt, 2f, m.s.seed, 0.6f);
            return;
        }
        Rig.Pose pose = Rig.pose(l, 1f);
        Rig.Part part = rig.parts.get(i);
        float[] plane = part.cutPlane(m.s.frac);
        Cut cut = new Cut();
        cut.part = i; cut.mode = m.s.mode; cut.plane = plane;
        L.cuts.add(cut);
        L.bleed = Math.max(L.bleed, 240);
        L.spurt = 50;
        if (pose == null) return;
        // the piece that came off
        Ragdoll gib = new Ragdoll();
        gib.tex = pose.tex;
        Integer tid = TEX.get(l.getEntityId());
        gib.texId = pose.tex == null && tid != null ? tid : 0;
        gib.blood = bt;
        Ragdoll.Body gb = Ragdoll.body(part, pose.mats[i], pose.x, pose.y, pose.z, pose.angles, true);
        gb.keep = neg(plane);
        gb.farCap = true;
        gib.bodies.add(gb);
        double vx = (l.posX - l.lastTickPosX) * 20, vy = (l.posY - l.lastTickPosY) * 20, vz = (l.posZ - l.lastTickPosZ) * 20;
        double f = 3 + m.force * 2;
        gib.setVelocity(vx + m.dx * f + r.nextGaussian(), vy + Math.max(0, m.dy) * f + 3 + r.nextDouble() * 2, vz + m.dz * f + r.nextGaussian());
        gb.w[0] = r.nextGaussian() * 8; gb.w[1] = r.nextGaussian() * 8; gb.w[2] = r.nextGaussian() * 8;
        if (gib.tex != null || gib.texId != 0) EntityGib.spawn(w, gib, 200);
        // blood out of the cut
        float[] cp = cutPoint(part, plane);
        float[] wc = M.apply(pose.mats[i], cp[0], cp[1], cp[2]);
        double cx = pose.x + wc[0], cy = pose.y + wc[1], cz = pose.z + wc[2];
        Blood.spray(cx, cy, cz, m.dx, m.dy + 0.5, m.dz, bt, m.s.mode == Gore.RIP ? 3f : 2.2f, m.s.seed, 0.7f);
        if (m.s.mode == Gore.RIP) Blood.chunks(cx, cy, cz, m.dx, m.dy, m.dz, bt, 4, m.s.seed);
    }

    /** The middle of a cut, in part space (blocks). */
    static float[] cutPoint(Rig.Part p, float[] plane) {
        float at = -plane[3] / plane[p.axis];
        float[] c = {p.cx, p.cy, p.cz};
        c[p.axis] = at * M.S;
        return c;
    }

    static float[] neg(float[] p) {
        return new float[]{-p[0], -p[1], -p[2], -p[3]};
    }

    private static void severBody(EntityCorpse c, Net.SeverMsg m) {
        BodyState bs = BODIES.get(c.getEntityId());
        World w = c.world;
        if (bs == null || bs.rd == null || bs.rig == null) {
            if (bs != null) {
                Blood.spray(c.posX, c.posY + 0.3, c.posZ, m.dx, m.dy, m.dz, bs.blood, 2f, m.s.seed, 0.7f);
                Snd.sever(w, c.posX, c.posY, c.posZ, bs.blood, m.s.mode, m.harvest, m.s.seed);
            }
            return;
        }
        Ragdoll rd = bs.rd;
        int i = bs.rig.resolve(m.s);
        if (i < 0) return;
        Ragdoll.Body b = rd.bodyOf(i);
        if (b == null) return;
        Random r = new Random(m.s.seed);
        Snd.sever(w, b.x[0], b.x[1], b.x[2], bs.blood, m.s.mode, m.harvest, m.s.seed);
        bs.bleed = Math.max(bs.bleed, 200);
        rd.wake();
        Debug.event("sever body of " + c.sourceId + " part " + i + " mode " + m.s.mode + (m.harvest ? " (harvest)" : ""));
        if (m.s.mode == Gore.CRUSH) {
            if (!b.crushed) {
                b.crushed = true;
                b.dropList();
                Blood.chunks(b.x[0], b.x[1], b.x[2], m.dx, m.dy, m.dz, bs.blood, m.harvest ? 8 : 12, m.s.seed);
                Blood.spray(b.x[0], b.x[1], b.x[2], m.dx, 0.6, m.dz, bs.blood, 2.5f, m.s.seed + 1, 0.9f);
                Blood.pool(w, b.x[0], b.x[1], b.x[2], 0.8f, bs.blood, m.s.seed, 5);
            }
            return;
        }
        if (b.keep != null) return;
        Rig.Part part = bs.rig.parts.get(i);
        float[] plane = part.cutPlane(m.s.frac);
        Ragdoll.Body g = b.copy();
        g.list = 0;
        b.keep = plane;
        b.dropList();
        g.keep = neg(plane);
        g.farCap = true;
        List<Integer> below = bs.rig.subtree(i);
        for (Ragdoll.Joint j : rd.joints) if (j.a == b && j.b != null && j.b.part != null && below.contains(j.b.part.index)) j.a = g;
        rd.bodies.add(g);
        double f = 2 + m.force * 3;
        g.v[0] += m.dx * f + r.nextGaussian(); g.v[1] += 3 + r.nextDouble() * 2; g.v[2] += m.dz * f + r.nextGaussian();
        g.w[0] += r.nextGaussian() * 6; g.w[2] += r.nextGaussian() * 6;
        float[] cp = cutPoint(part, plane);
        double[] wp = worldOf(b, cp);
        Blood.spray(wp[0], wp[1], wp[2], m.dx, m.dy + 0.5, m.dz, bs.blood, 2.2f, m.s.seed, 0.7f);
    }

    /** A point in a body's part space (blocks) in the world. */
    static double[] worldOf(Ragdoll.Body b, float[] p) {
        if (b.part == null) return b.x.clone();
        float px = p[0] - b.part.cx, py = p[1] - b.part.cy, pz = p[2] - b.part.cz;
        double lx = b.lin[0] * px + b.lin[1] * py + b.lin[2] * pz;
        double ly = b.lin[3] * px + b.lin[4] * py + b.lin[5] * pz;
        double lz = b.lin[6] * px + b.lin[7] * py + b.lin[8] * pz;
        double[] o = M.qRot(b.q, lx, ly, lz);
        return new double[]{b.x[0] + o[0], b.x[1] + o[1], b.x[2] + o[2]};
    }

    static void onState(Net.State m) {
        guard("parts already gone", () -> {
            World w = Minecraft.getMinecraft().world;
            if (w == null) return;
            Entity e = w.getEntityByID(m.entity);
            if (!(e instanceof EntityLivingBase)) return;
            Rig rig = Rig.of((EntityLivingBase) e);
            if (rig == null) return;
            Living L = living(m.entity);
            for (Gore.Sever s : m.severs) {
                int i = rig.resolve(s);
                if (i < 0) continue;
                if (s.mode == Gore.CRUSH) { L.crushed.add(i); continue; }
                if (L.cut(i)) continue;
                Cut c = new Cut();
                c.part = i; c.mode = s.mode; c.plane = rig.parts.get(i).cutPlane(s.frac);
                L.cuts.add(c);
            }
        });
    }

    // ------------------------------------------------------------------ bodies

    @SubscribeEvent
    public static void onJoin(EntityJoinWorldEvent e) {
        if (e.getWorld().isRemote && e.getEntity() instanceof EntityCorpse) NEW_BODIES.add(e.getEntity().getEntityId());
    }

    private static void buildBody(EntityCorpse c) {
        World w = c.world;
        c.fixPartIds();
        BodyState bs = new BodyState();
        BODIES.put(c.getEntityId(), bs);
        Entity s = c.sourceNet >= 0 ? w.getEntityByID(c.sourceNet) : null;
        boolean live = s instanceof EntityLivingBase && c.sourceId.equals(Gore.id(s));
        EntityLivingBase src = live ? (EntityLivingBase) s : dummy(c);
        if (src == null) {
            bs.why = "couldn't make a " + c.sourceId;
            return;
        }
        bs.blood = BloodType.of(src);
        Rig.Pose pose = Rig.pose(src, 1f);
        Integer tid = live ? TEX.get(src.getEntityId()) : null;
        Living L = live ? LIVING.get(src.getEntityId()) : null;
        Ragdoll rd = new Ragdoll();
        rd.blood = bs.blood;
        if (pose == null || (pose.tex == null && tid == null)) {
            // a model that can't be taken apart: the whole creature as one body that falls over
            EntityLivingBase whole = live ? dummy(c) : src;
            if (whole == null) whole = src;
            whole.renderYawOffset = whole.prevRenderYawOffset = c.bodyYaw;
            rd.bodies.add(Ragdoll.rigidBody(whole, c.posX, c.posY, c.posZ));
            bs.why = pose == null ? "drawn whole: " + Rig.whyNot(src) : "drawn whole: no usable texture";
        } else {
            Rig rig = pose.rig;
            bs.rig = rig;
            rd.tex = pose.tex;
            rd.texId = pose.tex == null && tid != null ? tid : 0;
            Map<Integer, float[]> keep = new HashMap<>();
            Set<Integer> crushed = new HashSet<>();
            if (L != null) {
                for (Cut cut : L.cuts) keep.put(cut.part, cut.plane);
                crushed.addAll(L.crushed);
            }
            for (Gore.Sever sv : c.severs) {
                int i = rig.resolve(sv);
                if (i < 0) continue;
                if (sv.mode == Gore.CRUSH) crushed.add(i);
                else if (!keep.containsKey(i)) keep.put(i, rig.parts.get(i).cutPlane(sv.frac));
            }
            Set<Integer> gone = new HashSet<>();
            for (int i : keep.keySet()) for (int j : rig.subtree(i)) if (j != i) gone.add(j);
            Map<Integer, Ragdoll.Body> by = new HashMap<>();
            for (Rig.Part part : rig.parts) {
                if (gone.contains(part.index)) continue;
                Ragdoll.Body b = Ragdoll.body(part, pose.mats[part.index], pose.x, pose.y, pose.z, pose.angles, false);
                b.keep = keep.get(part.index);
                b.crushed = crushed.contains(part.index);
                rd.bodies.add(b);
                by.put(part.index, b);
            }
            for (Rig.Part part : rig.parts) {
                if (part.parent < 0) continue;
                Ragdoll.Body a = by.get(part.parent), b = by.get(part.index);
                if (a == null || b == null) continue;
                float[] j = M.apply(pose.mats[part.index], 0, 0, 0);
                double lim = part.role == Gore.HEAD ? 0.9 : part.role == Gore.LIMB ? 1.6 : 1.1;
                rd.join(a, b, pose.x + j[0], pose.y + j[1], pose.z + j[2], lim);
            }
            bs.why = "ragdoll from its model";
        }
        double vx, vy, vz;
        if (live) { vx = (src.posX - src.lastTickPosX) * 20; vy = (src.posY - src.lastTickPosY) * 20; vz = (src.posZ - src.lastTickPosZ) * 20; }
        else { vx = c.motionX * 20; vy = c.motionY * 20; vz = c.motionZ * 20; }
        rd.setVelocity(vx, Math.max(-5, vy), vz);
        // it goes limp: legs buckle, the top tips over (the same way on every player's game)
        Random r = new Random(c.getEntityId() * 7919L + c.sourceId.hashCode());
        double a = c.hitStrength > 0 ? Math.atan2(c.hitDz, c.hitDx) + (r.nextDouble() - 0.5) * 1.2 : r.nextDouble() * Math.PI * 2;
        Ragdoll.Body top = rd.bodies.get(0);
        for (Ragdoll.Body b : rd.bodies) if (b.x[1] > top.x[1]) top = b;
        rd.impulse(top, top.x[0], top.x[1] + 0.2, top.x[2], Math.cos(a) * 2.2, 0.3, Math.sin(a) * 2.2, rd.bodies.size() > 1 ? 0 : 1);
        for (Ragdoll.Body b : rd.bodies) {
            if (b.part == null || b.part.role != Gore.LIMB) continue;
            b.w[0] += r.nextGaussian() * 2.5; b.w[1] += r.nextGaussian() * 1.0; b.w[2] += r.nextGaussian() * 2.5;
            b.v[0] += Math.cos(a) * 0.6; b.v[2] += Math.sin(a) * 0.6;
        }
        rd.limp = 25;
        if (c.hitStrength > 0 && live) {
            Vec3d hp = Gore.toWorld(c.hitLx, c.hitLy, c.hitLz, src.posX, src.posY, src.posZ, c.bodyYaw);
            double f = 2.5 + c.hitStrength * 2.5;
            rd.impulse(hp.x, hp.y, hp.z, c.hitDx * f, c.hitDy * f + 1, c.hitDz * f);
        }
        bs.rd = rd;
        if (!live) {
            for (int t = 0; t < 80; t++) rd.tick(w);   // came into view already lying there
        } else {
            bs.fallSound = 8;
            double[] ce = rd.centre();
            Blood.pool(w, ce[0], c.posY + 0.3, ce[2], 0.35f + Math.max(c.srcW, c.srcH * 0.4f) * 0.45f, bs.blood, c.getEntityId() * 31, 25);
            // the body takes over from the creature: it's gone from this player's world (no death puff)
            LIVING.remove(src.getEntityId());
            if (w instanceof WorldClient) ((WorldClient) w).removeEntityFromWorld(src.getEntityId());
            bs.bleed = 160;
        }
        Debug.event("body of " + c.sourceId + ": " + bs.why + ", " + rd.bodies.size() + " parts");
    }

    /** A creature like the one that died, made from its saved data, to draw its body from. */
    private static EntityLivingBase dummy(EntityCorpse c) {
        try {
            Entity d = EntityList.createEntityByIDFromName(new ResourceLocation(c.sourceId), c.world);
            if (!(d instanceof EntityLivingBase)) return null;
            try {
                NBTTagCompound t = c.sourceNbt.copy();
                d.readFromNBT(t);
            } catch (Throwable ignored) {
            }
            EntityLivingBase l = (EntityLivingBase) d;
            l.setPosition(c.posX, c.posY, c.posZ);
            l.prevPosX = l.lastTickPosX = c.posX; l.prevPosY = l.lastTickPosY = c.posY; l.prevPosZ = l.lastTickPosZ = c.posZ;
            l.renderYawOffset = l.prevRenderYawOffset = c.bodyYaw;
            l.rotationYaw = l.prevRotationYaw = c.bodyYaw;
            l.rotationYawHead = l.prevRotationYawHead = c.bodyYaw;
            l.rotationPitch = l.prevRotationPitch = 0;
            l.limbSwing = 0; l.limbSwingAmount = l.prevLimbSwingAmount = 0;
            l.hurtTime = 0; l.deathTime = 0;
            return l;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Physics substeps for something at this spot: full near you, fewer further off, none far away. */
    static int substeps(double x, double y, double z) {
        Entity v = Minecraft.getMinecraft().getRenderViewEntity();
        if (v == null) return Ragdoll.SUB;
        double d = v.getDistanceSq(x, y, z);
        if (d < 24 * 24) return Ragdoll.SUB;
        if (d < 48 * 48) return 4;
        if (d < 96 * 96) return 2;
        return 0;
    }

    // ------------------------------------------------------------------ ticking

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.isGamePaused()) return;
        guard("a tick", () -> tick(mc.world));
    }

    private static void tick(World w) {
        for (Iterator<Integer> it = NEW_BODIES.iterator(); it.hasNext(); ) {
            Entity e = w.getEntityByID(it.next());
            it.remove();
            if (e instanceof EntityCorpse && !BODIES.containsKey(e.getEntityId())) {
                EntityCorpse c = (EntityCorpse) e;
                guard("building a body", () -> buildBody(c));
            }
        }
        Random r = RNG;
        for (Iterator<Map.Entry<Integer, BodyState>> it = BODIES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, BodyState> en = it.next();
            Entity e = w.getEntityByID(en.getKey());
            BodyState bs = en.getValue();
            if (!(e instanceof EntityCorpse) || e.isDead) {
                if (bs.rd != null) bs.rd.dispose();
                it.remove();
                continue;
            }
            EntityCorpse c = (EntityCorpse) e;
            c.fixPartIds();
            if (bs.rd == null) continue;
            Ragdoll rd = bs.rd;
            int left = c.maxAge - c.age;
            if (left < 40) {
                rd.tick(w, 0);
                rd.shift(0, -0.015, 0);
                placeParts(c, rd);
                continue;
            }
            pushes(w, rd);
            rd.tick(w, Math.min(substeps(c.posX, c.posY, c.posZ), Compat.lodSubsteps(c)));
            double[] ce = rd.centre();
            // only if it has ended up far from where the server keeps it
            double dx = c.posX - ce[0], dz = c.posZ - ce[2];
            if (dx * dx + dz * dz > 64) rd.shift(dx, 0, dz);
            if (ce[1] < c.posY - 4) rd.shift(0, c.posY - ce[1], 0);
            placeParts(c, rd);
            if (bs.fallSound > 0 && --bs.fallSound == 0) Snd.bodyFall(w, ce[0], ce[1], ce[2], bs.blood, c.getEntityId());
            if (bs.bleed > 0) {
                bs.bleed--;
                if (bs.bleed % 5 == 0) {
                    for (Ragdoll.Body b : rd.bodies) {
                        if ((b.keep == null && !b.crushed) || r.nextFloat() < 0.5f) continue;
                        double[] p = b.keep != null ? worldOf(b, cutPoint(b.part, b.keep)) : b.x;
                        Blood.drip(c, p[0], p[1], p[2], bs.blood, r);
                    }
                }
            }
        }
        // loose parts get pushed around too
        for (Entity e : new ArrayList<>(w.loadedEntityList)) if (e instanceof EntityGib) pushes(w, ((EntityGib) e).rd);
        // living creatures: bleeding from stumps and wounds
        for (Iterator<Map.Entry<Integer, Living>> it = LIVING.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, Living> en = it.next();
            Entity e = w.getEntityByID(en.getKey());
            if (!(e instanceof EntityLivingBase) || e.isDead) { it.remove(); continue; }
            Living L = en.getValue();
            EntityLivingBase l = (EntityLivingBase) e;
            if (L.bleed > 0) L.bleed--;
            BloodType bt = BloodType.of(l);
            if (!L.cuts.isEmpty() && (L.bleed > 0 || r.nextFloat() < 0.04f)) {
                Rig rig = Rig.of(l);
                if (rig != null && (L.spurt > 0 ? L.spurt % 6 == 0 : r.nextFloat() < 0.25f)) {
                    for (Cut c : L.cuts) {
                        Rig.Part p = rig.parts.get(c.part);
                        Vec3d wp = Gore.toWorld(p.restLocal[0], Math.max(0.1f, p.restLocal[1]), p.restLocal[2], l.posX, l.posY, l.posZ, l.renderYawOffset);
                        if (L.spurt > 0) {
                            Vec3d out = Gore.toWorld(p.restLocal[0] * 2, 0, p.restLocal[2] * 2, 0, 0, 0, l.renderYawOffset);
                            Blood.spray(wp.x, wp.y, wp.z, out.x, 0.6, out.z, bt, 0.5f, r.nextInt(), 0.25f);
                        } else Blood.drip(l, wp.x, wp.y, wp.z, bt, r);
                    }
                }
            } else if (L.bleed > 0 && L.bleed % 12 == 0) {
                Blood.drip(l, l.posX + (r.nextDouble() - 0.5) * l.width, l.posY + l.height * (0.3 + r.nextDouble() * 0.5), l.posZ + (r.nextDouble() - 0.5) * l.width, bt, r);
            }
            if (L.spurt > 0) L.spurt--;
        }
        if (w.getTotalWorldTime() % 100 == 0) TEX.keySet().removeIf(id -> w.getEntityByID(id) == null);
        Blood.tick(w);
        Fx.tick();
        Aim.tick();
    }

    /** Hit boxes on each ragdoll part, for aiming, hitting and harvesting. */
    private static void placeParts(EntityCorpse c, Ragdoll rd) {
        int n = Math.min(EntityCorpse.PARTS, rd.bodies.size());
        for (int i = 0; i < EntityCorpse.PARTS; i++) {
            CorpsePart p = c.parts[i];
            if (i < n) p.place(rd.bodies.get(i).box().grow(0.02));
            else {
                p.active = false;
                p.setEntityBoundingBox(new AxisAlignedBB(c.posX, c.posY, c.posZ, c.posX, c.posY, c.posZ));
            }
        }
    }

    /**
     * Walking into a body moves it (a limb swings aside, a light body slides), but it never pushes
     * back: you can't be stopped or trapped by it.
     */
    private static void pushes(World w, Ragdoll rd) {
        if (rd.bodies.isEmpty()) return;
        AxisAlignedBB all = rd.bounds();
        if (all == null) return;
        Entity view = Minecraft.getMinecraft().getRenderViewEntity();
        if (view != null && view.getDistanceSq((all.minX + all.maxX) / 2, all.minY, (all.minZ + all.maxZ) / 2) > 48 * 48) return;
        List<EntityLivingBase> near = w.getEntitiesWithinAABB(EntityLivingBase.class, all.grow(0.2));
        if (near.isEmpty()) return;
        for (EntityLivingBase e : near) {
            if (e.isDead || (e instanceof EntityPlayer && ((EntityPlayer) e).isSpectator())) continue;
            AxisAlignedBB eb = e.getEntityBoundingBox();
            double mvx = (e.posX - e.lastTickPosX) * 20, mvz = (e.posZ - e.lastTickPosZ) * 20;
            double speed = Math.sqrt(mvx * mvx + mvz * mvz);
            for (Ragdoll.Body b : rd.bodies) {
                AxisAlignedBB bb = b.box();
                if (!bb.intersects(eb)) continue;
                double dx = b.x[0] - e.posX, dz = b.x[2] - e.posZ;
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d < 1e-3) { dx = mvx; dz = mvz; d = Math.max(1e-3, speed); }
                // the part is carried along at the walker's pace, and out to the side, a little lifted
                double tx = mvx * 1.1 + dx / d * 1.6, tz = mvz * 1.1 + dz / d * 1.6;
                double jx = (tx - b.v[0]) * 0.6, jz = (tz - b.v[2]) * 0.6;
                if (jx * tx + jz * tz <= 0) continue;
                rd.impulse(b, b.x[0], b.x[1] + 0.05, b.x[2], jx, 0.9, jz, 0.08);
                rd.limp = Math.max(rd.limp, 4);
            }
        }
    }

    @SubscribeEvent
    public static void onUnload(WorldEvent.Unload e) {
        if (!e.getWorld().isRemote) return;
        for (BodyState bs : BODIES.values()) if (bs.rd != null) bs.rd.dispose();
        LIVING.clear();
        BODIES.clear();
        TEX.clear();
        NEW_BODIES.clear();
        Blood.clear();
        Fx.clear();
    }

    /** Pause menu "Clear gore": blood, loose parts and effects go from this player's game. */
    static void clearLocal() {
        Minecraft mc = Minecraft.getMinecraft();
        Blood.clear();
        Fx.clear();
        if (mc.world != null) for (Entity e : new ArrayList<>(mc.world.loadedEntityList)) if (e instanceof EntityGib) e.setDead();
        for (Living L : LIVING.values()) L.bleed = L.spurt = 0;
    }

    // ------------------------------------------------------------------ drawing living creatures

    private static EntityLivingBase leaning;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPre(RenderLivingEvent.Pre<EntityLivingBase> e) {
        if (Hooks.mods != null || leaning != null || Hooks.watchRoots != null) endRender();
        EntityLivingBase en = e.getEntity();
        try {
            Rig rig = Rig.of(en);
            if (rig != null) {
                Hooks.watchRoots = rig.rootSet();
                Hooks.watchEntity = en.getEntityId();
            }
            Living L = LIVING.get(en.getEntityId());
            if (L != null) preRender(e, L, rig);
        } catch (Throwable t) {
            endRender();
            Visceral2.LOG.error("Visceral 2: drawing a creature's gore went wrong", t);
            Debug.error("drawing a creature", t);
        }
    }

    private static void preRender(RenderLivingEvent.Pre<EntityLivingBase> e, Living L, Rig rig) {
        EntityLivingBase en = e.getEntity();
        long now = System.nanoTime();
        float dt = L.last == 0 ? 0f : Math.min(0.05f, (now - L.last) / 1e9f);
        L.last = now;
        spring(L.lean, L.leanV, dt, 90f, 8f, 0.4f);
        if (L.ang != null) {
            for (int i = 0; i < L.ang.length; i++) {
                spring(L.ang[i], L.vel[i], dt, 150f, 10f, 1.1f);
                spring(L.off[i], L.offV[i], dt, 160f, 12f, 3f);
            }
        }
        if (L.cuts.isEmpty() && !L.moving()) return;
        Map<ModelRenderer, Hooks.Mod> mods = new IdentityHashMap<>();
        if (rig != null) {
            if (L.ang != null && L.ang.length == rig.parts.size()) {
                for (int i = 0; i < L.ang.length; i++) {
                    float[] a = L.ang[i], o = L.off[i];
                    if (sum(a) + sum(o) < 1e-4) continue;
                    for (ModelRenderer mr : rig.parts.get(i).roots) {
                        Hooks.Mod m = mods.computeIfAbsent(mr, k -> new Hooks.Mod());
                        m.rx += a[0]; m.ry += a[1]; m.rz += a[2];
                        m.tx += o[0]; m.ty += o[1]; m.tz += o[2];
                    }
                }
            }
            for (Cut c : L.cuts) {
                if (c.part >= rig.parts.size()) continue;
                Rig.Part p = rig.parts.get(c.part);
                for (ModelRenderer mr : p.roots) {
                    Hooks.Mod m = mods.computeIfAbsent(mr, k -> new Hooks.Mod());
                    m.plane = c.plane;
                }
            }
            if (!mods.isEmpty() && rig.model instanceof ModelBiped) armour(e.getRenderer(), (ModelBiped) rig.model, mods);
        }
        if (!mods.isEmpty()) {
            Tex.current = BloodType.of(en);
            Hooks.mods = mods;
        }
        float ang = M.len(L.lean[0], L.lean[1], L.lean[2]);
        if (ang > 1e-3f) {
            float r = en.renderYawOffset * 0.017453292f;
            float lx = MathHelper.cos(r), lz = MathHelper.sin(r), fx = -MathHelper.sin(r), fz = MathHelper.cos(r);
            float axX = L.lean[0] * lx + L.lean[2] * fx, axY = L.lean[1], axZ = L.lean[0] * lz + L.lean[2] * fz;
            GlStateManager.pushMatrix();
            GlStateManager.translate(e.getX(), e.getY(), e.getZ());
            GlStateManager.rotate(ang * 57.29578f, axX / ang, axY / ang, axZ / ang);
            GlStateManager.translate(-e.getX(), -e.getY(), -e.getZ());
            leaning = en;
        }
    }

    /** A damped spring back to rest, with a limit. */
    private static void spring(float[] a, float[] v, float dt, float k, float c, float lim) {
        if (dt <= 0) return;
        for (int i = 0; i < 3; i++) {
            v[i] += (-k * a[i] - c * v[i]) * dt;
            a[i] += v[i] * dt;
            if (a[i] > lim) { a[i] = lim; v[i] = Math.min(0, v[i]); }
            if (a[i] < -lim) { a[i] = -lim; v[i] = Math.max(0, v[i]); }
            if (Math.abs(a[i]) < 1e-5f && Math.abs(v[i]) < 1e-4f) { a[i] = 0; v[i] = 0; }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPost(RenderLivingEvent.Post<EntityLivingBase> e) {
        endRender();
    }

    private static void endRender() {
        Hooks.reset();
        if (leaning != null) {
            leaning = null;
            GlStateManager.popMatrix();
        }
    }

    // armour (and other biped layers) follows the body's cuts and reactions
    private static Field layersField;
    private static boolean layersLooked;
    private static final Map<Class<?>, List<Field>> MODEL_FIELDS = new HashMap<>();

    private static void armour(RenderLivingBase<?> r, ModelBiped main, Map<ModelRenderer, Hooks.Mod> mods) {
        if (!layersLooked) {
            layersLooked = true;
            try {
                layersField = ObfuscationReflectionHelper.findField(RenderLivingBase.class, "field_177097_h");
            } catch (Throwable t) {
                layersField = null;
            }
        }
        if (layersField == null) return;
        List<?> layers;
        try {
            layers = (List<?>) layersField.get(r);
        } catch (Throwable t) {
            return;
        }
        if (layers == null) return;
        ModelRenderer[] mainParts = {main.bipedHead, main.bipedHeadwear, main.bipedBody, main.bipedRightArm, main.bipedLeftArm, main.bipedRightLeg, main.bipedLeftLeg};
        for (Object layer : layers) {
            for (ModelBase mb : layerModels(layer)) {
                if (!(mb instanceof ModelBiped) || mb == main) continue;
                ModelBiped b = (ModelBiped) mb;
                ModelRenderer[] parts = {b.bipedHead, b.bipedHeadwear, b.bipedBody, b.bipedRightArm, b.bipedLeftArm, b.bipedRightLeg, b.bipedLeftLeg};
                for (int i = 0; i < parts.length; i++) {
                    Hooks.Mod m = mods.get(mainParts[i]);
                    if (m == null || parts[i] == null || mods.containsKey(parts[i])) continue;
                    Hooks.Mod copy = new Hooks.Mod();
                    copy.rx = m.rx; copy.ry = m.ry; copy.rz = m.rz; copy.tx = m.tx; copy.ty = m.ty; copy.tz = m.tz;
                    copy.plane = m.plane;
                    copy.caps = false;
                    mods.put(parts[i], copy);
                }
            }
        }
    }

    private static List<ModelBase> layerModels(Object layer) {
        List<Field> fs = MODEL_FIELDS.get(layer.getClass());
        if (fs == null) {
            fs = new ArrayList<>();
            for (Class<?> c = layer.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (ModelBase.class.isAssignableFrom(f.getType()) && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        try { f.setAccessible(true); fs.add(f); } catch (Throwable ignored) { }
                    }
                }
            }
            MODEL_FIELDS.put(layer.getClass(), fs);
        }
        List<ModelBase> out = new ArrayList<>();
        for (Field f : fs) {
            try {
                Object o = f.get(layer);
                if (o instanceof ModelBase) out.add((ModelBase) o);
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ drawing blood and effects

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderWorldFirst(RenderWorldLastEvent e) {
        endRender();
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderWorld(RenderWorldLastEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null) return;
        Entity view = mc.getRenderViewEntity();
        if (view == null) return;
        long t0 = System.nanoTime();
        float pt = e.getPartialTicks();
        double cx = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double cy = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        double cz = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;
        guard("drawing blood", () -> Blood.render(mc.world, pt, cx, cy, cz));
        guard("drawing effects", () -> Fx.render(pt, cx, cy, cz));
        guard("drawing debug", () -> Debug.renderWorld(pt, cx, cy, cz));
        Debug.frameNanos = (Debug.frameNanos * 15 + (System.nanoTime() - t0)) / 16;
    }

    @SubscribeEvent
    public static void onCamera(EntityViewRenderEvent.CameraSetup e) {
        float[] s = Fx.shakeAngles();
        if (s == null) return;
        e.setPitch(e.getPitch() + s[0]);
        e.setYaw(e.getYaw() + s[1]);
        e.setRoll(e.getRoll() + s[2]);
    }
}
