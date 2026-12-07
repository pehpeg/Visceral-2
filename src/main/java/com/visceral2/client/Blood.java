package com.visceral2.client;

import com.visceral2.V2Config;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Pixel blood. Droplets and bits fly as little cubes a pixel or two across; where they land they
 * paint pixels onto the block face, on the same 16x16 grid as the block's own texture, so stains look
 * like part of the world. Blood runs down walls a pixel at a time, drips from ceilings, pools under
 * bodies, dries dark and crumbles away pixel by pixel when it's old.
 */
final class Blood {
    private Blood() {}

    // ------------------------------------------------------------------ flying bits

    static final class Drop {
        double x, y, z, px, py, pz, vx, vy, vz;
        float size;          // pixels
        int color;
        boolean stains, glow, bounce;
        float gravity = 1f, drag = 0.98f;
        int life, age;
        int rest;            // ticks lying still (bits on the ground)
        boolean resting;
    }

    static final List<Drop> DROPS = new ArrayList<>();
    static int now;

    static Drop drop(double x, double y, double z, double vx, double vy, double vz, float size, int color) {
        Drop d = new Drop();
        d.x = d.px = x; d.y = d.py = y; d.z = d.pz = z;
        d.vx = vx; d.vy = vy; d.vz = vz;
        d.size = size; d.color = color; d.life = 60;
        if (DROPS.size() < V2Config.visuals.maxDroplets) DROPS.add(d);
        return d;
    }

    /**
     * Blood out of a hit, mostly along dir, spreading; amount ~0.3 (graze) to 3 (crushing blow).
     * The same seed gives every player the same spray.
     */
    static void spray(double x, double y, double z, double dx, double dy, double dz, BloodType t, float amount, int seed, float spread) {
        float k = (float) V2Config.visuals.bloodAmount;
        if (k <= 0) return;
        Random r = new Random(seed);
        int n = (int) ((5 + amount * 16) * k);
        for (int i = 0; i < n; i++) {
            double sp = (0.08 + r.nextDouble() * 0.28) * (0.6 + amount * 0.25);
            double ex = dx + r.nextGaussian() * spread, ey = dy + r.nextGaussian() * spread + 0.25, ez = dz + r.nextGaussian() * spread;
            double l = Math.sqrt(ex * ex + ey * ey + ez * ez) + 1e-6;
            float f = r.nextFloat();
            float size = f < 0.72f ? 1f : f < 0.97f ? 2f : 3f;
            bit(t, x, y, z, ex / l * sp, ey / l * sp, ez / l * sp, size, r);
        }
    }

    /** One bit of whatever a creature is full of. */
    static void bit(BloodType t, double x, double y, double z, double vx, double vy, double vz, float size, Random r) {
        Drop d;
        switch (t) {
            case BONE:
                d = drop(x, y, z, vx, vy, vz, size, r.nextBoolean() ? t.fresh : t.deep);
                d.bounce = true; d.life = 200;
                break;
            case METAL:
                d = drop(x, y, z, vx * 1.6, vy * 1.4, vz * 1.6, 1f, r.nextFloat() < 0.6f ? 0xffe9a0 : 0xffc040);
                d.glow = true; d.gravity = 0.6f; d.life = 8 + r.nextInt(10); d.bounce = true;
                break;
            case EMBER:
                d = drop(x, y, z, vx, Math.abs(vy) * 0.6, vz, size, r.nextBoolean() ? t.fresh : t.deep);
                d.glow = true; d.gravity = -0.15f; d.drag = 0.92f; d.life = 15 + r.nextInt(20);
                break;
            case ECTO:
                d = drop(x, y, z, vx * 0.5, vy * 0.4, vz * 0.5, size + 1, r.nextBoolean() ? t.fresh : t.deep);
                d.glow = true; d.gravity = -0.05f; d.drag = 0.9f; d.life = 12 + r.nextInt(15);
                break;
            default:
                d = drop(x, y, z, vx, vy, vz, size, r.nextFloat() < 0.6f ? t.fresh : t.deep);
                d.stains = true; d.life = 80;
        }
    }

