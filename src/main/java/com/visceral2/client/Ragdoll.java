package com.visceral2.client;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A ragdoll: each body part a rigid box, joined to the part it hangs from by a ball joint with a
 * limit on how far it can bend, falling and tumbling against the blocks around it. Simulated with
 * position-based dynamics (small substeps, constraints solved as position corrections), which stays
 * stable with light parts on heavy ones.
 */
final class Ragdoll {
    static final double GRAVITY = 26.0;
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
        float[] keep;       // cut: the side kept (part space, pixels), or null
        boolean farCap;     // the cap faces away (this is the piece that came off)
        boolean crushed;
        boolean contact;
        float radius;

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

        Body copy() {
            Body b = new Body();
            b.part = part; b.pose = pose; b.whole = whole;
            b.x = x.clone(); b.xp = xp.clone(); b.v = v.clone(); b.q = q.clone(); b.qp = qp.clone(); b.w = w.clone();
            b.rx = rx.clone(); b.rq = rq.clone();
            b.invMass = invMass;
            System.arraycopy(invI, 0, b.invI, 0, 3);
            System.arraycopy(lin, 0, b.lin, 0, 9);
            for (int i = 0; i < 8; i++) b.corners[i] = corners[i].clone();
            b.keep = keep == null ? null : keep.clone();
            b.farCap = farCap; b.crushed = crushed; b.radius = radius;
            return b;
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
        double minx = 1e9, miny = 1e9, minz = 1e9, maxx = -1e9, maxy = -1e9, maxz = -1e9;
        int k = 0;
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) for (int l = 0; l < 2; l++) {
            float px = (i == 0 ? p.minP[0] : p.maxP[0]) * M.S - p.cx;
            float py = (j == 0 ? p.minP[1] : p.maxP[1]) * M.S - p.cy;
            float pz = (l == 0 ? p.minP[2] : p.maxP[2]) * M.S - p.cz;
            double wx = b.lin[0] * px + b.lin[1] * py + b.lin[2] * pz;
            double wy = b.lin[3] * px + b.lin[4] * py + b.lin[5] * pz;
            double wz = b.lin[6] * px + b.lin[7] * py + b.lin[8] * pz;
            b.corners[k++] = new double[]{wx, wy, wz};
            minx = Math.min(minx, wx); miny = Math.min(miny, wy); minz = Math.min(minz, wz);
            maxx = Math.max(maxx, wx); maxy = Math.max(maxy, wy); maxz = Math.max(maxz, wz);
        }
        double dx = Math.max(0.06, maxx - minx), dy = Math.max(0.06, maxy - miny), dz = Math.max(0.06, maxz - minz);
        double mass = Math.max(0.002, dx * dy * dz) * 40.0;
        b.invMass = 1.0 / mass;
        b.invI[0] = 12.0 / (mass * (dy * dy + dz * dz));
        b.invI[1] = 12.0 / (mass * (dx * dx + dz * dz));
        b.invI[2] = 12.0 / (mass * (dx * dx + dy * dy));
        b.radius = (float) (Math.sqrt(dx * dx + dy * dy + dz * dz) * 0.5);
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

    // ------------------------------------------------------------------ pushes

    /** A shove at a point: the nearest part takes it. */
    void impulse(double px, double py, double pz, double jx, double jy, double jz) {
        Body best = nearest(px, py, pz);
        if (best == null) return;
        impulse(best, px, py, pz, jx, jy, jz);
    }

    void impulse(Body b, double px, double py, double pz, double jx, double jy, double jz) {
        // a shove on one part pulls the rest a bit too (it's all one body)
        for (Body o : bodies) {
            if (o == b) continue;
            o.v[0] += jx * 0.25; o.v[1] += jy * 0.25; o.v[2] += jz * 0.25;
        }
        b.v[0] += jx; b.v[1] += jy; b.v[2] += jz;
        double rx = px - b.x[0], ry = py - b.x[1], rz = pz - b.x[2];
        double[] t = M.cross(rx, ry, rz, jx, jy, jz);
        double[] dw = b.invIw(t[0] / b.invMass, t[1] / b.invMass, t[2] / b.invMass);
        double s = 0.6;
        b.w[0] += dw[0] * s; b.w[1] += dw[1] * s; b.w[2] += dw[2] * s;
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
        for (Body b : bodies) if (b.part.index == part && !b.farCap) return b;
        return null;
    }

    void wake() {
        asleep = false;
        still = 0;
    }

    /** Moves everything (no change of speed): keeps the ragdoll with its body on the server. */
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

    // ------------------------------------------------------------------ stepping

    void tick(World world) {
        for (Body b : bodies) {
            System.arraycopy(b.x, 0, b.rx, 0, 3);
            System.arraycopy(b.q, 0, b.rq, 0, 4);
        }
        if (asleep) return;
        blocks.clear();
        for (int s = 0; s < SUB; s++) step(world);
        if (limp > 0) {
            limp--;
            still = 0;
            return;
        }
        double maxV = 0;
        for (Body b : bodies) maxV = Math.max(maxV, Math.max(Math.abs(b.v[0]) + Math.abs(b.v[1]) + Math.abs(b.v[2]), (Math.abs(b.w[0]) + Math.abs(b.w[1]) + Math.abs(b.w[2])) * 0.3));
        if (maxV < 0.12) { if (++still > 25) asleep = true; } else still = 0;
    }

