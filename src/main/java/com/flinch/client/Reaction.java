package com.flinch.client;

import com.flinch.FConfig;
import com.flinch.common.Weapon;
import com.flinch.client.Rig.Part;
import com.flinch.client.Rig.Role;
import net.minecraft.entity.EntityLivingBase;

/**
 * One creature's reaction, the same physics as the preview:
 * - a spring on every moving part (the struck one takes the blow, the rest answer a little);
 * - the whole body staggers (slides back a little), leans and turns about its hips;
 * - feet stay planted on the ground, legs aim at them, and step (in groups) to catch the body;
 * - the body sinks a little when its legs can't reach.
 * Only what's drawn changes: the creature's real position, hitbox and knockback stay Minecraft's, and the drawn
 * body always settles back onto them.
 *
 * Units: "u" = the preview's block (16 model pixels at this creature's drawn size).
 */
final class Reaction {

    final Rig rig;
    final float[] rot, vel, target;
    /** whole body: lean (x forward/back, z sideways) and turn, as in the preview (drawn at 0.6 / 0.5 of lean) */
    float leanX, leanZ, twist, vLeanX, vLeanZ, vTwist;
    /** stagger: the drawn body's horizontal shift from the real position (world axes, in u) and its speed */
    float sx, sz, svx, svz;
    /** how far the body sinks when its legs can't reach (u) */
    float drop;
    float sinceHit = 99, hitStop, lastDt;
    long last = System.nanoTime();
    /** the drawn body's offset this frame, model pixels (for Parts) */
    final float[] offModel = new float[3];

