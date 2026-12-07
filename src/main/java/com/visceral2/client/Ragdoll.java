package com.visceral2.client;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A ragdoll: each body part a rigid box, joined to the part it hangs from by a ball joint with a
 * bend limit, kept from passing through the other parts, falling and tumbling against the blocks.
 * Position-based dynamics in small substeps. Contacts push a corner back out the way it came in
 * (not the nearest face), so parts don't pop or jitter on the ground; parts that stop moving sleep.
 */
final class Ragdoll {
    static final double GRAVITY = 24.0;
    static final int SUB = 8;
    static final double DT = 0.05 / SUB;

    static final class Body {
        Rig.Part part;
        Map<ModelRenderer, float[]> pose;
        boolean whole;
        double[] x = new double[3], xp = new double[3], v = new double[3];
        double[] q = M.qIdent(), qp = M.qIdent(), w = new double[3];
        double[] rx = new double[3], rq = M.qIdent();   // at the end of the last tick, for drawing between ticks
        double invMass;
        final double[] invI = new double[3];
        final float[] lin = new float[9];   // part space (blocks, from its centre) to world, at rest
        final double[][] corners = new double[8][];
        final double[] half = new double[3];      // half size in the body's frame
        double[] axis = {0, 1, 0};                // its long axis (body frame), for parts bumping into each other
        double capHalf, capR;
        float[] keep;       // cut: the side kept (part space, pixels), or null
        boolean farCap;     // this is the piece that came off
        boolean crushed;
        boolean contact;
        float radius;
        int list;           // the compiled drawing (0: not yet)
        EntityLivingBase rigid;   // a creature drawn whole by its own renderer (models that can't be taken apart)

        double[] worldPoint(double[] r) {
            double[] o = M.qRot(q, r[0], r[1], r[2]);
            return new double[]{x[0] + o[0], x[1] + o[1], x[2] + o[2]};
        }

        /** I^-1 v in world space. */
        double[] invIw(double vx, double vy, double vz) {
            double[] c = M.qConj(q);
            double[] b = M.qRot(c, vx, vy, vz);
            b[0] *= invI[0]; b[1] *= invI[1]; b[2] *= invI[2];
            return M.qRot(q, b[0], b[1], b[2]);
        }

        /** The box around it in the world, now. */
        AxisAlignedBB box() {
            double x0 = 1e9, y0 = 1e9, z0 = 1e9, x1 = -1e9, y1 = -1e9, z1 = -1e9;
            for (double[] c : corners) {
                double[] p = M.qRot(q, c[0], c[1], c[2]);
                x0 = Math.min(x0, p[0]); y0 = Math.min(y0, p[1]); z0 = Math.min(z0, p[2]);
                x1 = Math.max(x1, p[0]); y1 = Math.max(y1, p[1]); z1 = Math.max(z1, p[2]);
            }
            return new AxisAlignedBB(x[0] + x0, x[1] + y0, x[2] + z0, x[0] + x1, x[1] + y1, x[2] + z1);
        }

        Body copy() {
            Body b = new Body();
            b.part = part; b.pose = pose; b.whole = whole; b.rigid = rigid;
            b.x = x.clone(); b.xp = xp.clone(); b.v = v.clone(); b.q = q.clone(); b.qp = qp.clone(); b.w = w.clone();
            b.rx = rx.clone(); b.rq = rq.clone();
            b.invMass = invMass;
            System.arraycopy(invI, 0, b.invI, 0, 3);
            System.arraycopy(lin, 0, b.lin, 0, 9);
            System.arraycopy(half, 0, b.half, 0, 3);
            for (int i = 0; i < 8; i++) b.corners[i] = corners[i].clone();
            b.axis = axis.clone(); b.capHalf = capHalf; b.capR = capR;
            b.keep = keep == null ? null : keep.clone();
            b.farCap = farCap; b.crushed = crushed; b.radius = radius;
            return b;
        }

        void dropList() {
            if (list != 0) {
                GL11.glDeleteLists(list, 1);
                list = 0;
            }
        }
    }

    static final class Joint {
        Body a, b;
        double[] ra, rb;      // anchor in each body's frame
        double maxAngle;
    }

