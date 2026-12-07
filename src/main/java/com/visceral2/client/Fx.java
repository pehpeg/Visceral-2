package com.visceral2.client;

import com.visceral2.V2Config;
import com.visceral2.common.Gore;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Hit effects. A blade leaves a crescent of light where it swept through: drawn on over two frames,
 * bright at its leading edge, thinning to points at both ends and fading in a quarter of a second,
 * in hard bands like everything else pixel-made here. A blunt hit flashes and throws short shock
 * lines out from the point of impact. Crits are bigger and gold. And a small camera shake.
 */
final class Fx {
    private Fx() {}

    private static final class Slash {
        double x, y, z;          // the hit
        double[] s;              // across the swing
        double[] n;              // the swing's curve
        double r, width;
        int age, life;
        int core, edge;
    }

    private static final class Impact {
        double x, y, z;
        double[][] rays;
        int age, life;
        float size;
        int color;
    }

    private static final List<Slash> SLASHES = new ArrayList<>();
    private static final List<Impact> IMPACTS = new ArrayList<>();

    static void hit(double x, double y, double z, double dx, double dy, double dz, int weapon, boolean crit, BloodType t, int seed, float strength) {
        if (!V2Config.visuals.hitEffects) return;
        Random r = new Random(seed * 7L + 3);
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz) + 1e-6;
        dx /= l; dy /= l; dz /= l;
        // across the blow, mostly level, tilted a little either way
        double ax = -dz, az = dx, al = Math.sqrt(ax * ax + az * az);
        if (al < 1e-3) { ax = 1; az = 0; al = 1; }
        ax /= al; az /= al;
        double[] side = {ax, 0, az};
        double[] up = {dy * az, dz * ax - dx * az, -dy * ax};
        double ul = Math.sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2]) + 1e-9;
        up[0] /= ul; up[1] /= ul; up[2] /= ul;
        if (weapon == Gore.SHARP || weapon == Gore.CHOP) {
            double tilt = (r.nextDouble() - 0.5) * 1.4;
            Slash s = new Slash();
            s.x = x - dx * 0.08; s.y = y - dy * 0.08; s.z = z - dz * 0.08;
            s.s = new double[]{side[0] * Math.cos(tilt) + up[0] * Math.sin(tilt), side[1] * Math.cos(tilt) + up[1] * Math.sin(tilt), side[2] * Math.cos(tilt) + up[2] * Math.sin(tilt)};
            s.n = new double[]{up[0] * Math.cos(tilt) - side[0] * Math.sin(tilt), up[1] * Math.cos(tilt) - side[1] * Math.sin(tilt), up[2] * Math.cos(tilt) - side[2] * Math.sin(tilt)};
            if (r.nextBoolean()) { s.s[0] = -s.s[0]; s.s[1] = -s.s[1]; s.s[2] = -s.s[2]; }
            s.r = (weapon == Gore.CHOP ? 0.75 : 0.65) * (crit ? 1.35 : 1);
            s.width = (weapon == Gore.CHOP ? 0.16 : 0.11) * (crit ? 1.4 : 1);
            s.life = crit ? 6 : 5;
            s.core = 0xffffff;
            s.edge = crit ? 0xffc23a : weapon == Gore.CHOP ? 0xffd8c8 : 0xcfe0ff;
            SLASHES.add(s);
        } else if (weapon != Gore.MAGIC) {
            Impact im = new Impact();
            im.x = x - dx * 0.05; im.y = y - dy * 0.05; im.z = z - dz * 0.05;
            int n = crit ? 10 : 7;
            im.rays = new double[n][];
            for (int i = 0; i < n; i++) {
                double a = (i + r.nextDouble() * 0.5) / n * Math.PI * 2;
                double ex = side[0] * Math.cos(a) + up[0] * Math.sin(a) - dx * 0.3, ey = side[1] * Math.cos(a) + up[1] * Math.sin(a) - dy * 0.3, ez = side[2] * Math.cos(a) + up[2] * Math.sin(a) - dz * 0.3;
                double el = Math.sqrt(ex * ex + ey * ey + ez * ez);
                im.rays[i] = new double[]{ex / el, ey / el, ez / el, 0.7 + r.nextDouble() * 0.6};
            }
            im.life = 4;
            im.size = (crit ? 0.55f : 0.38f) * Math.min(1.4f, 0.8f + strength * 0.2f);
            im.color = crit ? 0xffd060 : 0xfff4e8;
            IMPACTS.add(im);
        }
        if (SLASHES.size() > 40) SLASHES.remove(0);
        if (IMPACTS.size() > 40) IMPACTS.remove(0);
    }

    static void tick() {
        for (Iterator<Slash> it = SLASHES.iterator(); it.hasNext(); ) if (++it.next().age > 8) it.remove();
        for (Iterator<Impact> it = IMPACTS.iterator(); it.hasNext(); ) if (++it.next().age > 6) it.remove();
        if (shake > 0) shake = Math.max(0f, shake - 0.12f);
    }

    static void render(float pt, double cx, double cy, double cz) {
        if (SLASHES.isEmpty() && IMPACTS.isEmpty()) return;
        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GlStateManager.depthMask(false);
        GlStateManager.shadeModel(GL11.GL_SMOOTH);
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        b.setTranslation(-cx, -cy, -cz);
        for (Slash s : SLASHES) slash(b, s, pt, cx, cy, cz);
        for (Impact im : IMPACTS) impact(b, im, pt, cx, cy, cz);
        t.draw();
        b.setTranslation(0, 0, 0);
        GlStateManager.shadeModel(GL11.GL_FLAT);
        GlStateManager.depthMask(true);
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
        GlStateManager.enableTexture2D();
        GlStateManager.enableLighting();
        GlStateManager.popMatrix();
    }

    private static final int SEG = 18;
    private static final double SPAN = 1.15;

    private static void slash(BufferBuilder b, Slash s, float pt, double cx, double cy, double cz) {
        double age = s.age + pt;
        if (age > s.life) return;
        double head = Math.min(1, age / 1.6);             // drawn on over the first frames
        double fade = 1 - Math.max(0, (age - 1.2) / (s.life - 1.2));
        if (fade <= 0) return;
        double h = -SPAN + 2 * SPAN * head;
        double tail = h - 2 * SPAN * 0.85;
        double[][] pts = new double[SEG + 1][];
        double[] wid = new double[SEG + 1];
        double[] lit = new double[SEG + 1];
        for (int i = 0; i <= SEG; i++) {
            double th = tail + (h - tail) * i / SEG;
            if (th < -SPAN) th = -SPAN;
            double sn = Math.sin(th), cs = Math.cos(th);
            double bow = (1 - cs) * s.r * 0.55;
            pts[i] = new double[]{s.x + s.s[0] * s.r * sn - s.n[0] * bow, s.y + s.s[1] * s.r * sn - s.n[1] * bow, s.z + s.s[2] * s.r * sn - s.n[2] * bow};
            double u = (double) i / SEG;                     // 0 at the tail, 1 at the leading edge
            wid[i] = s.width * Math.sin(Math.PI * Math.min(1, u * 1.08)) * (0.35 + 0.65 * u);
            lit[i] = Math.pow(u, 1.6);
        }
        // three hard bands, outer glow to bright core
        double[] bands = {1.0, 0.62, 0.28};
        float[] alpha = {0.35f, 0.6f, 0.95f};
        int[] col = {s.edge, mix(s.edge, s.core, 0.5f), s.core};
        for (int band = 0; band < 3; band++) {
            for (int i = 0; i < SEG; i++) {
                double[] p0 = pts[i], p1 = pts[i + 1];
                double tx = p1[0] - p0[0], ty = p1[1] - p0[1], tz = p1[2] - p0[2];
                double vx = (p0[0] + p1[0]) / 2 - cx, vy = (p0[1] + p1[1]) / 2 - cy, vz = (p0[2] + p1[2]) / 2 - cz;
                double ox = ty * vz - tz * vy, oy = tz * vx - tx * vz, oz = tx * vy - ty * vx;
                double ol = Math.sqrt(ox * ox + oy * oy + oz * oz) + 1e-9;
                ox /= ol; oy /= ol; oz /= ol;
                double w0 = wid[i] * bands[band] * 0.5, w1 = wid[i + 1] * bands[band] * 0.5;
                int a0 = (int) (255 * alpha[band] * fade * (0.25 + 0.75 * lit[i])), a1 = (int) (255 * alpha[band] * fade * (0.25 + 0.75 * lit[i + 1]));
                int c = col[band];
                int r = (c >> 16) & 255, g = (c >> 8) & 255, bl = c & 255;
                b.pos(p0[0] - ox * w0, p0[1] - oy * w0, p0[2] - oz * w0).color(r, g, bl, a0).endVertex();
                b.pos(p1[0] - ox * w1, p1[1] - oy * w1, p1[2] - oz * w1).color(r, g, bl, a1).endVertex();
                b.pos(p1[0] + ox * w1, p1[1] + oy * w1, p1[2] + oz * w1).color(r, g, bl, a1).endVertex();
                b.pos(p0[0] + ox * w0, p0[1] + oy * w0, p0[2] + oz * w0).color(r, g, bl, a0).endVertex();
            }
        }
    }

    private static void impact(BufferBuilder b, Impact im, float pt, double cx, double cy, double cz) {
        double age = im.age + pt;
        if (age > im.life) return;
        double k = age / im.life;
        double fade = 1 - k;
        int r = (im.color >> 16) & 255, g = (im.color >> 8) & 255, bl = im.color & 255;
        double vx = im.x - cx, vy = im.y - cy, vz = im.z - cz;
        double vl = Math.sqrt(vx * vx + vy * vy + vz * vz) + 1e-9;
        vx /= vl; vy /= vl; vz /= vl;
        // a flash: a square facing you, quickly shrinking
        double fs = im.size * 0.45 * (1 - k * 0.8);
        double[] u = perp(vx, vy, vz), w = {vy * u[2] - vz * u[1], vz * u[0] - vx * u[2], vx * u[1] - vy * u[0]};
        int fa = (int) (220 * fade * fade);
        b.pos(im.x - u[0] * fs - w[0] * fs, im.y - u[1] * fs - w[1] * fs, im.z - u[2] * fs - w[2] * fs).color(r, g, bl, fa).endVertex();
        b.pos(im.x + u[0] * fs - w[0] * fs, im.y + u[1] * fs - w[1] * fs, im.z + u[2] * fs - w[2] * fs).color(r, g, bl, fa).endVertex();
        b.pos(im.x + u[0] * fs + w[0] * fs, im.y + u[1] * fs + w[1] * fs, im.z + u[2] * fs + w[2] * fs).color(r, g, bl, fa).endVertex();
        b.pos(im.x - u[0] * fs + w[0] * fs, im.y - u[1] * fs + w[1] * fs, im.z - u[2] * fs + w[2] * fs).color(r, g, bl, fa).endVertex();
        // shock lines flying out
        for (double[] ray : im.rays) {
            double d0 = im.size * (0.25 + k * 0.9) * ray[3], d1 = d0 + im.size * 0.35 * (1 - k * 0.5) * ray[3];
            double p0x = im.x + ray[0] * d0, p0y = im.y + ray[1] * d0, p0z = im.z + ray[2] * d0;
            double p1x = im.x + ray[0] * d1, p1y = im.y + ray[1] * d1, p1z = im.z + ray[2] * d1;
            double ox = ray[1] * vz - ray[2] * vy, oy = ray[2] * vx - ray[0] * vz, oz = ray[0] * vy - ray[1] * vx;
            double ol = Math.sqrt(ox * ox + oy * oy + oz * oz) + 1e-9;
            double hw = 0.022 * (1 - k * 0.5);
            ox = ox / ol * hw; oy = oy / ol * hw; oz = oz / ol * hw;
            int a = (int) (255 * fade);
            b.pos(p0x - ox, p0y - oy, p0z - oz).color(r, g, bl, a).endVertex();
            b.pos(p1x - ox, p1y - oy, p1z - oz).color(r, g, bl, a / 3).endVertex();
            b.pos(p1x + ox, p1y + oy, p1z + oz).color(r, g, bl, a / 3).endVertex();
            b.pos(p0x + ox, p0y + oy, p0z + oz).color(r, g, bl, a).endVertex();
        }
    }

    private static double[] perp(double x, double y, double z) {
        double ax = Math.abs(y) < 0.9 ? 0 : 1, ay = Math.abs(y) < 0.9 ? 1 : 0;
        double px = ay * z, py = -ax * z, pz = ax * y - ay * x;
        double l = Math.sqrt(px * px + py * py + pz * pz) + 1e-9;
        return new double[]{px / l, py / l, pz / l};
    }

    private static int mix(int a, int b, float t) {
        return Tex.mix(a, b, t);
    }

    static void clear() {
        SLASHES.clear();
        IMPACTS.clear();
        shake = 0;
    }

    // ------------------------------------------------------------------ camera shake

    static float shake;
    private static final Random SHAKE = new Random();

    static void shake(float amount) {
        if (V2Config.visuals.screenShake) shake = Math.min(1.5f, shake + amount);
    }

    static float[] shakeAngles() {
        if (shake <= 0) return null;
        float s = shake * shake;
        return new float[]{(SHAKE.nextFloat() - 0.5f) * 2.5f * s, (SHAKE.nextFloat() - 0.5f) * 2.5f * s, (SHAKE.nextFloat() - 0.5f) * 3f * s};
    }
}