    /** Chunks of meat and bone flying out of a crushed or burst part. */
    static void chunks(double x, double y, double z, double dx, double dy, double dz, BloodType t, int n, int seed) {
        Random r = new Random(seed ^ 0x5bd1e995);
        for (int i = 0; i < n; i++) {
            double sp = 0.12 + r.nextDouble() * 0.3;
            double ex = dx * 0.6 + r.nextGaussian() * 0.6, ey = Math.abs(dy) * 0.4 + 0.5 + r.nextDouble() * 0.6, ez = dz * 0.6 + r.nextGaussian() * 0.6;
            double l = Math.sqrt(ex * ex + ey * ey + ez * ez) + 1e-6;
            float pick = r.nextFloat();
            int c = t.liquid() || t == BloodType.BONE ? (pick < 0.5f ? t.meatLight : pick < 0.8f ? t.meatDark : t.bone) : (pick < 0.5f ? t.fresh : t.deep);
            Drop d = drop(x, y, z, ex / l * sp, ey / l * sp, ez / l * sp, r.nextFloat() < 0.7f ? 2f : 3f, c);
            d.bounce = true;
            d.stains = t.liquid();
            d.life = 220 + r.nextInt(100);
            d.glow = t.glows();
        }
    }

    // ------------------------------------------------------------------ stains

    static final class Canvas {
        final BlockPos pos;
        final EnumFacing face;
        final double plane;
        final int[] col = new int[256];
        final int[] born = new int[256];
        final boolean[] ok = new boolean[256];
        int light = 15;
        int count;
        float bright = 1f;
        float[] geom;
        boolean dirty = true;
        int built = -999;

        Canvas(BlockPos pos, EnumFacing face, double plane) {
            this.pos = pos; this.face = face; this.plane = plane;
        }
    }

    private static final Map<Long, Canvas> CANVAS = new LinkedHashMap<>(256, 0.75f, false);

    private static long key(BlockPos p, EnumFacing f) {
        return p.toLong() * 6 + f.getIndex();
    }

    /** Paints one pixel of the world's 16x16-per-block grid on a face: U and V are global pixel coordinates across the face. */
    static boolean paint(World w, EnumFacing face, double plane, int U, int V, int color) {
        BlockPos pos = blockOf(face, plane, U, V);
        long k = key(pos, face);
        Canvas c = CANVAS.get(k);
        if (c == null) {
            if (CANVAS.size() >= V2Config.visuals.maxStains) {
                Iterator<Map.Entry<Long, Canvas>> it = CANVAS.entrySet().iterator();
                if (it.hasNext()) { it.next(); it.remove(); }
            }
            if (V2Config.visuals.maxStains <= 0) return false;
            c = new Canvas(pos, face, plane);
            if (!survey(w, c)) return false;
            CANVAS.put(k, c);
        } else if (Math.abs(c.plane - plane) > 0.02) {
            return false;
        }
        int i = (V & 15) * 16 + (U & 15);
        if (!c.ok[i]) return false;
        if (c.col[i] == 0) c.count++;
        c.col[i] = color | 0xff000000;
        c.born[i] = now;
        c.dirty = true;
        return true;
    }

    /** Is there a surface at this plane? Which of its pixels are on it? */
    private static boolean survey(World w, Canvas c) {
        IBlockState st = w.getBlockState(c.pos);
        if (st.getMaterial() == Material.AIR || !st.getMaterial().blocksMovement()) return false;
        List<AxisAlignedBB> boxes = new ArrayList<>();
        try {
            st.addCollisionBoxToList(w, c.pos, new AxisAlignedBB(c.pos), boxes, null, false);
        } catch (Throwable t) {
            return false;
        }
        // something solid right in front of the face hides it
        BlockPos front = c.pos.offset(c.face);
        IBlockState fs = w.getBlockState(front);
        boolean frontFull = fs.isOpaqueCube() && isOnBoundary(c);
        if (frontFull) return false;
        boolean any = false;
        for (AxisAlignedBB bb : boxes) {
            double fp = facePlane(bb, c.face);
            if (Math.abs(fp - c.plane) > 0.01) continue;
            for (int v = 0; v < 16; v++) for (int u = 0; u < 16; u++) {
                double cu = (u + 0.5) / 16.0, cv = (v + 0.5) / 16.0;
                if (covers(bb, c, cu, cv)) { c.ok[v * 16 + u] = true; any = true; }
            }
        }
        c.light = w.getCombinedLight(front, 0);
        c.bright = brightness(w, front);
        return any;
    }

    private static boolean isOnBoundary(Canvas c) {
        double f = c.plane - Math.floor(c.plane);
        return f < 0.01 || f > 0.99;
    }

