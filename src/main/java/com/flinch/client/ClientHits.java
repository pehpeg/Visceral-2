package com.flinch.client;

import com.flinch.FConfig;
import com.flinch.common.Net;
import com.flinch.common.Weapon;
import com.flinch.client.Rig.Part;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBox;
import net.minecraft.client.renderer.entity.RenderLivingBase;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Hits arriving from the server wait for the creature's next draw; that draw records where each of its parts is,
 * the blow's line is followed through them to find the part it struck, and the reaction starts. Creatures that
 * aren't reacting cost nothing.
 */
public final class ClientHits {

    private ClientHits() {
    }

    static final Map<Integer, Reaction> REACTIONS = new HashMap<>();
    private static final Map<Integer, List<Pending>> PENDING = new HashMap<>();
    /** creatures whose models aren't made of Minecraft's parts: the whole creature tilts away from the blow */
    static final Map<Integer, Tilt> TILTS = new HashMap<>();
    private static int tiltPushed = Integer.MIN_VALUE;

    static final class Tilt {
        float ax, az, vx, vz;
        long last = System.nanoTime();

        void advance() {
            long now = System.nanoTime();
            float dt = Math.min(0.05f, (now - last) / 1e9f);
            last = now;
            float k = (float) FConfig.recovery * 0.6f, c = 2 * (float) Math.sqrt(k) * 0.6f;
            for (int i = 0; i < 4; i++) {
                float h = dt / 4;
                vx += (-k * ax - c * vx) * h;
                vz += (-k * az - c * vz) * h;
                ax = Math.max(-0.4f, Math.min(0.4f, ax + vx * h));
                az = Math.max(-0.4f, Math.min(0.4f, az + vz * h));
            }
        }

        boolean settled() {
            return Math.abs(ax) + Math.abs(az) + Math.abs(vx) + Math.abs(vz) < 1e-3f;
        }
    }

    /** the last hits placed, for the debug screen and the test */
    static final List<String> LOG = new ArrayList<>();

    private static final class Pending {
        Net.Hit hit;
        long at = System.nanoTime();
    }

    static int received, dropped;
    static String lastDrop = "";

    static void onHit(Net.Hit h) {
        received++;
        if (!FConfig.enabled || Parts.broken()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null) return;
        Entity e = mc.world.getEntityByID(h.entity);
        if (!(e instanceof EntityLivingBase) || !wanted((EntityLivingBase) e)) { dropped++; lastDrop = e == null ? "no entity " + h.entity : "not wanted"; return; }
        Pending p = new Pending();
        p.hit = h;
        PENDING.computeIfAbsent(h.entity, k -> new ArrayList<>()).add(p);
    }