    final List<Body> bodies = new ArrayList<>();
    final List<Joint> joints = new ArrayList<>();
    ResourceLocation tex;
    /** The GL texture the creature was really drawn with (0: use tex). */
    int texId;
    BloodType blood = BloodType.RED;
    int still;
    boolean asleep;
    /** Ticks left of going limp: feet slide and it never settles standing. */
    int limp;
    private final Map<Long, List<AxisAlignedBB>> blocks = new HashMap<>();

    // ------------------------------------------------------------------ building

    /** A body for a part as posed: m maps part space (blocks) to world, relative to (ox, oy, oz). */
    static Body body(Rig.Part p, float[] m, double ox, double oy, double oz, Map<ModelRenderer, float[]> pose, boolean whole) {
        Body b = new Body();
        b.part = p;
        b.pose = pose;
        b.whole = whole;
        float[] c = M.apply(m, p.cx, p.cy, p.cz);
        b.x[0] = ox + c[0]; b.x[1] = oy + c[1]; b.x[2] = oz + c[2];
        System.arraycopy(b.x, 0, b.xp, 0, 3);
        System.arraycopy(b.x, 0, b.rx, 0, 3);
        b.lin[0] = m[0]; b.lin[1] = m[1]; b.lin[2] = m[2];
        b.lin[3] = m[4]; b.lin[4] = m[5]; b.lin[5] = m[6];
        b.lin[6] = m[8]; b.lin[7] = m[9]; b.lin[8] = m[10];
        // the box's own edges, in the world: its true axes and sizes (any turn or scale from the model)
        float hx = (p.maxP[0] - p.minP[0]) * 0.5f * M.S, hy = (p.maxP[1] - p.minP[1]) * 0.5f * M.S, hz = (p.maxP[2] - p.minP[2]) * 0.5f * M.S;
        int k = 0;
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) for (int l = 0; l < 2; l++) {
            float px = (i == 0 ? p.minP[0] : p.maxP[0]) * M.S - p.cx;
            float py = (j == 0 ? p.minP[1] : p.maxP[1]) * M.S - p.cy;
            float pz = (l == 0 ? p.minP[2] : p.maxP[2]) * M.S - p.cz;
            b.corners[k++] = new double[]{b.lin[0] * px + b.lin[1] * py + b.lin[2] * pz, b.lin[3] * px + b.lin[4] * py + b.lin[5] * pz, b.lin[6] * px + b.lin[7] * py + b.lin[8] * pz};
        }
        double[][] ax = {{b.lin[0] * hx, b.lin[3] * hx, b.lin[6] * hx}, {b.lin[1] * hy, b.lin[4] * hy, b.lin[7] * hy}, {b.lin[2] * hz, b.lin[5] * hz, b.lin[8] * hz}};
        double[] len = new double[3];
        for (int i = 0; i < 3; i++) len[i] = Math.max(0.03, Math.sqrt(ax[i][0] * ax[i][0] + ax[i][1] * ax[i][1] + ax[i][2] * ax[i][2]));
        int longest = len[0] >= len[1] && len[0] >= len[2] ? 0 : len[1] >= len[2] ? 1 : 2;
        b.axis = new double[]{ax[longest][0] / len[longest], ax[longest][1] / len[longest], ax[longest][2] / len[longest]};
        double r = 0;
        for (int i = 0; i < 3; i++) if (i != longest) r = Math.max(r, len[i]);
        b.capR = Math.max(0.04, r * 0.85);
        b.capHalf = Math.max(0, len[longest] - b.capR);
        System.arraycopy(len, 0, b.half, 0, 3);
        double dx = len[0] * 2, dy = len[1] * 2, dz = len[2] * 2;
        double mass = Math.max(0.002, dx * dy * dz) * 40.0;
        b.invMass = 1.0 / mass;
        // inertia about the box's own axes, expressed along its world axes at rest
        double ix = mass * (dy * dy + dz * dz) / 12, iy = mass * (dx * dx + dz * dz) / 12, iz = mass * (dx * dx + dy * dy) / 12;
        double iavg = (ix + iy + iz) / 3;
        // the axes at rest are the box's (possibly turned) edges; a near-uniform inertia keeps it stable whatever the turn
        b.invI[0] = 1.0 / (ix * 0.5 + iavg * 0.5);
        b.invI[1] = 1.0 / (iy * 0.5 + iavg * 0.5);
        b.invI[2] = 1.0 / (iz * 0.5 + iavg * 0.5);
        b.radius = (float) Math.sqrt(dx * dx + dy * dy + dz * dz) * 0.5f;
        return b;
    }

    /** One rigid body for a whole creature drawn by its own renderer (lying down when it settles). */
    static Body rigidBody(EntityLivingBase e, double x, double y, double z) {
        Body b = new Body();
        b.rigid = e;
        b.x[0] = x; b.x[1] = y + e.height * 0.5; b.x[2] = z;
        System.arraycopy(b.x, 0, b.xp, 0, 3);
        System.arraycopy(b.x, 0, b.rx, 0, 3);
        double hw = Math.max(0.1, e.width * 0.5), hh = Math.max(0.1, e.height * 0.5);
        int k = 0;
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) for (int l = 0; l < 2; l++)
            b.corners[k++] = new double[]{i == 0 ? -hw : hw, j == 0 ? -hh : hh, l == 0 ? -hw : hw};
        b.half[0] = hw; b.half[1] = hh; b.half[2] = hw;
        b.axis = new double[]{0, 1, 0};
        b.capR = hw; b.capHalf = Math.max(0, hh - hw);
        double mass = Math.max(0.01, hw * hh * hw * 8) * 40;
        b.invMass = 1 / mass;
        b.invI[0] = 12 / (mass * (4 * hh * hh + 4 * hw * hw));
        b.invI[1] = 12 / (mass * (8 * hw * hw));
        b.invI[2] = b.invI[0];
        b.radius = (float) Math.sqrt(hw * hw * 2 + hh * hh);
        for (int i = 0; i < 9; i++) b.lin[i] = i % 4 == 0 ? 1 : 0;
        return b;
    }

    void join(Body a, Body b, double ax, double ay, double az, double maxAngle) {
        Joint j = new Joint();
        j.a = a; j.b = b;
        j.ra = M.qRot(M.qConj(a.q), ax - a.x[0], ay - a.x[1], az - a.x[2]);
        j.rb = M.qRot(M.qConj(b.q), ax - b.x[0], ay - b.x[1], az - b.x[2]);
        j.maxAngle = maxAngle;
        joints.add(j);
    }

    void setVelocity(double vx, double vy, double vz) {
        for (Body b : bodies) { b.v[0] = vx; b.v[1] = vy; b.v[2] = vz; }
    }

    void dispose() {
        for (Body b : bodies) b.dropList();
    }

    // ------------------------------------------------------------------ pushes

    /** A shove at a point (velocity units): the nearest part takes it, the rest a little. */
    void impulse(double px, double py, double pz, double jx, double jy, double jz) {
        Body best = nearest(px, py, pz);
        if (best != null) impulse(best, px, py, pz, jx, jy, jz, 0.25);
    }

    void impulse(Body b, double px, double py, double pz, double jx, double jy, double jz, double share) {
        for (Body o : bodies) {
            if (o == b) continue;
            o.v[0] += jx * share; o.v[1] += jy * share; o.v[2] += jz * share;
        }
        b.v[0] += jx; b.v[1] += jy; b.v[2] += jz;
        double rx = px - b.x[0], ry = py - b.x[1], rz = pz - b.x[2];
        double[] t = M.cross(rx, ry, rz, jx, jy, jz);
        double[] dw = b.invIw(t[0] / b.invMass, t[1] / b.invMass, t[2] / b.invMass);
        b.w[0] += dw[0] * 0.6; b.w[1] += dw[1] * 0.6; b.w[2] += dw[2] * 0.6;
        clampW(b);
        wake();
    }

    Body nearest(double px, double py, double pz) {
        Body best = null;
        double bd = Double.MAX_VALUE;
        for (Body b : bodies) {
            double d = sq(b.x[0] - px) + sq(b.x[1] - py) + sq(b.x[2] - pz) - b.radius * b.radius;
            if (d < bd) { bd = d; best = b; }
        }
        return best;
    }

    Body bodyOf(int part) {
        for (Body b : bodies) if (b.part != null && b.part.index == part && !b.farCap) return b;
        return null;
    }

    void wake() {
        asleep = false;
        still = 0;
    }

    void shift(double dx, double dy, double dz) {
        for (Body b : bodies) {
            b.x[0] += dx; b.x[1] += dy; b.x[2] += dz;
            b.xp[0] += dx; b.xp[1] += dy; b.xp[2] += dz;
            b.rx[0] += dx; b.rx[1] += dy; b.rx[2] += dz;
        }
    }

    double[] centre() {
        double sx = 0, sy = 0, sz = 0, sm = 0;
        for (Body b : bodies) {
            if (b.farCap) continue;
            double m = 1.0 / b.invMass;
            sx += b.x[0] * m; sy += b.x[1] * m; sz += b.x[2] * m; sm += m;
        }
        if (sm <= 0) return bodies.isEmpty() ? new double[3] : bodies.get(0).x.clone();
        return new double[]{sx / sm, sy / sm, sz / sm};
    }

    AxisAlignedBB bounds() {
        AxisAlignedBB bb = null;
        for (Body b : bodies) bb = bb == null ? b.box() : bb.union(b.box());
        return bb;
    }

    // ------------------------------------------------------------------ stepping

    /** One tick; substeps: fewer for far ragdolls. */
    void tick(World world, int substeps) {
        for (Body b : bodies) {
            System.arraycopy(b.x, 0, b.rx, 0, 3);
            System.arraycopy(b.q, 0, b.rq, 0, 4);
        }
        if (asleep || substeps <= 0) return;
        blocks.clear();
        double h = 0.05 / substeps;
        for (int s = 0; s < substeps; s++) step(world, h, s % 2 == 0);
        if (limp > 0) {
            limp--;
            still = 0;
            return;
        }
        double maxV = 0;
        for (Body b : bodies) maxV = Math.max(maxV, Math.max(Math.abs(b.v[0]) + Math.abs(b.v[1]) + Math.abs(b.v[2]), (Math.abs(b.w[0]) + Math.abs(b.w[1]) + Math.abs(b.w[2])) * 0.25));
        if (maxV < 0.25) {
            if (++still > 12) {
                asleep = true;
                for (Body b : bodies) { b.v[0] = b.v[1] = b.v[2] = 0; b.w[0] = b.w[1] = b.w[2] = 0; }
            }
        } else still = 0;
    }

    void tick(World world) {
        tick(world, SUB);
    }

    private void step(World world, double h, boolean selfCollide) {
        for (Body b : bodies) {
            System.arraycopy(b.x, 0, b.xp, 0, 3);
            System.arraycopy(b.q, 0, b.qp, 0, 4);
            b.v[1] -= GRAVITY * h;
            double ld = 1 - 0.1 * h, ad = 1 - (b.contact ? 5.0 : 0.8) * h;
            b.v[0] *= ld; b.v[1] *= ld; b.v[2] *= ld;
            b.w[0] *= ad; b.w[1] *= ad; b.w[2] *= ad;
            b.x[0] += b.v[0] * h; b.x[1] += b.v[1] * h; b.x[2] += b.v[2] * h;
            M.qAddRot(b.q, b.w[0], b.w[1], b.w[2], h);
            b.contact = false;
        }
        for (int it = 0; it < 2; it++) {
            for (Joint j : joints) solveJoint(j);
        }
        for (Joint j : joints) solveLimit(j);
        if (selfCollide && bodies.size() > 1) selfCollide();
        for (Body b : bodies) contacts(world, b);
        for (Body b : bodies) {
            b.v[0] = (b.x[0] - b.xp[0]) / h; b.v[1] = (b.x[1] - b.xp[1]) / h; b.v[2] = (b.x[2] - b.xp[2]) / h;
            double[] dq = M.qMul(b.q, M.qConj(b.qp));
            double sgn = dq[3] < 0 ? -1 : 1;
            b.w[0] = 2 * dq[0] * sgn / h; b.w[1] = 2 * dq[1] * sgn / h; b.w[2] = 2 * dq[2] * sgn / h;
            if (b.contact) {
                // resting on something: rolling and sliding die away quickly
                b.w[0] *= 0.9; b.w[1] *= 0.9; b.w[2] *= 0.9;
                b.v[0] *= 0.94; b.v[2] *= 0.94;
            }
            clampV(b);
            clampW(b);
        }
    }

    private static void clampV(Body b) {
        double l = Math.sqrt(b.v[0] * b.v[0] + b.v[1] * b.v[1] + b.v[2] * b.v[2]);
        if (l > 40) { b.v[0] *= 40 / l; b.v[1] *= 40 / l; b.v[2] *= 40 / l; }
    }

    private static void clampW(Body b) {
        double l = Math.sqrt(b.w[0] * b.w[0] + b.w[1] * b.w[1] + b.w[2] * b.w[2]);
        if (l > 25) { b.w[0] *= 25 / l; b.w[1] *= 25 / l; b.w[2] *= 25 / l; }
    }

    private static void solveJoint(Joint j) {
        Body a = j.a, b = j.b;
        double[] r1 = M.qRot(a.q, j.ra[0], j.ra[1], j.ra[2]);
        double[] r2 = M.qRot(b.q, j.rb[0], j.rb[1], j.rb[2]);
        double dx = b.x[0] + r2[0] - a.x[0] - r1[0], dy = b.x[1] + r2[1] - a.x[1] - r1[1], dz = b.x[2] + r2[2] - a.x[2] - r1[2];
        double c = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (c < 1e-7) return;
        double nx = dx / c, ny = dy / c, nz = dz / c;
        double w1 = genMass(a, r1, nx, ny, nz), w2 = genMass(b, r2, nx, ny, nz);
        double lam = c / (w1 + w2);
        applyPos(a, r1, nx * lam, ny * lam, nz * lam);
        applyPos(b, r2, -nx * lam, -ny * lam, -nz * lam);
    }

    private static void solveLimit(Joint j) {
        Body a = j.a, b = j.b;
        double[] e = M.qMul(b.q, M.qConj(a.q));
        if (e[3] < 0) { e[0] = -e[0]; e[1] = -e[1]; e[2] = -e[2]; e[3] = -e[3]; }
        double s = Math.sqrt(e[0] * e[0] + e[1] * e[1] + e[2] * e[2]);
        if (s < 1e-9) return;
        double ang = 2 * Math.atan2(s, e[3]);
        if (ang <= j.maxAngle) return;
        double ax = e[0] / s, ay = e[1] / s, az = e[2] / s;
        double[] ia = a.invIw(ax, ay, az), ib = b.invIw(ax, ay, az);
        double w1 = ax * ia[0] + ay * ia[1] + az * ia[2], w2 = ax * ib[0] + ay * ib[1] + az * ib[2];
        double lam = (ang - j.maxAngle) / (w1 + w2);
        M.qAddRot(a.q, ia[0] * lam, ia[1] * lam, ia[2] * lam, 1);
        M.qAddRot(b.q, -ib[0] * lam, -ib[1] * lam, -ib[2] * lam, 1);
    }

    /** Parts that aren't joined don't pass through each other (each a capsule along its length). */
    private void selfCollide() {
        int n = bodies.size();
        for (int i = 0; i < n; i++) {
            Body a = bodies.get(i);
            for (int k = i + 1; k < n; k++) {
                Body b = bodies.get(k);
                if (joined(a, b)) continue;
                double r = a.capR + b.capR;
                if (sq(a.x[0] - b.x[0]) + sq(a.x[1] - b.x[1]) + sq(a.x[2] - b.x[2]) > sq(a.radius + b.radius)) continue;
                double[] da = M.qRot(a.q, a.axis[0], a.axis[1], a.axis[2]), db = M.qRot(b.q, b.axis[0], b.axis[1], b.axis[2]);
                double[] pq = closest(a.x, da, a.capHalf, b.x, db, b.capHalf);
                double px = pq[3] - pq[0], py = pq[4] - pq[1], pz = pq[5] - pq[2];
                double d = Math.sqrt(px * px + py * py + pz * pz);
                if (d >= r || d < 1e-6) continue;
                double nx = px / d, ny = py / d, nz = pz / d, pen = (r - d) * 0.5;
                double[] r1 = {pq[0] - a.x[0], pq[1] - a.x[1], pq[2] - a.x[2]}, r2 = {pq[3] - b.x[0], pq[4] - b.x[1], pq[5] - b.x[2]};
                double w1 = genMass(a, r1, nx, ny, nz), w2 = genMass(b, r2, nx, ny, nz);
                double lam = pen / (w1 + w2);
                applyPos(a, r1, -nx * lam, -ny * lam, -nz * lam);
                applyPos(b, r2, nx * lam, ny * lam, nz * lam);
            }
        }
    }

    private boolean joined(Body a, Body b) {
        for (Joint j : joints) if ((j.a == a && j.b == b) || (j.a == b && j.b == a)) return true;
        // parts sharing a parent sit side by side at the joint (shoulders): let them touch
        Body pa = null, pb = null;
        for (Joint j : joints) { if (j.b == a) pa = j.a; if (j.b == b) pb = j.a; }
        return pa != null && pa == pb && (a.part != null && b.part != null && a.part.role != b.part.role);
    }

    /** Closest points between two segments (centre, unit dir, half length): {ax, ay, az, bx, by, bz}. */
    private static double[] closest(double[] c1, double[] d1, double h1, double[] c2, double[] d2, double h2) {
        double rx = c1[0] - c2[0], ry = c1[1] - c2[1], rz = c1[2] - c2[2];
        double b = d1[0] * d2[0] + d1[1] * d2[1] + d1[2] * d2[2];
        double c = d1[0] * rx + d1[1] * ry + d1[2] * rz, f = d2[0] * rx + d2[1] * ry + d2[2] * rz;
        double den = 1 - b * b, s, t;
        if (den > 1e-6) s = clamp((b * f - c) / den, -h1, h1);
        else s = 0;
        t = clamp(b * s + f, -h2, h2);
        s = clamp(b * t - c, -h1, h1);
        return new double[]{c1[0] + d1[0] * s, c1[1] + d1[1] * s, c1[2] + d1[2] * s, c2[0] + d2[0] * t, c2[1] + d2[1] * t, c2[2] + d2[2] * t};
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    private static double genMass(Body b, double[] r, double nx, double ny, double nz) {
        double[] rn = M.cross(r[0], r[1], r[2], nx, ny, nz);
        double[] i = b.invIw(rn[0], rn[1], rn[2]);
        return b.invMass + rn[0] * i[0] + rn[1] * i[1] + rn[2] * i[2];
    }

    private static void applyPos(Body b, double[] r, double px, double py, double pz) {
        b.x[0] += px * b.invMass; b.x[1] += py * b.invMass; b.x[2] += pz * b.invMass;
        double[] t = M.cross(r[0], r[1], r[2], px, py, pz);
        double[] dw = b.invIw(t[0], t[1], t[2]);
        M.qAddRot(b.q, dw[0], dw[1], dw[2], 1);
    }

    // ------------------------------------------------------------------ the blocks around

    private void contacts(World world, Body b) {
        for (double[] cr : b.corners) {
            double[] r = M.qRot(b.q, cr[0], cr[1], cr[2]);
            double px = b.x[0] + r[0], py = b.x[1] + r[1], pz = b.x[2] + r[2];
            double[] rp = M.qRot(b.qp, cr[0], cr[1], cr[2]);
            double ox = b.xp[0] + rp[0], oy = b.xp[1] + rp[1], oz = b.xp[2] + rp[2];
            double[] hit = penetration(world, px, py, pz, ox, oy, oz);
            if (hit == null) continue;
            double nx = hit[0], ny = hit[1], nz = hit[2], d = hit[3];
            b.contact = true;
            double w = genMass(b, r, nx, ny, nz);
            applyPos(b, r, nx * d / w, ny * d / w, nz * d / w);
            // friction: the corner doesn't slide along the surface unless pushed hard
            double[] r2 = M.qRot(b.q, cr[0], cr[1], cr[2]);
            double mx = (b.x[0] + r2[0]) - ox, my = (b.x[1] + r2[1]) - oy, mz = (b.x[2] + r2[2]) - oz;
            double dn = mx * nx + my * ny + mz * nz;
            mx -= dn * nx; my -= dn * ny; mz -= dn * nz;
            double tl = Math.sqrt(mx * mx + my * my + mz * mz);
            if (tl < 1e-9) continue;
            double lim = Math.min(tl, (limp > 0 ? 0.3 : 1.2) * d + 0.0005);
            double wt = genMass(b, r2, mx / tl, my / tl, mz / tl);
            applyPos(b, r2, -mx / tl * lim / wt, -my / tl * lim / wt, -mz / tl * lim / wt);
        }
    }

    /**
     * {normal x, y, z, depth} if the point is inside a block's box: pushed back out through the face it
     * came in by (from where it was last substep), else the shortest open way out, up first.
     */
    private double[] penetration(World world, double px, double py, double pz, double ox, double oy, double oz) {
        int bx = floor(px), by = floor(py), bz = floor(pz);
        List<AxisAlignedBB> boxes = boxes(world, bx, by, bz);
        if (boxes.isEmpty()) return null;
        for (AxisAlignedBB bb : boxes) {
            if (px <= bb.minX || px >= bb.maxX || py <= bb.minY || py >= bb.maxY || pz <= bb.minZ || pz >= bb.maxZ) continue;
            // came in through which face? the axis it crossed last
            double best = -1;
            double[] o = null;
            if (oy >= bb.maxY) { double t = (oy - bb.maxY) / Math.max(1e-9, oy - py); if (t > best) { best = t; o = new double[]{0, 1, 0, bb.maxY - py}; } }
            if (oy <= bb.minY) { double t = (bb.minY - oy) / Math.max(1e-9, py - oy); if (t > best) { best = t; o = new double[]{0, -1, 0, py - bb.minY}; } }
            if (ox >= bb.maxX) { double t = (ox - bb.maxX) / Math.max(1e-9, ox - px); if (t > best) { best = t; o = new double[]{1, 0, 0, bb.maxX - px}; } }
            if (ox <= bb.minX) { double t = (bb.minX - ox) / Math.max(1e-9, px - ox); if (t > best) { best = t; o = new double[]{-1, 0, 0, px - bb.minX}; } }
            if (oz >= bb.maxZ) { double t = (oz - bb.maxZ) / Math.max(1e-9, oz - pz); if (t > best) { best = t; o = new double[]{0, 0, 1, bb.maxZ - pz}; } }
            if (oz <= bb.minZ) { double t = (bb.minZ - oz) / Math.max(1e-9, pz - oz); if (t > best) { o = new double[]{0, 0, -1, pz - bb.minZ}; } }
            if (o != null && o[3] < 0.6) return o;
            // already inside: the shortest way out that isn't into another block
            double up = bb.maxY - py, down = py - bb.minY, e = bb.maxX - px, w = px - bb.minX, s = bb.maxZ - pz, n = pz - bb.minZ;
            if (solidAt(world, bx, by + 1, bz) && bb.maxY >= by + 1 - 1e-6) up = 9;
            if (solidAt(world, bx, by - 1, bz) && bb.minY <= by + 1e-6) down = 9;
            if (solidAt(world, bx + 1, by, bz) && bb.maxX >= bx + 1 - 1e-6) e = 9;
            if (solidAt(world, bx - 1, by, bz) && bb.minX <= bx + 1e-6) w = 9;
            if (solidAt(world, bx, by, bz + 1) && bb.maxZ >= bz + 1 - 1e-6) s = 9;
            if (solidAt(world, bx, by, bz - 1) && bb.minZ <= bz + 1e-6) n = 9;
            double m = up * 0.7;
            double[] r = {0, 1, 0, up};
            if (down < m) { m = down; r = new double[]{0, -1, 0, down}; }
            if (e < m) { m = e; r = new double[]{1, 0, 0, e}; }
            if (w < m) { m = w; r = new double[]{-1, 0, 0, w}; }
            if (s < m) { m = s; r = new double[]{0, 0, 1, s}; }
            if (n < m) { r = new double[]{0, 0, -1, n}; }
            if (r[3] >= 9) return null;
            return r;
        }
        return null;
    }

    private boolean solidAt(World world, int x, int y, int z) {
        for (AxisAlignedBB bb : boxes(world, x, y, z)) {
            if (bb.maxX - bb.minX > 0.99 && bb.maxY - bb.minY > 0.99 && bb.maxZ - bb.minZ > 0.99) return true;
        }
        return false;
    }

    private List<AxisAlignedBB> boxes(World world, int x, int y, int z) {
        long key = ((long) (x & 0x3FFFFFF) << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFF);
        List<AxisAlignedBB> l = blocks.get(key);
        if (l != null) return l;
        l = new ArrayList<>(2);
        BlockPos pos = new BlockPos(x, y, z);
        if (world.isBlockLoaded(pos)) {
            IBlockState st = world.getBlockState(pos);
            if (st.getMaterial() != Material.AIR && st.getMaterial().blocksMovement()) {
                try {
                    st.addCollisionBoxToList(world, pos, new AxisAlignedBB(pos), l, null, false);
                } catch (Throwable ignored) {
                }
            }
        }
        blocks.put(key, l);
        return l;
    }

    private static int floor(double d) {
        int i = (int) d;
        return d < i ? i - 1 : i;
    }

    private static double sq(double d) {
        return d * d;
    }
}
