package com.flinch.client;

import com.flinch.FConfig;
import com.flinch.common.Weapon;
import com.flinch.client.Rig.Part;
import com.flinch.client.Rig.Role;
import net.minecraft.entity.EntityLivingBase;

/**
 * One creature's reaction: a spring on every moving part (how far it's turned off its pose, and how fast), a lean
 * and twist of the whole body about its hips, and its feet held where they stood while a hit pushes it, stepping to
 * catch up. Only what's drawn changes: the creature's position and hitbox stay Minecraft's.
 */
final class Reaction {

    private static final float GAIN = 40f;

    final Rig rig;
    final float[] rot, vel, target;
    float leanX, leanZ, twist, vLeanX, vLeanZ, vTwist;
    float sinceHit = 99, hitStop, lastDt;
    long last = System.nanoTime();

    // feet
    final float[][] planted, from, to;
    final float[] stepT;
    final boolean[] stepping;
    final float[] legAngles;
    float plantW;
    final float[][] kick;
    /** standing when hit (knockback lifts it off the ground for a moment: its feet stay down) */
    boolean grounded;

    Reaction(Rig rig) {
        this.rig = rig;
        int n = rig.parts.size();
        rot = new float[n * 3];
        vel = new float[n * 3];
        target = new float[n * 3];
        int l = rig.legs.size();
        planted = new float[l][];
        from = new float[l][];
        to = new float[l][];
        stepT = new float[l];
        stepping = new boolean[l];
        legAngles = new float[l * 3];
        kick = new float[l][3];
    }

    static float limit(Role r) {
        switch (r) {
            case CORE: return 0.6f;
            case HEAD: return 1.0f;
            case ARM: return 1.5f;
            case CHAIN: return 1.0f;
            default: return 0.8f;
        }
    }

    static float damping(Role r) {
        switch (r) {
            case CORE: return 0.6f;
            case HEAD: return 0.75f;
            case ARM: return 0.8f;
            case CHAIN: return 0.5f;
            default: return 0.7f;
        }
    }

    /** how strongly a blow turns each kind of part (heads and bodies are heavy and need more to show) */
    static float gainOf(Role r) {
        switch (r) {
            case HEAD: return 3.5f;
            case CORE: return 2.5f;
            case LEG: return 1.8f;
            case CHAIN: return 1.3f;
            default: return 1f;
        }
    }

    static float bodyShare(Role r) {
        switch (r) {
            case CORE: return 1f;
            case HEAD: return 0.18f;
            case ARM: return 0.07f;
            case LEG: return 0.15f;
            case CHAIN: return 0.1f;
            default: return 0.1f;
        }
    }

    /** Moves time on: springs settle, the lean recovers. */
    void advance() {
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        if (hitStop > 0) {
            hitStop -= dt;
            dt *= 0.05f;
        }
        lastDt = dt;
        sinceHit += dt;
        if (dt <= 0) return;
        float k = (float) FConfig.recovery;
        int steps = 4;
        float h = dt / steps;
        for (int s = 0; s < steps; s++) {
            // the whole body
            float kl = k * 0.6f, cl = 2 * (float) Math.sqrt(kl) * 0.6f;
            vLeanX += (-kl * leanX - cl * vLeanX) * h;
            vLeanZ += (-kl * leanZ - cl * vLeanZ) * h;
            float kt = k * 0.5f, ct = 2 * (float) Math.sqrt(kt) * 0.7f;
            vTwist += (-kt * twist - ct * vTwist) * h;
            leanX = clamp(leanX + vLeanX * h, 0.45f);
            leanZ = clamp(leanZ + vLeanZ * h, 0.45f);
            twist = clamp(twist + vTwist * h, 0.6f);
            // each part
            for (Part p : rig.parts) {
                if (p.leader != null || p.role == Role.NONE) continue;
                int i = p.index * 3;
                // arms keep hanging while the body leans, the head stays a little steadier
                float f = 1 - (float) Math.exp(-h * 7);
                if (p.role == Role.ARM) {
                    target[i] += (-leanX * 0.8f - target[i]) * f;
                    target[i + 2] += (-leanZ * 0.8f - target[i + 2]) * f;
                } else if (p.role == Role.HEAD) {
                    target[i] += (-leanX * 0.4f - target[i]) * f;
                    target[i + 1] += (-twist * 0.3f - target[i + 1]) * f;
                    target[i + 2] += (-leanZ * 0.4f - target[i + 2]) * f;
                }
                float c = 2 * (float) Math.sqrt(k) * damping(p.role);
                float lim = limit(p.role);
                for (int a = 0; a < 3; a++) {
                    vel[i + a] += (-k * (rot[i + a] - target[i + a]) - c * vel[i + a]) * h;
                    rot[i + a] += vel[i + a] * h;
                    float lo = target[i + a] - lim, hi = target[i + a] + lim;
                    if (rot[i + a] > hi) { rot[i + a] = hi; vel[i + a] *= -0.3f; }
                    if (rot[i + a] < lo) { rot[i + a] = lo; vel[i + a] *= -0.3f; }
                }
            }
        }
    }