    static boolean wanted(EntityLivingBase e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (e instanceof EntityPlayer && !FConfig.players) return false;
        if (mc.getRenderViewEntity() != null && e.getDistanceSq(mc.getRenderViewEntity()) > FConfig.maxDistance * FConfig.maxDistance) return false;
        if (FConfig.exclude.length > 0) {
            ResourceLocation id = EntityList.getKey(e);
            if (id != null && FConfig.excluded(id.toString())) return false;
        }
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPre(RenderLivingEvent.Pre<?> ev) {
        Parts.ctx = null;
        tiltPushed = Integer.MIN_VALUE;
        if (!FConfig.enabled || Parts.broken()) return;
        EntityLivingBase e = ev.getEntity();
        int id = e.getEntityId();
        Tilt tilt = TILTS.get(id);
        if (tilt != null) {
            tilt.advance();
            float ang = (float) Math.sqrt(tilt.ax * tilt.ax + tilt.az * tilt.az);
            if (ang > 1e-4f) {
                net.minecraft.client.renderer.GlStateManager.pushMatrix();
                net.minecraft.client.renderer.GlStateManager.translate(ev.getX(), ev.getY(), ev.getZ());
                net.minecraft.client.renderer.GlStateManager.rotate((float) Math.toDegrees(ang), tilt.ax / ang, 0, tilt.az / ang);
                net.minecraft.client.renderer.GlStateManager.translate(-ev.getX(), -ev.getY(), -ev.getZ());
                tiltPushed = id;
            }
        }
        Reaction r = REACTIONS.get(id);
        List<Pending> pend = PENDING.get(id);
        if (r == null && pend == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null && e == mc.player) return;   // the player in the inventory screen
        RenderLivingBase<?> rl = ev.getRenderer();
        Rig rig = Rig.of(rl.getMainModel(), e);
        if (rig == null) {
            REACTIONS.remove(id);
            List<Pending> left = PENDING.remove(id);
            if (left != null) for (Pending p : left) tiltFor(e, p.hit);
            return;
        }
        if (r != null && r.rig != rig) {
            REACTIONS.remove(id);
            r = null;
        }
        Parts.Ctx c = new Parts.Ctx();
        c.e = e;
        c.rig = rig;
        c.r = r;
        c.view = Parts.modelview();
        float pt = ev.getPartialRenderTick();
        c.ox = e.lastTickPosX + (e.posX - e.lastTickPosX) * pt - ev.getX();
        c.oy = e.lastTickPosY + (e.posY - e.lastTickPosY) * pt - ev.getY();
        c.oz = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * pt - ev.getZ();
        c.capture = pend != null;
        if (r != null) r.advance();
        Parts.ctx = c;
    }

    /** A hit on a creature without a model of parts: it tilts away from the blow, about its feet. */
    private static void tiltFor(EntityLivingBase e, Net.Hit h) {
        Tilt t = TILTS.computeIfAbsent(e.getEntityId(), k -> new Tilt());
        float hl = (float) Math.sqrt(h.dx * h.dx + h.dz * h.dz);
        if (hl < 1e-4f) return;
        Weapon w = Weapon.of(h.weapon);
        float mass = Math.max(0.3f, e.width * e.width * e.height / 0.65f);
        float push = h.force * w.lean * 0.12f * (float) FConfig.bodyFollow * (float) FConfig.strength / (float) Math.sqrt(mass);
        // the top goes the way the blow travels: turn about up x direction
        t.vx += h.dz / hl * push;
        t.vz += -h.dx / hl * push;
        LOG.add(String.format("%s: whole body tilted by %s, force %.1f (its model isn't made of parts)", e.getName(), w.name().toLowerCase(), h.force));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPost(RenderLivingEvent.Post<?> ev) {
        if (tiltPushed == ev.getEntity().getEntityId()) {
            net.minecraft.client.renderer.GlStateManager.popMatrix();
            tiltPushed = Integer.MIN_VALUE;
        }
        Parts.Ctx c = Parts.ctx;
        Parts.ctx = null;
        Parts.unwind();
        if (c == null || c.e != ev.getEntity()) return;
        if (!c.capture || c.modelEye == null) return;
        List<Pending> pend = PENDING.remove(c.e.getEntityId());
        if (pend == null) return;
        for (Pending p : pend) place(c, p.hit);
    }

    /** Follows the blow through the parts as just drawn, and starts the reaction. */
    private static void place(Parts.Ctx c, Net.Hit h) {
        EntityLivingBase e = c.e;
        float[] dirW = Mat.norm(new float[]{h.dx, h.dy, h.dz});
        float[] oRender = {(float) (e.posX + h.ox - c.ox), (float) (e.posY + h.oy - c.oy), (float) (e.posZ + h.oz - c.oz)};
        float[] oEye = Mat.point(c.view, oRender[0], oRender[1], oRender[2]);
        float[] dEye = Mat.dir(c.view, dirW[0], dirW[1], dirW[2]);
        Part best = null;
        float bestT = Float.MAX_VALUE;
        for (Parts.Cap cap : c.caps) {
            if (cap.part.mr.cubeList == null || cap.part.mr.isHidden || !cap.part.mr.showModel) continue;
            float[] inv = Mat.invert(cap.frame);
            float[] lo = Mat.point(inv, oEye[0], oEye[1], oEye[2]);
            float[] ld = Mat.dir(inv, dEye[0], dEye[1], dEye[2]);
            for (ModelBox b : cap.part.mr.cubeList) {
                float t = slab(lo, ld, b.posX1 * cap.scale, b.posY1 * cap.scale, b.posZ1 * cap.scale, b.posX2 * cap.scale, b.posY2 * cap.scale, b.posZ2 * cap.scale);
                if (t >= 0 && t < bestT) { bestT = t; best = cap.part; }
            }
        }
        float[] modelInv = Mat.invert(c.modelEye);
        float s = 1f / c.scale;
        float[] oModel = Mat.scale(Mat.point(modelInv, oEye[0], oEye[1], oEye[2]), s);
        float[] dModel = Mat.norm(Mat.dir(modelInv, dEye[0], dEye[1], dEye[2]));
        float[] at;
        String how;
        if (best != null) {
            float[] pEye = Mat.add(oEye, Mat.scale(dEye, bestT));
            at = Mat.scale(Mat.point(modelInv, pEye[0], pEye[1], pEye[2]), s);
            how = "struck";
        } else {
            // the line passes beside the model (lag, a big hitbox): the part nearest to it
            float bestD = Float.MAX_VALUE;
            at = null;
            for (Part p : c.rig.parts) {
                if (p.vol <= 0 || p.leader != null || p.role == Rig.Role.NONE || !p.drawn) continue;
                float[] toC = Mat.sub(p.centre, oModel);
                float along = Mat.dot(toC, dModel);
                float[] q = Mat.add(oModel, Mat.scale(dModel, along));
                float dd = Mat.len(Mat.sub(p.centre, q));
                if (dd < bestD) { bestD = dd; best = p; at = q; }
            }
            if (best == null) return;
            how = "nearest";
        }
        Reaction r = REACTIONS.get(e.getEntityId());
        if (r == null) {
            r = new Reaction(c.rig);
            REACTIONS.put(e.getEntityId(), r);
        }
        Weapon w = Weapon.of(h.weapon);
        // standing: Minecraft's onGround isn't kept for other creatures on this side, so look under its feet too
        boolean standing = e.onGround || !e.world.getCollisionBoxes(e, e.getEntityBoundingBox().offset(0, -0.3, 0)).isEmpty();
        r.hit(best, at, dModel, dirW, h.force, w, h.crit, standing);
        String line = String.format("%s: %s %s (%s) by %s, force %.1f%s  [at %.1f %.1f %.1f, from %.1f %.1f %.1f dir %.2f %.2f %.2f]", e.getName(), how, best.name, best.lead().role.name().toLowerCase(),
                w.name().toLowerCase(), h.force, h.crit ? ", critical" : "", at[0], at[1], at[2], oModel[0], oModel[1], oModel[2], dModel[0], dModel[1], dModel[2]);
        StringBuilder sb = new StringBuilder(line);
        for (Parts.Cap cap : c.caps) {
            if (cap.part.mr.cubeList == null || cap.part.mr.cubeList.isEmpty()) continue;
            ModelBox b = cap.part.mr.cubeList.get(0);
            float[] pe = Mat.point(cap.frame, (b.posX1 + b.posX2) / 2 * cap.scale, (b.posY1 + b.posY2) / 2 * cap.scale, (b.posZ1 + b.posZ2) / 2 * cap.scale);
            float[] pm = Mat.scale(Mat.point(modelInv, pe[0], pe[1], pe[2]), s);
            sb.append(String.format(" | %s %.1f %.1f %.1f", cap.part.name, pm[0], pm[1], pm[2]));
        }
        line = sb.toString();
        LOG.add(line);
        while (LOG.size() > 400) LOG.remove(0);
    }

    /** where a ray first enters a box (or -1) */
    private static float slab(float[] o, float[] d, float x1, float y1, float z1, float x2, float y2, float z2) {
        float tmin = -Float.MAX_VALUE, tmax = Float.MAX_VALUE;
        float[] lo = {Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2)}, hi = {Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2)};
        for (int a = 0; a < 3; a++) {
            if (Math.abs(d[a]) < 1e-9f) {
                if (o[a] < lo[a] || o[a] > hi[a]) return -1;
            } else {
                float t1 = (lo[a] - o[a]) / d[a], t2 = (hi[a] - o[a]) / d[a];
                tmin = Math.max(tmin, Math.min(t1, t2));
                tmax = Math.min(tmax, Math.max(t1, t2));
            }
        }
        if (tmax < Math.max(tmin, 0)) return -1;
        return Math.max(tmin, 0);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent ev) {
        if (ev.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null) {
            REACTIONS.clear();
            PENDING.clear();
            return;
        }
        long now = System.nanoTime();
        PENDING.values().removeIf(l -> {
            l.removeIf(p -> now - p.at > 1_000_000_000L);
            return l.isEmpty();
        });
        TILTS.entrySet().removeIf(en -> {
            Entity te = mc.world.getEntityByID(en.getKey());
            return te == null || te.isDead || (en.getValue().settled() && System.nanoTime() - en.getValue().last > 2_000_000_000L);
        });
        Iterator<Map.Entry<Integer, Reaction>> it = REACTIONS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Reaction> en = it.next();
            Entity e = mc.world.getEntityByID(en.getKey());
            Reaction r = en.getValue();
            if (e == null || e.isDead || r.settled() || (now - r.last) > 5_000_000_000L) it.remove();
        }
    }
}
