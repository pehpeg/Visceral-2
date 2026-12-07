package com.visceral2.client;

import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;

/** Draws ragdolls and loose parts: each part where its rigid body is, cut and capped, crushed flat with its insides showing. */
final class Draw {
    private Draw() {}

    private static final FloatBuffer FB = BufferUtils.createFloatBuffer(16);
    private static final DoubleBuffer DB = BufferUtils.createDoubleBuffer(4);

    /** cx, cy, cz: the camera. */
    static void ragdoll(Ragdoll rd, float pt, double cx, double cy, double cz) {
        if (rd.tex == null) return;
        GL11.glEnable(GL11.GL_NORMALIZE);
        GlStateManager.disableCull();
        GlStateManager.enableTexture2D();
        GlStateManager.color(1f, 1f, 1f, 1f);
        Tex.current = rd.blood;
        for (Ragdoll.Body b : rd.bodies) {
            try {
                body(rd, b, pt, cx, cy, cz);
            } catch (Throwable t) {
                GL11.glDisable(GL11.GL_CLIP_PLANE5);
            }
        }
        GL11.glDisable(GL11.GL_NORMALIZE);
        GlStateManager.enableCull();
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    private static void body(Ragdoll rd, Ragdoll.Body b, float pt, double cx, double cy, double cz) {
        double x = b.rx[0] + (b.x[0] - b.rx[0]) * pt, y = b.rx[1] + (b.x[1] - b.rx[1]) * pt, z = b.rx[2] + (b.x[2] - b.rx[2]) * pt;
        double[] q = M.qNlerp(b.rq, b.q, pt);
        Rig.Part p = b.part;
        GlStateManager.pushMatrix();
        GlStateManager.translate(x - cx, y - cy, z - cz);
        double[] r = M.qMat(q);
        mult(r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8]);
        float[] l = b.lin;
        mult(l[0], l[1], l[2], l[3], l[4], l[5], l[6], l[7], l[8]);
        GlStateManager.translate(-p.cx, -p.cy, -p.cz);
        float[] sq = null;
        if (b.crushed) {
            sq = squash(p);
            GlStateManager.translate(p.cx, p.cy, p.cz);
            GlStateManager.scale(sq[0], sq[1], sq[2]);
            GlStateManager.translate(-p.cx, -p.cy, -p.cz);
            GlStateManager.color(1f, 0.7f, 0.7f, 1f);
        }
        Tex.bind(rd.tex);
        if (b.keep != null) {
            DB.clear();
            DB.put(b.keep[0]).put(b.keep[1]).put(b.keep[2]).put(b.keep[3] * M.S);
            DB.flip();
            GL11.glClipPlane(GL11.GL_CLIP_PLANE5, DB);
            GL11.glEnable(GL11.GL_CLIP_PLANE5);
        }
        Rig.draw(p, b.pose, b.whole);
        if (b.keep != null) {
            GL11.glDisable(GL11.GL_CLIP_PLANE5);
            GlStateManager.color(1f, 1f, 1f, 1f);
            Hooks.cap(p, b.keep, M.S, b.farCap);
        }
        GlStateManager.color(1f, 1f, 1f, 1f);
        if (b.crushed) pulp(rd, p);
        GlStateManager.popMatrix();
    }

    /** Crushed: flattened across its thinnest way, spread the others. */
    static float[] squash(Rig.Part p) {
        float[] ext = {p.maxP[0] - p.minP[0], p.maxP[1] - p.minP[1], p.maxP[2] - p.minP[2]};
        int t = 0;
        for (int i = 1; i < 3; i++) if (ext[i] < ext[t]) t = i;
        float[] s = {1.15f, 1.15f, 1.15f};
        s[t] = 0.5f;
        return s;
    }

    /** Insides over the two flattened faces. */
    private static void pulp(Ragdoll rd, Rig.Part p) {
        float[] ext = {p.maxP[0] - p.minP[0], p.maxP[1] - p.minP[1], p.maxP[2] - p.minP[2]};
        int k = 0;
        for (int i = 1; i < 3; i++) if (ext[i] < ext[k]) k = i;
        int u = (k + 1) % 3, v = (k + 2) % 3;
        Tex.bind(Tex.pulp(rd.blood));
        Tessellator t = Tessellator.getInstance();
        BufferBuilder bb = t.getBuffer();
        bb.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_NORMAL);
        float u0 = p.minP[u] + 0.5f, u1 = p.maxP[u] - 0.5f, v0 = p.minP[v] + 0.5f, v1 = p.maxP[v] - 0.5f;
        if (u1 <= u0) { u0 = p.minP[u]; u1 = p.maxP[u]; }
        if (v1 <= v0) { v0 = p.minP[v]; v1 = p.maxP[v]; }
        for (int side = 0; side < 2; side++) {
            float at = side == 0 ? p.minP[k] - 0.05f : p.maxP[k] + 0.05f;
            float n = side == 0 ? -1 : 1;
            float[][] cs = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
            for (float[] c : cs) {
                float[] pos = new float[3], nn = new float[3];
                pos[k] = at * M.S; pos[u] = c[0] * M.S; pos[v] = c[1] * M.S;
                nn[k] = n;
                bb.pos(pos[0], pos[1], pos[2]).tex((c[0] - u0) / 16f, (c[1] - v0) / 16f).normal(nn[0], nn[1], nn[2]).endVertex();
            }
        }
        t.draw();
    }

    private static void mult(double a, double b, double c, double d, double e, double f, double g, double h, double i) {
        FB.clear();
        // column-major
        FB.put((float) a).put((float) d).put((float) g).put(0f);
        FB.put((float) b).put((float) e).put((float) h).put(0f);
        FB.put((float) c).put((float) f).put((float) i).put(0f);
        FB.put(0f).put(0f).put(0f).put(1f);
        FB.flip();
        GlStateManager.multMatrix(FB);
    }
}