    // feet (world blocks)
    final float[][] planted, from, to;
    final float[] stepT;
    final boolean[] stepping;
    final float[] legAngles;
    final float[][] kick;
    /** leg kicks waiting for the next frame (u, world axes) */
    final float[][] kickIn;
    float plantW;
    /** for the test: biggest stagger (u), plant weight and leg turn seen */
    float peakStagger, peakPlant, peakLeg;
    boolean grounded;
    private final float bodyMass;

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
        kickIn = new float[l][3];
        // the preview's creature masses: humanoid 1, cow 2, golem 4 (body volume 384, 2160, 2376 px^3)
        double bm = Math.pow(Math.max(0.05f, rig.mass), 0.75);
        if (rig.legs.size() > 4) bm *= 0.35;   // spiders and the like: a light body slung between many legs
        bodyMass = (float) Math.max(0.3, Math.min(8, bm));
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
            case CHAIN: return 0.6f;
            default: return 0.7f;
        }
    }

    /** preview: humanoid body 3, head 0.6, arm 0.45; golem body 10, head 1.5, arm 2 (by volume^0.75) */
    static float partMass(Part p) {
        double v = Math.pow(Math.max(1, p.vol), 0.75);
        double c;
        switch (p.role) {
            case CORE: c = 0.0346; break;
            case HEAD: c = 0.0056; break;
            default: c = 0.0087; break;
        }
        return (float) Math.max(0.05, c * v);
    }

    /** how much of the whole body a blow on each kind of part moves: lean, stagger (preview) */
    static float leanShare(Role r) {
        switch (r) {
            case CORE: return 1f;
            case HEAD: return 0.18f;
            case ARM: return 0.07f;
            case LEG: return 0.15f;
            case CHAIN: return 0.1f;
            default: return 0.1f;
        }
    }

    static float pushShare(Role r) {
        switch (r) {
            case CORE: return 1f;
            case HEAD: return 0.12f;
            case ARM: return 0.05f;
            case LEG: return 0.1f;
            case CHAIN: return 0.08f;
            default: return 0.08f;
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
            float kl = k * 0.6f, cl = 2 * (float) Math.sqrt(kl) * 0.6f;
            vLeanX += (-kl * leanX - cl * vLeanX) * h;
            vLeanZ += (-kl * leanZ - cl * vLeanZ) * h;
            leanX = clamp(leanX + vLeanX * h, 0.45f);
            leanZ = clamp(leanZ + vLeanZ * h, 0.4f);
            // the preview lets the turn coast out; here it also drifts home (the real facing is Minecraft's)
            vTwist += (-k * 0.12f * twist) * h;
            vTwist *= Math.max(0, 1 - 3.5f * h);
            twist = clamp(twist + vTwist * h, 0.8f);
            for (Part p : rig.parts) {
                if (p.leader != null || p.role == Role.NONE) continue;
                int i = p.index * 3;
                // arms keep hanging while the body leans, the head partly keeps level (preview)
                float f = 1 - (float) Math.exp(-h * 7);
                float bx = leanX * 0.6f, bz = leanZ * 0.5f;
                if (p.role == Role.ARM) {
                    target[i] += (-bx * 0.8f - target[i]) * f;
                    target[i + 2] += (-bz * 0.8f - target[i + 2]) * f;
                } else if (p.role == Role.HEAD) {
                    target[i] += (-bx * 0.4f - target[i]) * f;
                    target[i + 2] += (-bz * 0.4f - target[i + 2]) * f;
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
        float c = 0;
        if (rig.core != null) { int i = rig.core.index * 3; c = Math.abs(rot[i]) + Math.abs(rot[i + 1]) + Math.abs(rot[i + 2]); }
        return c + Math.abs(leanX) + Math.abs(leanZ) + Math.abs(twist) + Math.abs(sx) + Math.abs(sz) + Math.abs(drop) > 1e-4f;
    }

    /** Nothing left to show: can be dropped. */
    boolean settled() {
        if (sinceHit < 1.5f || plantW > 0.001f) return false;
        if (leaning() || Math.abs(vLeanX) + Math.abs(vLeanZ) + Math.abs(vTwist) + Math.abs(svx) + Math.abs(svz) > 1e-3f) return false;
        for (int i = 0; i < rot.length; i++) if (Math.abs(rot[i] - target[i]) > 1e-3f || Math.abs(vel[i]) > 1e-3f) return false;
        return true;
    }

    /**
     * A blow: part struck, where (model pixels), direction (model space, unit; and the world's), force, kind.
     */
    void hit(Part struck, float[] at, float[] dir, float[] worldDir, float force, Weapon w, boolean crit, boolean onGround) {
        if (sinceHit > 0.6f) grounded = onGround;
        else grounded |= onGround;
        Part p = struck == null ? rig.core : struck.lead();
        float shove = force * w.shove * (float) FConfig.strength;
        float[] f = Mat.scale(dir, shove);
        Role role = p.role;
        if (role != Role.LEG && role != Role.NONE) {
            // lever in u (16 px), as in the preview
            float[] tau = Mat.scale(Mat.cross(Mat.sub(at, p.pivot), f), 1 / 16f);
            push(p, tau, 8f);
            for (Part o : rig.parts) {
                if (o.leader != null || o == p || o.role == Role.NONE || o.role == Role.LEG) continue;
                if (role == Role.CORE) {
                    boolean onBody = o.parent == null || o.parent.lead() == p || o.parent.lead().role == Role.CORE;
                    if (!onBody) continue;
                    if (o.role == Role.HEAD) push(o, tau, -2.2f);
                    else if (o.role == Role.ARM) push(o, tau, -1.2f);
                    else if (o.role == Role.CORE || o.role == Role.CHAIN) push(o, tau, -1.2f);
                } else if (o.role == Role.CORE) {
                    push(o, tau, role == Role.HEAD ? 0.5f : 0.35f);
                }
            }
            // what hangs off the struck part trails it
            for (Part kid : p.kids) if (kid.leader == null && kid.role != Role.NONE && kid.role != Role.LEG) push(kid, tau, -1.2f);
        } else if (role == Role.LEG) {
            // the foot is knocked out from under and has to step back
            int li = rig.legs.indexOf(p);
            if (li >= 0) {
                float m = 0.02f * shove / (float) Math.sqrt(bodyMass);
                kickIn[li][0] += worldDir[0] * m;
                kickIn[li][2] += worldDir[2] * m;
                stepping[li] = false;
                stepT[li] = 1;
            }
            // and the leg itself is knocked about its hip
            push(p, Mat.scale(Mat.cross(Mat.sub(at, p.pivot), f), 1 / 16f), rig.legs.size() > 2 ? 4f : 2f);
        }
        // the whole body: lean and turn about the hips, and a stagger
        float[] lever = Mat.scale(Mat.sub(at, rig.leanPivot), 1 / 16f);
        float[] tb = Mat.cross(lever, f);
        float im = 1f / bodyMass, ls = leanShare(role) * (float) FConfig.bodyFollow;
        vLeanX += tb[0] * 1.2f * w.lean * ls * im;
        vLeanZ += tb[2] * 1.2f * w.lean * ls * im;
        vTwist += tb[1] * 2.0f * w.twist * ls * Math.min(1, im);
        float hl = (float) Math.sqrt(worldDir[0] * worldDir[0] + worldDir[2] * worldDir[2]);
        if (FConfig.hitStop && shove > 11f) hitStop = crit ? 0.08f : 0.06f;
        sinceHit = 0;
    }

    private void push(Part p, float[] tauModel, float s) {
        float[] tl = Mat.untilt(p.parentFrame, tauModel);
        float g = s / partMass(p);
        int i = p.index * 3;
        for (int a = 0; a < 3; a++) vel[i + a] = clamp(vel[i + a] + tl[a] * g, 60f);
    }

    // ------------------------------------------------------------------ the body and feet, once per frame

    /**
     * m2w takes model pixels to world blocks for this frame's draw. Works out the stagger, the feet, the sink and the
     * leg angles (legAngles, blended in by plantW), and the drawn body offset (offModel).
     */
    void feet(EntityLivingBase e, float[] m2w) {
        float dt = lastDt;
        float[] w2m = Mat.invert(m2w);
        float pxToBlocks = Mat.len(Mat.dir(m2w, 0, 1, 0));
        float u = pxToBlocks * 16;
        float k = (float) FConfig.recovery;
        int n = rig.legs.size();

        boolean onGroundNow = e.onGround || !e.world.getCollisionBoxes(e, e.getEntityBoundingBox().offset(0, -0.12, 0)).isEmpty();
        boolean can = FConfig.plantedFeet && n > 0 && grounded && onGroundNow && !e.isRiding() && !e.isInWater() && !e.isElytraFlying() && !e.isDead;
        boolean anyStep = false;
        for (boolean b : stepping) anyStep |= b;

        // rest stance (where Minecraft draws the feet) and the hips, in the world
        float[][] rest = new float[n][];
        for (int i = 0; i < n; i++) {
            Part leg = rig.legs.get(i);
            rest[i] = Mat.point(m2w, leg.tip[0], leg.tip[1], leg.tip[2]);
        }
        float far = 0;
        if (can) for (int i = 0; i < n; i++) if (planted[i] != null) far = Math.max(far, hdist(planted[i], rest[i]) / u);
        boolean active = can && (sinceHit < 1.2f || anyStep || Math.abs(sx) + Math.abs(sz) > 0.01f || far > 0.04f);
        plantW += ((active ? 1f : 0f) - plantW) * (1 - (float) Math.exp(-dt * (active ? 30 : 8)));
        if (!active && plantW < 0.01f) {
            plantW = 0;
            for (int i = 0; i < n; i++) { planted[i] = null; stepping[i] = false; kick[i][0] = kick[i][2] = 0; kickIn[i][0] = kickIn[i][2] = 0; }
        }

        // stagger: pulled to where the feet hold it, and home to the real position (4 substeps, as the preview)
        int steps = 4;
        float h = dt / steps;
        float mx = 0, mz = 0;
        if (active) {
            int c = 0;
            for (int i = 0; i < n; i++) if (planted[i] != null) { mx += (planted[i][0] - rest[i][0]) / u; mz += (planted[i][2] - rest[i][2]) / u; c++; }
            if (c > 0) { mx /= c; mz /= c; } else { mx = sx; mz = sz; }
        } else { mx = sx; mz = sz; }
        mx = mz = 0;   // no stagger: where the creature is drawn stays vanilla's (knockback untouched)
        for (int s = 0; s < steps; s++) {
            float ks = k * 0.25f;
            svx += ((mx - sx) * ks - sx * k * 0.12f) * h;
            svz += ((mz - sz) * ks - sz * k * 0.12f) * h;
            float damp = Math.max(0, 1 - (anyStep ? 2.5f : 5.5f) * h);
            svx *= damp;
            svz *= damp;
            sx += svx * h;
            sz += svz * h;
        }
        float sl = (float) Math.sqrt(sx * sx + sz * sz);
        if (sl > 0.7f) { sx *= 0.7f / sl; sz *= 0.7f / sl; }

        if (planted.length > 0 && active) {
            float scaleAvg = 0;
            for (Part leg : rig.legs) scaleAvg += leg.length / 12f;
            scaleAvg /= n;
            // kicks
            for (int i = 0; i < n; i++) {
                kick[i][0] += kickIn[i][0] * u;
                kick[i][2] += kickIn[i][2] * u;
                kickIn[i][0] = kickIn[i][2] = 0;
                float kd = Math.max(0, 1 - 6 * dt);
                kick[i][0] *= kd;
                kick[i][2] *= kd;
            }
            float[] body = bodyMatrix();
            for (int i = 0; i < n; i++) {
                Part leg = rig.legs.get(i);
                float sc = leg.length / 12f;
                float lenB = leg.length * pxToBlocks;
                float[] stance = stance(i, rest, u);
                if (planted[i] == null) planted[i] = new float[]{rest[i][0], rest[i][1], rest[i][2]};
                if (stepping[i]) {
                    float dur = 0.17f * (float) Math.sqrt(Math.max(0.2f, sc));
                    stepT[i] += dt / dur;
                    if (stepT[i] >= 1) {
                        stepT[i] = 1;
                        stepping[i] = false;
                        planted[i] = to[i].clone();
                    } else {
                        float t = stepT[i], sm = t * t * (3 - 2 * t);
                        for (int a = 0; a < 3; a += 2) planted[i][a] = from[i][a] + (to[i][a] - from[i][a]) * sm;
                        planted[i][1] = from[i][1] + (to[i][1] - from[i][1]) * sm + (float) Math.sin(Math.PI * t) * 0.1f * u * Math.min(1, sc * 1.2f);
                    }
                }
            }
            // a leg stretched past its length steps now
            for (int i = 0; i < n; i++) {
                if (stepping[i]) continue;
                Part leg = rig.legs.get(i);
                float[] hm = Mat.point(body, leg.pivot[0], leg.pivot[1], leg.pivot[2]);
                float[] hip = Mat.point(m2w, hm[0], hm[1], hm[2]);
                float[] foot = Mat.add(planted[i], kick[i]);
                if (hdist(hip, foot) / (leg.length * pxToBlocks) > 0.96f) startStep(i, rest, u);
            }
            // otherwise the group whose feet are furthest from under the body steps
            anyStep = false;
            for (boolean b : stepping) anyStep |= b;
            if (!anyStep) {
                float thr = 0.17f * Math.min(1.2f, Math.max(0.45f, scaleAvg)) * u;
                int bestG = -1;
                float bestD = thr;
                for (int g = 0; g < 2; g++) {
                    float d = 0;
                    for (int i = 0; i < n; i++) if (rig.legs.get(i).group == g) d = Math.max(d, hdist(stance(i, rest, u), planted[i]));
                    if (d > bestD) { bestD = d; bestG = g; }
                }
                // after the blow, feet left anywhere off their spot settle back one group at a time
                if (bestG < 0 && sinceHit > 0.8f) {
                    for (int g = 0; g < 2 && bestG < 0; g++)
                        for (int i = 0; i < n; i++) if (rig.legs.get(i).group == g && hdist(rest[i], planted[i]) > 0.02f * u) { bestG = g; break; }
                }
                if (bestG >= 0) for (int i = 0; i < n; i++) if (rig.legs.get(i).group == bestG) startStep(i, rest, u);
            }
            // the body sinks a little when the legs can't reach (preview: down to 85% of its standing height)
            float sum = 0, restSum = 0;
            for (int i = 0; i < n; i++) {
                Part leg = rig.legs.get(i);
                float[] hm = Mat.point(body, leg.pivot[0], leg.pivot[1], leg.pivot[2]);
                float[] hip = Mat.point(m2w, hm[0], hm[1] , hm[2]);
                hip[1] += drop * u;   // as if not sunk
                float[] foot = Mat.add(planted[i], kick[i]);
                float lb = leg.length * pxToBlocks;
                float hd = hdist(hip, foot);
                sum += foot[1] + (float) Math.sqrt(Math.max(0, lb * lb - hd * hd));
                restSum += hip[1];
            }
            float restHip = restSum / n, reachHip = sum / n;
            float gy = 0;
            for (int i = 0; i < n; i++) gy += rest[i][1];
            gy /= n;
            float restH = Math.max(0.05f, restHip - gy);
            float wantH = Math.max(restH * 0.85f, Math.min(restH, restH * 0.6f + (reachHip - gy) * 0.4f));
            float wantDrop = (restH - wantH) / u;
            drop += (wantDrop - drop) * (1 - (float) Math.exp(-dt * 12));
        } else {
            drop *= Math.max(0, 1 - dt * 8);
        }

        // drawn offset of the body, model pixels
        peakStagger = Math.max(peakStagger, (float) Math.sqrt(sx * sx + sz * sz));
        peakPlant = Math.max(peakPlant, plantW);
        float[] om = Mat.dir(w2m, sx * u * plantW, -drop * u * plantW, sz * u * plantW);
        if (rig.legs.isEmpty()) om = new float[3];
        offModel[0] = om[0];
        offModel[1] = om[1];
        offModel[2] = om[2];

        if (planted.length > 0 && plantW > 0) {
            float[] inv = Mat.invert(bodyMatrix());
            for (int i = 0; i < n; i++) {
                if (planted[i] == null) continue;
                Part leg = rig.legs.get(i);
                float[] foot = Mat.add(planted[i], kick[i]);
                float[] want = Mat.point(w2m, foot[0], foot[1], foot[2]);
                want = Mat.point(inv, want[0], want[1], want[2]);
                float[] v0 = Mat.norm(Mat.sub(leg.tip, leg.pivot)), v1 = Mat.norm(Mat.sub(want, leg.pivot));
                float[] axis = Mat.cross(v0, v1);
                float sin = Mat.len(axis), cos = Mat.dot(v0, v1);
                float ang = Math.min(1.3f, (float) Math.atan2(sin, cos));
                float[] w = sin > 1e-6f ? Mat.scale(axis, ang / sin) : new float[3];
                if (!leg.root) w = Mat.untilt(leg.parentFrame, w);
                peakLeg = Math.max(peakLeg, ang);
                legAngles[i * 3] = leg.restX + w[0];
                legAngles[i * 3 + 1] = leg.restY + w[1];
                legAngles[i * 3 + 2] = leg.restZ + w[2];
            }
        }
    }

    /** where a foot should go: under the drawn body, ahead of where it's moving (preview) */
    private float[] stance(int i, float[][] rest, float u) {
        return new float[]{rest[i][0] + (sx + svx * 0.18f) * u, rest[i][1], rest[i][2] + (sz + svz * 0.18f) * u};
    }

    private void startStep(int i, float[][] rest, float u) {
        stepping[i] = true;
        stepT[i] = 0;
        from[i] = Mat.add(planted[i], kick[i]);
        kick[i][0] = kick[i][2] = 0;
        float[] s = stance(i, rest, u);
        to[i] = new float[]{s[0] + svx * 0.1f * u, rest[i][1], s[2] + svz * 0.1f * u};
    }

    /** The body as drawn, model pixels: shifted (stagger, sink), then turned and leaned about the hips. */
    float[] bodyMatrix() {
        float[] p = rig.leanPivot;
        float[] m = Mat.translate(Mat.identity(), offModel[0], offModel[1], offModel[2]);
        m = Mat.translate(m, p[0], p[1], p[2]);
        m = Mat.rotate(m, twist, 0, 1, 0);
        m = Mat.rotate(m, leanX * 0.6f, 1, 0, 0);
        m = Mat.rotate(m, leanZ * 0.5f, 0, 0, 1);
        return Mat.translate(m, -p[0], -p[1], -p[2]);
    }

    private static float hdist(float[] a, float[] b) {
        float dx = a[0] - b[0], dz = a[2] - b[2];
        return (float) Math.sqrt(dx * dx + dz * dz);
    }

    private static float clamp(float v, float m) {
        return v > m ? m : v < -m ? -m : v;
    }
}
