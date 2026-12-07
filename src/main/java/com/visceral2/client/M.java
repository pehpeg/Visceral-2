package com.visceral2.client;

import net.minecraft.client.model.ModelRenderer;
import net.minecraft.util.math.MathHelper;

/** Small maths: 4x4 matrices (row-major floats) for models, and vectors/quaternions (doubles) for physics. */
final class M {
    private M() {}

    static final float S = 0.0625f;

    // ------------------------------------------------------------------ 4x4, row-major

    static float[] ident() {
        return new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    static float[] translate(float x, float y, float z) {
        float[] m = ident();
        m[3] = x; m[7] = y; m[11] = z;
        return m;
    }

    static float[] scale(float x, float y, float z) {
        float[] m = ident();
        m[0] = x; m[5] = y; m[10] = z;
        return m;
    }

    static float[] rotY(float deg) {
        float r = (float) Math.toRadians(deg), c = MathHelper.cos(r), s = MathHelper.sin(r);
        return new float[]{c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0, 0, 0, 0, 1};
    }

    static float[] rotXr(float rad) {
        float c = MathHelper.cos(rad), s = MathHelper.sin(rad);
        return new float[]{1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0, 0, 0, 0, 1};
    }

    static float[] rotYr(float rad) {
        float c = MathHelper.cos(rad), s = MathHelper.sin(rad);
        return new float[]{c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0, 0, 0, 0, 1};
    }

    static float[] rotZr(float rad) {
        float c = MathHelper.cos(rad), s = MathHelper.sin(rad);
        return new float[]{c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    /** A part's own transform, as ModelRenderer.render applies it: offset, joint, then turn Z, Y, X. */
    static float[] part(ModelRenderer mr) {
        float[] m = translate(mr.offsetX + mr.rotationPointX * S, mr.offsetY + mr.rotationPointY * S, mr.offsetZ + mr.rotationPointZ * S);
        if (mr.rotateAngleZ != 0) m = mul(m, rotZr(mr.rotateAngleZ));
        if (mr.rotateAngleY != 0) m = mul(m, rotYr(mr.rotateAngleY));
        if (mr.rotateAngleX != 0) m = mul(m, rotXr(mr.rotateAngleX));
        return m;
    }

    static float[] mul(float[] a, float[] b) {
        float[] o = new float[16];
        for (int r = 0; r < 4; r++)
            for (int c = 0; c < 4; c++)
                o[r * 4 + c] = a[r * 4] * b[c] + a[r * 4 + 1] * b[4 + c] + a[r * 4 + 2] * b[8 + c] + a[r * 4 + 3] * b[12 + c];
        return o;
    }

    static float[] apply(float[] m, float x, float y, float z) {
        return new float[]{m[0] * x + m[1] * y + m[2] * z + m[3], m[4] * x + m[5] * y + m[6] * z + m[7], m[8] * x + m[9] * y + m[10] * z + m[11]};
    }

    static float[] applyDir(float[] m, float x, float y, float z) {
        return new float[]{m[0] * x + m[1] * y + m[2] * z, m[4] * x + m[5] * y + m[6] * z, m[8] * x + m[9] * y + m[10] * z};
    }

    /** Inverse of an affine matrix (any 3x3 part with a non-zero determinant). */
    static float[] inverse(float[] m) {
        float a = m[0], b = m[1], c = m[2], d = m[4], e = m[5], f = m[6], g = m[8], h = m[9], i = m[10];
        float A = e * i - f * h, B = -(d * i - f * g), C = d * h - e * g;
        float det = a * A + b * B + c * C;
        if (Math.abs(det) < 1e-12f) return ident();
        float inv = 1f / det;
        float[] r = new float[16];
        r[0] = A * inv; r[1] = -(b * i - c * h) * inv; r[2] = (b * f - c * e) * inv;
        r[4] = B * inv; r[5] = (a * i - c * g) * inv; r[6] = -(a * f - c * d) * inv;
        r[8] = C * inv; r[9] = -(a * h - b * g) * inv; r[10] = (a * e - b * d) * inv;
        r[3] = -(r[0] * m[3] + r[1] * m[7] + r[2] * m[11]);
        r[7] = -(r[4] * m[3] + r[5] * m[7] + r[6] * m[11]);
        r[11] = -(r[8] * m[3] + r[9] * m[7] + r[10] * m[11]);
        r[15] = 1;
        return r;
    }

    static float len(float a, float b, float c) {
        return (float) Math.sqrt(a * a + b * b + c * c);
    }

    static float lerpAngle(float a, float b, float t) {
        return a + MathHelper.wrapDegrees(b - a) * t;
    }

    // ------------------------------------------------------------------ quaternions {x, y, z, w}

    static double[] qIdent() {
        return new double[]{0, 0, 0, 1};
    }

    static double[] qMul(double[] a, double[] b) {
        return new double[]{
                a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
                a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
                a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }

    static double[] qConj(double[] q) {
        return new double[]{-q[0], -q[1], -q[2], q[3]};
    }

    static void qNorm(double[] q) {
        double l = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        if (l < 1e-12) { q[0] = q[1] = q[2] = 0; q[3] = 1; return; }
        q[0] /= l; q[1] /= l; q[2] /= l; q[3] /= l;
    }

    /** q rotated by the small rotation vector w (q += 0.5 * [w, 0] * q), normalised. */
    static void qAddRot(double[] q, double wx, double wy, double wz, double k) {
        double[] d = qMul(new double[]{wx * k, wy * k, wz * k, 0}, q);
        q[0] += 0.5 * d[0]; q[1] += 0.5 * d[1]; q[2] += 0.5 * d[2]; q[3] += 0.5 * d[3];
        qNorm(q);
    }

    /** v turned by q. */
    static double[] qRot(double[] q, double x, double y, double z) {
        double tx = 2 * (q[1] * z - q[2] * y), ty = 2 * (q[2] * x - q[0] * z), tz = 2 * (q[0] * y - q[1] * x);
        return new double[]{x + q[3] * tx + (q[1] * tz - q[2] * ty), y + q[3] * ty + (q[2] * tx - q[0] * tz), z + q[3] * tz + (q[0] * ty - q[1] * tx)};
    }

    static double[] qFromAxis(double ax, double ay, double az, double ang) {
        double s = Math.sin(ang / 2);
        return new double[]{ax * s, ay * s, az * s, Math.cos(ang / 2)};
    }

    static double[] qNlerp(double[] a, double[] b, double t) {
        double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
        double s = dot < 0 ? -1 : 1;
        double[] o = {a[0] + (b[0] * s - a[0]) * t, a[1] + (b[1] * s - a[1]) * t, a[2] + (b[2] * s - a[2]) * t, a[3] + (b[3] * s - a[3]) * t};
        qNorm(o);
        return o;
    }

    /** 3x3 rotation matrix (row-major) of q. */
    static double[] qMat(double[] q) {
        double x = q[0], y = q[1], z = q[2], w = q[3];
        return new double[]{
                1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w),
                2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w),
                2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)};
    }

    static double[] cross(double ax, double ay, double az, double bx, double by, double bz) {
        return new double[]{ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx};
    }
}
