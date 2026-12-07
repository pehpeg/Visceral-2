package com.visceral2.client;

import com.visceral2.V2Config;
import com.visceral2.common.Gore;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/** Hit effects drawn in pixels: slash streaks for blades, dust rings for blunt hits, a burst for crits, and a little camera shake. */
final class Fx {
    private Fx() {}

    private static final class Px {
        double x, y, z, vx, vy, vz;
        int color, age, life, delay;
        float size;
    }

    private static final List<Px> PX = new ArrayList<>();

    private static Px px(double x, double y, double z, int color, float size, int life) {
        Px p = new Px();
        p.x = x; p.y = y; p.z = z; p.color = color; p.size = size; p.life = life;
        if (PX.size() < 1500) PX.add(p);
        return p;
    }

    static void hit(double x, double y, double z, double dx, double dy, double dz, int weapon, boolean crit, BloodType t, int seed, float strength) {
        if (!V2Config.visuals.hitEffects) return;
        Random r = new Random(seed * 7L + 3);
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz) + 1e-6;
        dx /= l; dy /= l; dz /= l;
        // two directions across the hit
        double ax = -dz, ay = 0, az = dx;
        double al = Math.sqrt(ax * ax + az * az);
        if (al < 1e-3) { ax = 1; az = 0; al = 1; }
        ax /= al; az /= al;
        double bx = dy * az - dz * ay, by = dz * ax - dx * az, bz = dx * ay - dy * ax;
        if (weapon == Gore.SHARP || weapon == Gore.CHOP) {
            // a slash: an arc of pixels across the hit, drawn on over a couple of ticks
            double tilt = (r.nextDouble() - 0.5) * 1.6;
            double ux = ax * Math.cos(tilt) + bx * Math.sin(tilt), uy = ay * Math.cos(tilt) + by * Math.sin(tilt), uz = az * Math.cos(tilt) + bz * Math.sin(tilt);
            int n = crit ? 18 : 12;
            double len = crit ? 1.1 : 0.8;
            for (int i = 0; i < n; i++) {
                double s = (i / (double) (n - 1) - 0.5) * len;
                double bow = (0.25 - s * s) * 0.5;
                Px p = px(x + ux * s - dx * bow, y + uy * s - dy * bow, z + uz * s - dz * bow,
                        crit ? 0xfff2d0 : 0xf0f0f0, i % 3 == 0 ? 1.4f : 1f, 5 + i / 4);
                p.delay = i / 6;
            }
        } else if (weapon != Gore.MAGIC) {
            // an impact ring
            int n = crit ? 14 : 9;
            for (int i = 0; i < n; i++) {
                double a = i / (double) n * Math.PI * 2;
                double ex = ax * Math.cos(a) + bx * Math.sin(a), ey = ay * Math.cos(a) + by * Math.sin(a), ez = az * Math.cos(a) + bz * Math.sin(a);
                Px p = px(x - dx * 0.05, y - dy * 0.05, z - dz * 0.05, 0xe6e0d8, 1f, 5);
                double sp = 0.09 + r.nextDouble() * 0.03;
                p.vx = ex * sp; p.vy = ey * sp; p.vz = ez * sp;
            }
        }
        if (crit) {
            // a hard burst of bright pixels out the far side
            for (int i = 0; i < 10; i++) {
                Px p = px(x, y, z, i % 2 == 0 ? 0xffffff : 0xffe066, 1.2f, 4 + r.nextInt(3));
                double sp = 0.18 + r.nextDouble() * 0.15;
                p.vx = (dx + r.nextGaussian() * 0.5) * sp; p.vy = (dy + r.nextGaussian() * 0.5) * sp; p.vz = (dz + r.nextGaussian() * 0.5) * sp;
            }
        }
    }

    static void tick() {
        for (Iterator<Px> it = PX.iterator(); it.hasNext(); ) {
            Px p = it.next();
            if (p.delay > 0) { p.delay--; continue; }
            if (++p.age > p.life) { it.remove(); continue; }
            p.x += p.vx; p.y += p.vy; p.z += p.vz;
            p.vx *= 0.8; p.vy *= 0.8; p.vz *= 0.8;
        }
        if (shake > 0) shake = Math.max(0f, shake - 0.12f);
    }

    static void emit(BufferBuilder b, float pt, World w) {
        for (Px p : PX) {
            if (p.delay > 0) continue;
            float k = 1f - (p.age + pt) / (p.life + 1f);
            if (k <= 0) continue;
            Blood.cube(b, p.x + p.vx * pt, p.y + p.vy * pt, p.z + p.vz * pt, p.size / 32f * (0.5f + k * 0.5f), p.color, 1f);
        }
    }

    static void clear() {
        PX.clear();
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