    private static double facePlane(AxisAlignedBB bb, EnumFacing f) {
        switch (f) {
            case UP: return bb.maxY;
            case DOWN: return bb.minY;
            case SOUTH: return bb.maxZ;
            case NORTH: return bb.minZ;
            case EAST: return bb.maxX;
            default: return bb.minX;
        }
    }

    /** Does the box cover pixel (cu, cv) (fractions across the block) of this face? */
    private static boolean covers(AxisAlignedBB bb, Canvas c, double cu, double cv) {
        BlockPos p = c.pos;
        switch (c.face) {
            case UP: case DOWN:
                return p.getX() + cu > bb.minX && p.getX() + cu < bb.maxX && p.getZ() + cv > bb.minZ && p.getZ() + cv < bb.maxZ;
            case NORTH: case SOUTH:
                return p.getX() + cu > bb.minX && p.getX() + cu < bb.maxX && p.getY() + cv > bb.minY && p.getY() + cv < bb.maxY;
            default:
                return p.getZ() + cu > bb.minZ && p.getZ() + cu < bb.maxZ && p.getY() + cv > bb.minY && p.getY() + cv < bb.maxY;
        }
    }

    /** The block whose face this is. */
    private static BlockPos blockOf(EnumFacing f, double plane, int U, int V) {
        int along = f.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? MathHelper.floor(plane - 1e-3) : MathHelper.floor(plane + 1e-3);
        int bu = U >> 4, bv = V >> 4;
        switch (f.getAxis()) {
            case Y: return new BlockPos(bu, along, bv);
            case Z: return new BlockPos(bu, bv, along);
            default: return new BlockPos(along, bv, bu);
        }
    }

    /** Global pixel coordinates (U, V) of a world point on a face. */
    static int[] uv(EnumFacing f, double x, double y, double z) {
        switch (f.getAxis()) {
            case Y: return new int[]{MathHelper.floor(x * 16), MathHelper.floor(z * 16)};
            case Z: return new int[]{MathHelper.floor(x * 16), MathHelper.floor(y * 16)};
            default: return new int[]{MathHelper.floor(z * 16), MathHelper.floor(y * 16)};
        }
    }

    static double planeOf(EnumFacing f, Vec3d hit) {
        switch (f.getAxis()) {
            case Y: return hit.y;
            case Z: return hit.z;
            default: return hit.x;
        }
    }

    /** A splat where a drop hit: round, with bits thrown out the way it was going. */
    static void splat(World w, RayTraceResult hit, Drop d, Random r) {
        EnumFacing f = hit.sideHit;
        double plane = planeOf(f, hit.hitVec);
        // snap the plane onto the block's own face (hit vectors are a hair off)
        double snapped = Math.round(plane * 16) / 16.0;
        if (Math.abs(snapped - plane) < 0.02) plane = snapped;
        int[] c = uv(f, hit.hitVec.x, hit.hitVec.y, hit.hitVec.z);
        // the drop's speed along the face, in face pixels
        double tu, tv;
        switch (f.getAxis()) {
            case Y: tu = d.vx; tv = d.vz; break;
            case Z: tu = d.vx; tv = d.vy; break;
            default: tu = d.vz; tv = d.vy;
        }
        double ts = Math.sqrt(tu * tu + tv * tv);
        float rad = d.size * 0.55f + (float) Math.min(1.2, ts * 2.5);
        int color = d.color;
        int ir = (int) Math.ceil(rad);
        for (int dv = -ir; dv <= ir; dv++) for (int du = -ir; du <= ir; du++) {
            double dist = Math.sqrt(du * du + dv * dv);
            if (dist <= rad * (0.75 + r.nextDouble() * 0.4)) paint(w, f, plane, c[0] + du, c[1] + dv, shade(color, r));
        }
        // a streak the way it was going
        if (ts > 0.08) {
            int len = (int) Math.min(6, ts * 14 * d.size * 0.5 + 1);
            double ux = tu / ts, vx = tv / ts;
            for (int s = 1; s <= len; s++) {
                if (r.nextFloat() < 0.15f) continue;
                paint(w, f, plane, c[0] + (int) Math.round(ux * s * 1.3), c[1] + (int) Math.round(vx * s * 1.3), shade(color, r));
            }
        }
        // a few specks around
        int specks = d.size >= 2 ? 1 + r.nextInt(3) : r.nextInt(2);
        for (int s = 0; s < specks; s++) {
            double a = r.nextDouble() * Math.PI * 2, dist = rad + 1 + r.nextDouble() * 2.5;
            paint(w, f, plane, c[0] + (int) Math.round(Math.cos(a) * dist), c[1] + (int) Math.round(Math.sin(a) * dist), shade(color, r));
        }
        // runs down walls, drips from ceilings
        if (f.getAxis() != EnumFacing.Axis.Y && (d.size >= 2 || r.nextFloat() < 0.25f)) {
            Run run = new Run();
            run.face = f; run.plane = plane; run.u = c[0] + r.nextInt(3) - 1; run.v = c[1] - ir;
            run.left = 2 + r.nextInt(5 + (int) d.size * 2); run.every = 3 + r.nextInt(5); run.color = d.color;
            RUNS.add(run);
        } else if (f == EnumFacing.DOWN && r.nextFloat() < 0.6f) {
            Run run = new Run();
            run.fall = true; run.x = hit.hitVec.x; run.y = hit.hitVec.y - 0.03; run.z = hit.hitVec.z; run.color = d.color;
            run.left = 1 + r.nextInt(3); run.every = 15 + r.nextInt(40);
            RUNS.add(run);
        }
    }