    boolean leaning() {
        return Math.abs(leanX) + Math.abs(leanZ) + Math.abs(twist) > 1e-4f;
    }

    /** Nothing left to show: can be dropped. */
    boolean settled() {
        if (sinceHit < 1.5f || plantW > 0.001f) return false;
        if (leaning() || Math.abs(vLeanX) + Math.abs(vLeanZ) + Math.abs(vTwist) > 1e-3f) return false;
        for (int i = 0; i < rot.length; i++) if (Math.abs(rot[i] - target[i]) > 1e-3f || Math.abs(vel[i]) > 1e-3f) return false;
        return true;
    }

    /**
     * A blow: part struck (null = the body), where (model space, pixels), its direction (model space, unit, and the
     * world's for the feet), force, kind.
     */
    void hit(Part struck, float[] at, float[] dir, float[] worldDir, float force, Weapon w, boolean crit, boolean onGround) {
        if (sinceHit > 0.6f) grounded = onGround;
        else grounded |= onGround;
        Part p = struck == null ? rig.core : struck.lead();
        float shove = force * w.shove * (float) FConfig.strength;
        float[] f = Mat.scale(dir, shove);
        if (p.role == Role.LEG) push(p, Mat.cross(Mat.sub(at, p.pivot), f), 0.5f);
        if (p.role != Role.LEG) {
            float[] tau = Mat.cross(Mat.sub(at, p.pivot), f);
            push(p, tau, 1f);
            if (p.role == Role.CORE) {
                // the head and arms whip the other way, tails and necks trail
                for (Part o : rig.parts) {
                    if (o.leader != null || o == p) continue;
                    boolean onBody = o.parent == null || o.parent.lead() == p;
                    if (!onBody) continue;
                    if (o.role == Role.HEAD) push(o, tau, -0.35f);
                    else if (o.role == Role.ARM) push(o, tau, -0.2f);
                    else if (o.role == Role.CHAIN) push(o, tau, -0.5f);
                }
            } else {
                float s = 0.4f;
                for (Part a = p.parent; a != null; a = a.parent) {
                    Part la = a.lead();
                    if (la.role == Role.NONE || la.role == Role.LEG) continue;
                    push(la, tau, la.role == Role.CORE ? Math.min(s, 0.35f) : s);
                    s *= 0.4f;
                    if (s < 0.02f) break;
                }
                if (p.parent == null && rig.core != p) push(rig.core, tau, 0.25f);
                for (Part kid : p.kids) if (kid.leader == null && kid.role != Role.NONE) push(kid, tau, -0.3f);
            }
        } else {
            // a leg: its foot is knocked out and has to step back under
            int li = rig.legs.indexOf(p);
            if (li >= 0) {
                float hx = worldDir[0], hz = worldDir[2], hl = (float) Math.sqrt(hx * hx + hz * hz);
                if (hl > 1e-4f) {
                    float d = Math.min(0.35f, shove * 0.02f);
                    kick[li][0] += hx / hl * d;
                    kick[li][2] += hz / hl * d;
                }
            }
        }
        // the whole body: fully for the chest, a little for the rest
        float share = bodyShare(p.role) * (float) FConfig.bodyFollow;
        float[] tb = Mat.cross(Mat.sub(at, rig.leanPivot), f);
        float gb = 60f / (rig.mass * (rig.height * rig.height * 0.5f + 16f));
        vLeanX += tb[0] * gb * share * w.lean;
        vLeanZ += tb[2] * gb * share * w.lean;
        vTwist += tb[1] * gb * share * w.twist * 1.5f;
        if (FConfig.hitStop && shove > 13f) hitStop = crit ? 0.08f : 0.05f;
        sinceHit = 0;
    }

    private void push(Part p, float[] tauModel, float share) {
        if (p == null || p.role == Role.NONE) return;
        float[] tl = Mat.untilt(p.parentFrame, tauModel);
        float g = GAIN * gainOf(p.role) * share / (p.mass * (p.length * p.length + 16f));
        int i = p.index * 3;
        for (int a = 0; a < 3; a++) vel[i + a] = clamp(vel[i + a] + tl[a] * g, 40f);
    }

    // ------------------------------------------------------------------ feet