    private void step(World world) {
        double h = DT;
        for (Body b : bodies) {
            System.arraycopy(b.x, 0, b.xp, 0, 3);
            System.arraycopy(b.q, 0, b.qp, 0, 4);
            b.v[1] -= GRAVITY * h;
            double ld = 1 - 0.15 * h, ad = 1 - (b.contact ? 6.0 : 1.2) * h;
            b.v[0] *= ld; b.v[1] *= ld; b.v[2] *= ld;
            if (b.contact) { b.v[0] *= 1 - 3.0 * h; b.v[2] *= 1 - 3.0 * h; }
            b.w[0] *= ad; b.w[1] *= ad; b.w[2] *= ad;
            b.x[0] += b.v[0] * h; b.x[1] += b.v[1] * h; b.x[2] += b.v[2] * h;
            M.qAddRot(b.q, b.w[0], b.w[1], b.w[2], h);
            b.contact = false;
        }
        for (Joint j : joints) solveJoint(j);
        for (Joint j : joints) solveLimit(j);
        for (Body b : bodies) contacts(world, b);
        for (Body b : bodies) {
            b.v[0] = (b.x[0] - b.xp[0]) / h; b.v[1] = (b.x[1] - b.xp[1]) / h; b.v[2] = (b.x[2] - b.xp[2]) / h;
            double[] dq = M.qMul(b.q, M.qConj(b.qp));
            double sgn = dq[3] < 0 ? -1 : 1;
            b.w[0] = 2 * dq[0] * sgn / h; b.w[1] = 2 * dq[1] * sgn / h; b.w[2] = 2 * dq[2] * sgn / h;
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
        if (l > 30) { b.w[0] *= 30 / l; b.w[1] *= 30 / l; b.w[2] *= 30 / l; }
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
        double lam = (ang - j.maxAngle) / (w1 + w2) * 0.5;
        M.qAddRot(a.q, ia[0] * lam, ia[1] * lam, ia[2] * lam, 1);
        M.qAddRot(b.q, -ib[0] * lam, -ib[1] * lam, -ib[2] * lam, 1);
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
            double[] hit = penetration(world, px, py, pz);
            if (hit == null) continue;
            double nx = hit[0], ny = hit[1], nz = hit[2], d = hit[3];
            b.contact = true;
            double w = genMass(b, r, nx, ny, nz);
            double lam = d / w;
            applyPos(b, r, nx * lam, ny * lam, nz * lam);
            // friction: undo most of the sliding of this corner along the surface
            double[] rp = M.qRot(b.qp, cr[0], cr[1], cr[2]);
            double[] r2 = M.qRot(b.q, cr[0], cr[1], cr[2]);
            double mx = (b.x[0] + r2[0]) - (b.xp[0] + rp[0]);
            double my = (b.x[1] + r2[1]) - (b.xp[1] + rp[1]);
            double mz = (b.x[2] + r2[2]) - (b.xp[2] + rp[2]);
            double dn = mx * nx + my * ny + mz * nz;
            mx -= dn * nx; my -= dn * ny; mz -= dn * nz;
            double tl = Math.sqrt(mx * mx + my * my + mz * mz);
            if (tl < 1e-9) continue;
            double lim = Math.min(tl, (limp > 0 ? 0.25 : 0.9) * d + 0.0004);
            double wt = genMass(b, r2, mx / tl, my / tl, mz / tl);
            double lt = lim / wt;
            applyPos(b, r2, -mx / tl * lt, -my / tl * lt, -mz / tl * lt);
        }
    }

    /** {normal x, y, z, depth} if the point is inside a block, pushing it out the shortest open way (up first). */
    private double[] penetration(World world, double px, double py, double pz) {
        int bx = floor(px), by = floor(py), bz = floor(pz);
        List<AxisAlignedBB> boxes = boxes(world, bx, by, bz);
        if (boxes.isEmpty()) return null;
        for (AxisAlignedBB bb : boxes) {
            if (px <= bb.minX || px >= bb.maxX || py <= bb.minY || py >= bb.maxY || pz <= bb.minZ || pz >= bb.maxZ) continue;
            double up = bb.maxY - py, down = py - bb.minY, e = bb.maxX - px, w = px - bb.minX, s = bb.maxZ - pz, n = pz - bb.minZ;
            // a face is only a way out if no block is right behind it
            if (solidAt(world, bx, by + 1, bz) && bb.maxY >= by + 1 - 1e-6) up = 9;
            if (solidAt(world, bx, by - 1, bz) && bb.minY <= by + 1e-6) down = 9;
            if (solidAt(world, bx + 1, by, bz) && bb.maxX >= bx + 1 - 1e-6) e = 9;
            if (solidAt(world, bx - 1, by, bz) && bb.minX <= bx + 1e-6) w = 9;
            if (solidAt(world, bx, by, bz + 1) && bb.maxZ >= bz + 1 - 1e-6) s = 9;
            if (solidAt(world, bx, by, bz - 1) && bb.minZ <= bz + 1e-6) n = 9;
            double best = up * 0.8;
            double[] o = {0, 1, 0, up};
            if (down < best) { best = down; o = new double[]{0, -1, 0, down}; }
            if (e < best) { best = e; o = new double[]{1, 0, 0, e}; }
            if (w < best) { best = w; o = new double[]{-1, 0, 0, w}; }
            if (s < best) { best = s; o = new double[]{0, 0, 1, s}; }
            if (n < best) { o = new double[]{0, 0, -1, n}; }
            if (o[3] >= 9) return null;
            return o;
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