    static int shade(int c, Random r) {
        float k = 0.82f + r.nextFloat() * 0.3f;
        int rr = Math.min(255, (int) (((c >> 16) & 255) * k)), gg = Math.min(255, (int) (((c >> 8) & 255) * k)), bb = Math.min(255, (int) ((c & 255) * k));
        return rr << 16 | gg << 8 | bb;
    }

    // ------------------------------------------------------------------ runs and drips

    static final class Run {
        EnumFacing face;
        double plane, x, y, z;
        int u, v, left, every, t, color;
        boolean fall;
    }

    static final List<Run> RUNS = new ArrayList<>();

    // ------------------------------------------------------------------ pools

    static final class Pool {
        double x, z, plane;
        float r, target, drawn = -1;
        int color, seed, delay;
        BloodType t;
    }

    static final List<Pool> POOLS = new ArrayList<>();

    /** A pool spreading on the floor under (x, y, z), up to radius blocks across. */
    static void pool(World w, double x, double y, double z, float radius, BloodType t, int seed, int delay) {
        if (!t.liquid() || V2Config.visuals.bloodAmount <= 0) return;
        RayTraceResult hit = w.rayTraceBlocks(new Vec3d(x, y + 0.4, z), new Vec3d(x, y - 2.5, z), false, true, false);
        if (hit == null || hit.typeOfHit != RayTraceResult.Type.BLOCK || hit.sideHit != EnumFacing.UP) return;
        Pool p = new Pool();
        p.x = x; p.z = z; p.plane = hit.hitVec.y;
        double snapped = Math.round(p.plane * 16) / 16.0;
        if (Math.abs(snapped - p.plane) < 0.02) p.plane = snapped;
        p.target = (float) Math.min(2.2, radius * Math.sqrt(V2Config.visuals.bloodAmount));
        p.r = 0.05f; p.t = t; p.color = t.deep; p.seed = seed; p.delay = delay;
        POOLS.add(p);
        if (POOLS.size() > 64) POOLS.remove(0);
    }

    // ------------------------------------------------------------------ ticking

