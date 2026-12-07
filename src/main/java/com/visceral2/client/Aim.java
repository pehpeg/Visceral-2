package com.visceral2.client;

import com.visceral2.common.Gore;
import com.visceral2.common.Net;
import com.visceral2.server.CorpsePart;
import com.visceral2.server.EntityCorpse;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;

/**
 * Which part of the creature (or body) under the crosshair you're aiming at, found against its real
 * model as it stands, and told to the server so your hit lands on that part.
 */
final class Aim {
    private Aim() {}

    static int lastEntity = -1;
    static Gore.Target last;
    static Vec3d lastPoint;
    static AxisAlignedBB lastBox;
    static String lastDescription = "-";
    private static long lastTime;
    private static int sentEntity = -1, sentGroup = -2, sinceSent;

    /** The part you were aiming at on this creature (within the last half second), or null. */
    static Gore.Target targetFor(Entity e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (last == null || lastEntity != e.getEntityId() || mc.world == null || mc.world.getTotalWorldTime() - lastTime > 10) return null;
        return last;
    }

    static void tick() {
        Minecraft mc = Minecraft.getMinecraft();
        lastBox = null;
        if (mc.player == null || mc.objectMouseOver == null || mc.objectMouseOver.typeOfHit != RayTraceResult.Type.ENTITY) return;
        Entity t = mc.objectMouseOver.entityHit;
        if (t instanceof CorpsePart) t = ((CorpsePart) t).body;
        Vec3d eye = mc.player.getPositionEyes(1f), look = mc.player.getLook(1f);
        Gore.Target at = null;
        if (t instanceof EntityCorpse) at = body((EntityCorpse) t, eye, look);
        else if (t instanceof EntityLivingBase) at = living((EntityLivingBase) t, eye, look);
        if (at == null) return;
        last = at;
        lastEntity = t.getEntityId();
        lastTime = mc.world.getTotalWorldTime();
        lastDescription = "part " + at.group + " (" + (at.role == Gore.HEAD ? "head" : at.role == Gore.CORE ? "body" : at.role == Gore.LIMB ? "limb" : "other") + ")";
        sinceSent++;
        if (t.getEntityId() == sentEntity && at.group == sentGroup && sinceSent < 5) return;
        sentEntity = t.getEntityId();
        sentGroup = at.group;
        sinceSent = 0;
        Net.Aim m = new Net.Aim();
        m.entity = t.getEntityId();
        m.at.copy(at);
        Net.CH.sendToServer(m);
    }

    private static Gore.Target living(EntityLivingBase e, Vec3d eye, Vec3d look) {
        Rig.Pose pose = Rig.pose(e, 1f);
        if (pose == null) return null;
        ClientGore.Living L = ClientGore.LIVING.get(e.getEntityId());
        double best = Double.MAX_VALUE;
        int bi = -1;
        for (Rig.Part p : pose.rig.parts) {
            if (L != null && L.cut(p.index)) continue;
            double tt = hitPart(pose, p, eye, look);
            if (tt >= 0 && tt < best) { best = tt; bi = p.index; }
        }
        if (bi < 0) {
            // the crosshair is on the creature but between its parts: the part nearest the line of sight
            double bd = Double.MAX_VALUE;
            for (Rig.Part p : pose.rig.parts) {
                if (L != null && L.cut(p.index)) continue;
                float[] c = M.apply(pose.mats[p.index], p.cx, p.cy, p.cz);
                Vec3d pc = new Vec3d(pose.x + c[0], pose.y + c[1], pose.z + c[2]);
                double t = Math.max(0, pc.subtract(eye).dotProduct(look));
                double d = eye.add(look.scale(t)).squareDistanceTo(pc) / Math.max(1e-3, Math.cbrt(p.vol));
                if (d < bd) { bd = d; bi = p.index; best = t; }
            }
            if (bi < 0) return null;
        }
        Vec3d hp = eye.add(look.scale(best));
        lastPoint = hp;
        Rig.Part part = pose.rig.parts.get(bi);
        lastBox = partBox(pose, part);
        return target(part, hp, e.posX, e.posY, e.posZ, pose.yaw);
    }

    private static double hitPart(Rig.Pose pose, Rig.Part p, Vec3d eye, Vec3d look) {
        float[] inv = M.inverse(pose.mats[p.index]);
        float[] o = M.apply(inv, (float) (eye.x - pose.x), (float) (eye.y - pose.y), (float) (eye.z - pose.z));
        float[] d = M.applyDir(inv, (float) look.x, (float) look.y, (float) look.z);
        return slab(o, d, p.minP[0] * M.S, p.minP[1] * M.S, p.minP[2] * M.S, p.maxP[0] * M.S, p.maxP[1] * M.S, p.maxP[2] * M.S);
    }