    /**
     * Where each foot goes this frame. m2w takes model pixels to world blocks (for this frame's draw);
     * results go to legAngles (absolute angles for each leg) with weight plantW.
     */
    void feet(EntityLivingBase e, float[] m2w) {
        boolean can = FConfig.plantedFeet && rig.legs.size() > 2 && grounded && !e.isRiding() && !e.isInWater() && !e.isElytraFlying();
        boolean anyStep = false;
        for (boolean b : stepping) anyStep |= b;
        boolean active = can && (sinceHit < 0.55f || anyStep);
        float dt = lastDt;
        plantW += ((active ? 1f : 0f) - plantW) * (1 - (float) Math.exp(-dt * (active ? 25 : 7)));
        if (!can || (!active && plantW < 0.01f)) {
            plantW = active ? plantW : 0;
            for (int i = 0; i < planted.length; i++) { planted[i] = null; stepping[i] = false; kick[i][0] = kick[i][2] = 0; }
            return;
        }
        float[] w2m = Mat.invert(m2w);
        float pxToBlocks = Mat.len(Mat.dir(m2w, 0, 1, 0));
        float[] lean = leanMatrix();
        float[] unlean = Mat.invert(lean);
        for (int i = 0; i < rig.legs.size(); i++) {
            Part leg = rig.legs.get(i);
            float[] stance = Mat.point(m2w, leg.tip[0], leg.tip[1], leg.tip[2]);
            if (planted[i] == null) planted[i] = stance.clone();
            float reach = leg.length * pxToBlocks;
            for (int a = 0; a < 3; a += 2) {
                planted[i][a] += kick[i][a];
                kick[i][a] = 0;
            }
            if (stepping[i]) {
                stepT[i] += dt / (0.15f * (float) Math.sqrt(Math.max(0.3f, reach / 0.75f)));
                // a foot lands where the body is going, not where it was
                to[i] = new float[]{stance[0] + (float) e.motionX * 3f, stance[1], stance[2] + (float) e.motionZ * 3f};
                if (stepT[i] >= 1) {
                    stepT[i] = 1;
                    stepping[i] = false;
                    planted[i] = to[i].clone();
                } else {
                    float t = stepT[i], s = t * t * (3 - 2 * t);
                    for (int a = 0; a < 3; a++) planted[i][a] = from[i][a] + (to[i][a] - from[i][a]) * s;
                    planted[i][1] += (float) Math.sin(Math.PI * t) * reach * 0.2f;
                }
            } else {
                float[] hip = Mat.point(m2w, leg.pivot[0], leg.pivot[1], leg.pivot[2]);
                float off = dist(planted[i], stance);
                boolean over = dist(planted[i], hip) > reach * 1.08f;
                boolean otherGroupStepping = false;
                for (int j = 0; j < stepping.length; j++) if (stepping[j] && rig.legs.get(j).group != leg.group) otherGroupStepping = true;
                if (over || (off > reach * 0.45f && !otherGroupStepping)) {
                    stepping[i] = true;
                    stepT[i] = 0;
                    from[i] = planted[i].clone();
                    to[i] = stance.clone();
                }
            }
            // aim the leg at its foot: the smallest turn that takes the rest pose's foot there
            float[] want = Mat.point(w2m, planted[i][0], planted[i][1], planted[i][2]);
            want = Mat.point(unlean, want[0], want[1], want[2]);
            float[] v0 = Mat.norm(Mat.sub(leg.tip, leg.pivot)), v1 = Mat.norm(Mat.sub(want, leg.pivot));
            float[] axis = Mat.cross(v0, v1);
            float sin = Mat.len(axis), cos = Mat.dot(v0, v1);
            float ang = Math.min(1.0f, (float) Math.atan2(sin, cos));
            float[] w = sin > 1e-6f ? Mat.scale(axis, ang / sin) : new float[3];
            if (!leg.root) w = Mat.untilt(leg.parentFrame, w);
            legAngles[i * 3] = leg.restX + w[0];
            legAngles[i * 3 + 1] = leg.restY + w[1];
            legAngles[i * 3 + 2] = leg.restZ + w[2];
        }
    }

    /** The lean as drawn: about the hips, turn (Y), then lean forward/back (X), then sideways (Z). Model pixels. */
    float[] leanMatrix() {
        float[] p = rig.leanPivot;
        float[] m = Mat.translate(Mat.identity(), p[0], p[1], p[2]);
        m = Mat.rotate(m, twist, 0, 1, 0);
        m = Mat.rotate(m, leanX, 1, 0, 0);
        m = Mat.rotate(m, leanZ, 0, 0, 1);
        return Mat.translate(m, -p[0], -p[1], -p[2]);
    }

    private static float dist(float[] a, float[] b) {
        return Mat.len(Mat.sub(a, b));
    }

    private static float clamp(float v, float m) {
        return v > m ? m : v < -m ? -m : v;
    }
}