    static void tick(World w) {
        now++;
        Random r = new Random(now * 31L);
        for (Iterator<Drop> it = DROPS.iterator(); it.hasNext(); ) {
            Drop d = it.next();
            d.px = d.x; d.py = d.y; d.pz = d.z;
            if (++d.age > d.life) { it.remove(); continue; }
            if (d.resting) {
                if (++d.rest > 1) continue;
            }
            d.vy -= 0.045 * d.gravity;
            d.vx *= d.drag; d.vy *= d.drag; d.vz *= d.drag;
            Vec3d a = new Vec3d(d.x, d.y, d.z), b = new Vec3d(d.x + d.vx, d.y + d.vy, d.z + d.vz);
            RayTraceResult hit = d.gravity > 0 || d.bounce ? w.rayTraceBlocks(a, b, false, true, false) : null;
            if (hit != null && hit.typeOfHit == RayTraceResult.Type.BLOCK) {
                if (d.stains) splat(w, hit, d, r);
                if (d.bounce) {
                    Vec3d hv = hit.hitVec;
                    EnumFacing f = hit.sideHit;
                    d.x = hv.x + f.getXOffset() * 0.02; d.y = hv.y + f.getYOffset() * 0.02; d.z = hv.z + f.getZOffset() * 0.02;
                    if (f.getAxis() == EnumFacing.Axis.Y) d.vy = -d.vy * 0.3; else if (f.getAxis() == EnumFacing.Axis.X) d.vx = -d.vx * 0.3; else d.vz = -d.vz * 0.3;
                    d.vx *= 0.6; d.vz *= 0.6;
                    if (f == EnumFacing.UP && Math.abs(d.vy) < 0.05) { d.vy = 0; d.vx = 0; d.vz = 0; d.resting = true; d.stains = false; }
                    if (d.glow && !d.stains && d.life > d.age + 4 && d.gravity < 1) d.life = d.age + 4;
                    continue;
                }
                it.remove();
                continue;
            }
            d.x = b.x; d.y = b.y; d.z = b.z;
            BlockPos bp = new BlockPos(d.x, d.y, d.z);
            if (d.stains && w.getBlockState(bp).getMaterial().isLiquid()) { it.remove(); }
        }
        for (Iterator<Run> it = RUNS.iterator(); it.hasNext(); ) {
            Run run = it.next();
            if (++run.t < run.every) continue;
            run.t = 0;
            if (run.fall) {
                Drop d = drop(run.x, run.y, run.z, 0, -0.02, 0, 1f, run.color);
                d.stains = true;
                if (--run.left <= 0) it.remove();
                continue;
            }
            run.v--;
            if (!paint(w, run.face, run.plane, run.u, run.v, shade(run.color, r)) || --run.left <= 0) it.remove();
        }
        for (Iterator<Pool> it = POOLS.iterator(); it.hasNext(); ) {
            Pool p = it.next();
            if (p.delay > 0) { p.delay--; continue; }
            p.r = Math.min(p.target, p.r + 0.018f);
            if (p.r - p.drawn >= 1f / 16f) {
                drawPool(w, p);
                p.drawn = p.r;
            }
            if (p.r >= p.target) it.remove();
        }
        if (now % 20 == 0) {
            int life = V2Config.visuals.bloodSeconds * 20;
            for (Iterator<Canvas> it = CANVAS.values().iterator(); it.hasNext(); ) {
                Canvas c = it.next();
                boolean alive = false;
                for (int i = 0; i < 256 && !alive; i++) if (c.col[i] != 0 && now - c.born[i] < life) alive = true;
                if (!alive) { it.remove(); continue; }
                c.dirty = true;
                if (now % 100 == 0) {
                    IBlockState st = w.getBlockState(c.pos);
                    if (!st.getMaterial().blocksMovement()) { it.remove(); continue; }
                    c.bright = brightness(w, c.pos.offset(c.face));
                }
            }
        }
    }

    private static void drawPool(World w, Pool p) {
        Random r = new Random(p.seed);
        float[] wob = new float[16];
        for (int i = 0; i < 16; i++) wob[i] = 0.75f + r.nextFloat() * 0.45f;
        int cu = MathHelper.floor(p.x * 16), cv = MathHelper.floor(p.z * 16);
        int ir = (int) Math.ceil(p.r * 16 * 1.25f);
        float in = p.drawn * 16 * 0.75f;
        for (int dv = -ir; dv <= ir; dv++) for (int du = -ir; du <= ir; du++) {
            double dist = Math.sqrt(du * du + dv * dv);
            if (dist < in) continue;
            double ang = Math.atan2(dv, du);
            int k = (int) ((ang + Math.PI) / (2 * Math.PI) * 16) & 15;
            float edge = p.r * 16 * (wob[k] + (wob[(k + 1) & 15] - wob[k]) * 0.5f);
            if (dist > edge) continue;
            Random pr = new Random((cu + du) * 73856093L ^ (cv + dv) * 19349663L);
            int c = dist > edge - 1.5 ? p.t.fresh : p.color;
            paint(w, EnumFacing.UP, p.plane, cu + du, cv + dv, shade(c, pr));
        }
    }

    static void clear() {
        DROPS.clear();
        CANVAS.clear();
        RUNS.clear();
        POOLS.clear();
    }

    static int stains() {
        return CANVAS.size();
    }