    private static AxisAlignedBB partBox(Rig.Pose pose, Rig.Part p) {
        double x0 = 1e9, y0 = 1e9, z0 = 1e9, x1 = -1e9, y1 = -1e9, z1 = -1e9;
        for (int i = 0; i < 8; i++) {
            float[] c = M.apply(pose.mats[p.index], ((i & 1) == 0 ? p.minP[0] : p.maxP[0]) * M.S, ((i & 2) == 0 ? p.minP[1] : p.maxP[1]) * M.S, ((i & 4) == 0 ? p.minP[2] : p.maxP[2]) * M.S);
            x0 = Math.min(x0, c[0]); y0 = Math.min(y0, c[1]); z0 = Math.min(z0, c[2]);
            x1 = Math.max(x1, c[0]); y1 = Math.max(y1, c[1]); z1 = Math.max(z1, c[2]);
        }
        return new AxisAlignedBB(pose.x + x0, pose.y + y0, pose.z + z0, pose.x + x1, pose.y + y1, pose.z + z1);
    }

    private static Gore.Target body(EntityCorpse c, Vec3d eye, Vec3d look) {
        ClientGore.BodyState bs = ClientGore.BODIES.get(c.getEntityId());
        if (bs == null || bs.rd == null) return null;
        double best = Double.MAX_VALUE;
        Ragdoll.Body bb = null;
        for (Ragdoll.Body b : bs.rd.bodies) {
            if (b.part == null) continue;
            // world -> part space: p = c + lin^-1 R^T (w - x)
            float[] lin4 = {b.lin[0], b.lin[1], b.lin[2], 0, b.lin[3], b.lin[4], b.lin[5], 0, b.lin[6], b.lin[7], b.lin[8], 0, 0, 0, 0, 1};
            float[] li = M.inverse(lin4);
            double[] qc = M.qConj(b.q);
            double[] ro = M.qRot(qc, eye.x - b.x[0], eye.y - b.x[1], eye.z - b.x[2]);
            double[] rd = M.qRot(qc, look.x, look.y, look.z);
            float[] o = M.applyDir(li, (float) ro[0], (float) ro[1], (float) ro[2]);
            float[] d = M.applyDir(li, (float) rd[0], (float) rd[1], (float) rd[2]);
            Rig.Part p = b.part;
            o[0] += p.cx; o[1] += p.cy; o[2] += p.cz;
            double tt = slab(o, d, p.minP[0] * M.S, p.minP[1] * M.S, p.minP[2] * M.S, p.maxP[0] * M.S, p.maxP[1] * M.S, p.maxP[2] * M.S);
            if (tt >= 0 && tt < best) { best = tt; bb = b; }
        }
        if (bb == null) {
            // on its hit box but not on a part: the nearest part
            RayTraceResult r = Minecraft.getMinecraft().objectMouseOver;
            Vec3d hv = r.hitVec != null ? r.hitVec : eye.add(look.scale(2));
            bb = bs.rd.nearest(hv.x, hv.y, hv.z);
            if (bb == null || bb.part == null) return null;
            best = hv.distanceTo(eye);
        }
        Vec3d hp = eye.add(look.scale(best));
        lastPoint = hp;
        lastBox = bb.box();
        return target(bb.part, hp, c.posX, c.posY, c.posZ, c.bodyYaw);
    }

    private static Gore.Target target(Rig.Part p, Vec3d hp, double ex, double ey, double ez, float yaw) {
        Gore.Target at = new Gore.Target();
        at.group = p.index;
        at.role = p.role;
        at.side = p.side;
        at.upper = p.upper;
        float[] l = Gore.toLocal(hp.x, hp.y, hp.z, ex, ey, ez, yaw);
        at.lx = l[0]; at.ly = l[1]; at.lz = l[2];
        return at;
    }

    /** Where a ray first enters a box (as a multiple of d), or -1. */
    private static double slab(float[] o, float[] d, float x0, float y0, float z0, float x1, float y1, float z1) {
        double tmin = 0, tmax = 8;
        float[] lo = {x0, y0, z0}, hi = {x1, y1, z1};
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-7) {
                if (o[i] < lo[i] || o[i] > hi[i]) return -1;
                continue;
            }
            double a = (lo[i] - o[i]) / d[i], b = (hi[i] - o[i]) / d[i];
            if (a > b) { double s = a; a = b; b = s; }
            tmin = Math.max(tmin, a);
            tmax = Math.min(tmax, b);
            if (tmin > tmax) return -1;
        }
        return tmin;
    }

    /** For the test: what the ray hits on each part. */
    static String debug(EntityLivingBase e) {
        Minecraft mc = Minecraft.getMinecraft();
        Vec3d eye = mc.player.getPositionEyes(1f), look = mc.player.getLook(1f);
        Rig.Pose pose = Rig.pose(e, 1f);
        if (pose == null) return "no pose";
        StringBuilder b = new StringBuilder("mouse=" + (mc.objectMouseOver == null ? "null" : mc.objectMouseOver.typeOfHit + "/" + (mc.objectMouseOver.entityHit == null ? "-" : mc.objectMouseOver.entityHit.getEntityId())));
        for (Rig.Part p : pose.rig.parts) b.append(String.format(" [%d %s t=%.2f]", p.index, p.role, hitPart(pose, p, eye, look)));
        return b.toString();
    }
}