    // ------------------------------------------------------------------ drawing

    private static float brightness(World w, BlockPos p) {
        return Math.max(0.08f, w.getLightBrightness(p));
    }

    static void render(World w, float pt, double cx, double cy, double cz) {
        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.enableCull();
        GlStateManager.disableBlend();
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1f, -10f);
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        b.setTranslation(-cx, -cy, -cz);
        int life = V2Config.visuals.bloodSeconds * 20;
        for (Canvas c : CANVAS.values()) {
            double ddx = c.pos.getX() + 0.5 - cx, ddy = c.pos.getY() + 0.5 - cy, ddz = c.pos.getZ() + 0.5 - cz;
            if (ddx * ddx + ddy * ddy + ddz * ddz > 80 * 80) continue;
            if (c.dirty || now - c.built > 20) build(c, life);
            emit(b, c);
        }
        t.draw();
        GlStateManager.disablePolygonOffset();
        // the bits still flying
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (Drop d : DROPS) {
            double x = d.px + (d.x - d.px) * pt, y = d.py + (d.y - d.py) * pt, z = d.pz + (d.z - d.pz) * pt;
            double ddx = x - cx, ddy = y - cy, ddz = z - cz;
            if (ddx * ddx + ddy * ddy + ddz * ddz > 64 * 64) continue;
            float br = d.glow ? 1f : brightness(w, new BlockPos(x, y, z));
            float fade = d.resting && d.life - d.age < 40 ? Math.max(0f, (d.life - d.age) / 40f) : 1f;
            float s = d.size / 16f * 0.5f * (d.glow && d.gravity < 1 ? Math.max(0.3f, 1f - (float) d.age / d.life) : fade);
            cube(b, x, y, z, s, d.color, br);
        }
        Fx.emit(b, pt, w);
        t.draw();
        b.setTranslation(0, 0, 0);
        GlStateManager.enableTexture2D();
        GlStateManager.enableLighting();
        GlStateManager.popMatrix();
    }

    /** Rows of same-coloured pixels as single quads. */
    private static void build(Canvas c, int life) {
        c.dirty = false;
        c.built = now;
        List<Float> g = new ArrayList<>();
        for (int v = 0; v < 16; v++) {
            int u = 0;
            while (u < 16) {
                int col = shown(c, v * 16 + u, life);
                if (col == 0) { u++; continue; }
                int u1 = u + 1;
                while (u1 < 16 && shown(c, v * 16 + u1, life) == col) u1++;
                g.add((float) u); g.add((float) u1); g.add((float) v); g.add(Float.intBitsToFloat(col));
                u = u1;
            }
        }
        c.geom = new float[g.size()];
        for (int i = 0; i < c.geom.length; i++) c.geom[i] = g.get(i);
    }

    /** A pixel's colour now: fresh red darkening to dried brown, gone pixel by pixel at the end of its life. */
    private static int shown(Canvas c, int i, int life) {
        int col = c.col[i];
        if (col == 0) return 0;
        int age = now - c.born[i];
        if (age >= life) return 0;
        float fadeStart = life * 0.8f;
        if (age > fadeStart) {
            float k = (age - fadeStart) / (life - fadeStart);
            int h = (i * 0x9E3779B1) >>> 24;
            if (h / 255f < k) return 0;
        }
        float dry = Math.min(1f, age / 900f) * 0.7f;
        int dried = Tex.mix(col & 0xffffff, 0x2a1008, 0.55f);
        return 0xff000000 | Tex.mix(col & 0xffffff, dried, dry);
    }

    private static void emit(BufferBuilder b, Canvas c) {
        if (c.geom == null) return;
        float br = c.bright;
        double eps = 0.0025;
        EnumFacing f = c.face;
        double pl = c.plane + (f.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? eps : -eps);
        int bu, bv;
        switch (f.getAxis()) {
            case Y: bu = c.pos.getX(); bv = c.pos.getZ(); break;
            case Z: bu = c.pos.getX(); bv = c.pos.getY(); break;
            default: bu = c.pos.getZ(); bv = c.pos.getY();
        }
        for (int i = 0; i < c.geom.length; i += 4) {
            double u0 = bu + c.geom[i] / 16.0, u1 = bu + c.geom[i + 1] / 16.0, v0 = bv + c.geom[i + 2] / 16.0, v1 = v0 + 1 / 16.0;
            int col = Float.floatToRawIntBits(c.geom[i + 3]);
            int r = (int) (((col >> 16) & 255) * br), g = (int) (((col >> 8) & 255) * br), bl = (int) ((col & 255) * br);
            switch (f) {
                case UP:
                    b.pos(u0, pl, v0).color(r, g, bl, 255).endVertex(); b.pos(u0, pl, v1).color(r, g, bl, 255).endVertex();
                    b.pos(u1, pl, v1).color(r, g, bl, 255).endVertex(); b.pos(u1, pl, v0).color(r, g, bl, 255).endVertex();
                    break;
                case DOWN:
                    b.pos(u0, pl, v0).color(r, g, bl, 255).endVertex(); b.pos(u1, pl, v0).color(r, g, bl, 255).endVertex();
                    b.pos(u1, pl, v1).color(r, g, bl, 255).endVertex(); b.pos(u0, pl, v1).color(r, g, bl, 255).endVertex();
                    break;
                case SOUTH:
                    b.pos(u0, v0, pl).color(r, g, bl, 255).endVertex(); b.pos(u1, v0, pl).color(r, g, bl, 255).endVertex();
                    b.pos(u1, v1, pl).color(r, g, bl, 255).endVertex(); b.pos(u0, v1, pl).color(r, g, bl, 255).endVertex();
                    break;
                case NORTH:
                    b.pos(u0, v0, pl).color(r, g, bl, 255).endVertex(); b.pos(u0, v1, pl).color(r, g, bl, 255).endVertex();
                    b.pos(u1, v1, pl).color(r, g, bl, 255).endVertex(); b.pos(u1, v0, pl).color(r, g, bl, 255).endVertex();
                    break;
                case EAST:
                    b.pos(pl, v0, u0).color(r, g, bl, 255).endVertex(); b.pos(pl, v1, u0).color(r, g, bl, 255).endVertex();
                    b.pos(pl, v1, u1).color(r, g, bl, 255).endVertex(); b.pos(pl, v0, u1).color(r, g, bl, 255).endVertex();
                    break;
                default:
                    b.pos(pl, v0, u0).color(r, g, bl, 255).endVertex(); b.pos(pl, v0, u1).color(r, g, bl, 255).endVertex();
                    b.pos(pl, v1, u1).color(r, g, bl, 255).endVertex(); b.pos(pl, v1, u0).color(r, g, bl, 255).endVertex();
            }
        }
    }

    /** A little axis-aligned cube, half-size s, shaded per face. */
    static void cube(BufferBuilder b, double x, double y, double z, float s, int color, float br) {
        int r0 = (color >> 16) & 255, g0 = (color >> 8) & 255, b0 = color & 255;
        float[] shade = {1f, 0.55f, 0.8f, 0.8f, 0.68f, 0.68f};
        double x0 = x - s, x1 = x + s, y0 = y - s, y1 = y + s, z0 = z - s, z1 = z + s;
        for (int f = 0; f < 6; f++) {
            float k = shade[f] * br;
            int r = (int) (r0 * k), g = (int) (g0 * k), bl = (int) (b0 * k);
            switch (f) {
                case 0: q(b, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, bl); break;
                case 1: q(b, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, bl); break;
                case 2: q(b, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, r, g, bl); break;
                case 3: q(b, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, bl); break;
                case 4: q(b, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, bl); break;
                default: q(b, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, r, g, bl);
            }
        }
    }

    private static void q(BufferBuilder b, double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz,
                          double dx, double dy, double dz, int r, int g, int bl) {
        b.pos(ax, ay, az).color(r, g, bl, 255).endVertex();
        b.pos(bx, by, bz).color(r, g, bl, 255).endVertex();
        b.pos(cx, cy, cz).color(r, g, bl, 255).endVertex();
        b.pos(dx, dy, dz).color(r, g, bl, 255).endVertex();
    }

    /** A drop falling from an entity's wound. */
    static void drip(Entity e, double x, double y, double z, BloodType t, Random r) {
        if (!t.liquid()) return;
        Drop d = drop(x, y, z, (r.nextDouble() - 0.5) * 0.02, -0.02, (r.nextDouble() - 0.5) * 0.02, r.nextFloat() < 0.8f ? 1f : 2f, r.nextBoolean() ? t.fresh : t.deep);
        d.stains = true;
    }
}
