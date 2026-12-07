package com.visceral2.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;

/**
 * Draws ragdolls and loose parts. A part's shape never changes once it's dead, so each one is drawn
 * once into a GL display list (posed, cut and capped, crushed) and after that each frame only places
 * it: one matrix and one call per part, however many bodies are lying around.
 */
final class Draw {
    private Draw() {}

    private static final FloatBuffer FB = BufferUtils.createFloatBuffer(16);

    /** cx, cy, cz: the camera. */
    static void ragdoll(Ragdoll rd, float pt, double cx, double cy, double cz) {
        if (rd.tex == null && rd.texId == 0 && !hasRigid(rd)) return;
        GL11.glEnable(GL11.GL_NORMALIZE);
        GlStateManager.disableCull();
        GlStateManager.enableTexture2D();
        GlStateManager.color(1f, 1f, 1f, 1f);
        Tex.current = rd.blood;
        for (Ragdoll.Body b : rd.bodies) {
            try {
                body(rd, b, pt, cx, cy, cz);
            } catch (Throwable t) {
                Debug.error("drawing a ragdoll part", t);
            }
        }
        GL11.glDisable(GL11.GL_NORMALIZE);
        GlStateManager.enableCull();
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    private static boolean hasRigid(Ragdoll rd) {
        for (Ragdoll.Body b : rd.bodies) if (b.rigid != null) return true;
        return false;
    }

    private static void body(Ragdoll rd, Ragdoll.Body b, float pt, double cx, double cy, double cz) {
        double x = b.rx[0] + (b.x[0] - b.rx[0]) * pt, y = b.rx[1] + (b.x[1] - b.rx[1]) * pt, z = b.rx[2] + (b.x[2] - b.rx[2]) * pt;
        double[] q = M.qNlerp(b.rq, b.q, pt);
        GlStateManager.pushMatrix();
        GlStateManager.translate(x - cx, y - cy, z - cz);
        double[] r = M.qMat(q);
        mult(r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8]);
        if (b.rigid != null) {
            // a whole creature, drawn by its own renderer, centred on the body
            GlStateManager.translate(0, -b.rigid.height * 0.5, 0);
            Minecraft.getMinecraft().getRenderManager().renderEntity(b.rigid, 0, 0, 0, 0f, 1f, false);
            GlStateManager.popMatrix();
            return;
        }
        float[] l = b.lin;
        mult(l[0], l[1], l[2], l[3], l[4], l[5], l[6], l[7], l[8]);
        if (rd.texId != 0) GlStateManager.bindTexture(rd.texId);
        else Tex.bind(rd.tex);
        if (b.list == 0) compile(rd, b);
        if (b.list != 0) GlStateManager.callList(b.list);
        GlStateManager.popMatrix();
    }

    /** The part's shape, in its own space, into a display list. */
    private static void compile(Ragdoll rd, Ragdoll.Body b) {
        Rig.Part p = b.part;
        // make sure every model part has its own list made first (lists can't be made inside lists)
        GlStateManager.colorMask(false, false, false, false);
        GlStateManager.depthMask(false);
        try {
            Rig.draw(p, b.pose, b.whole);
        } finally {
            GlStateManager.colorMask(true, true, true, true);
            GlStateManager.depthMask(true);
        }
        int list = GLAllocation.generateDisplayLists(1);
        int tex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GlStateManager.glNewList(list, GL11.GL_COMPILE);
        try {
            GlStateManager.pushMatrix();
            GlStateManager.translate(-p.cx, -p.cy, -p.cz);
            if (b.crushed) {
                float[] sq = squash(p);
                GlStateManager.translate(p.cx, p.cy, p.cz);
                GlStateManager.scale(sq[0], sq[1], sq[2]);
                GlStateManager.translate(-p.cx, -p.cy, -p.cz);
                GL11.glColor4f(1f, 0.7f, 0.7f, 1f);
            }
            Rig.draw(p, b.pose, b.whole, b.keep, rd.blood);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            if (b.crushed) pulp(rd, p);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
            GlStateManager.popMatrix();
        } finally {
            GlStateManager.glEndList();
        }
        b.list = list;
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

    /** Insides over the two flattened faces (raw GL binds: this goes into a display list). */
    private static void pulp(Ragdoll rd, Rig.Part p) {
        float[] ext = {p.maxP[0] - p.minP[0], p.maxP[1] - p.minP[1], p.maxP[2] - p.minP[2]};
        int k = 0;
        for (int i = 1; i < 3; i++) if (ext[i] < ext[k]) k = i;
        int u = (k + 1) % 3, v = (k + 2) % 3;
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, Tex.pulpId(rd.blood));
        Tessellator t = Tessellator.getInstance();
        BufferBuilder bb = t.getBuffer();
        bb.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_NORMAL);
        float u0 = p.minP[u] + 0.5f, u1 = p.maxP[u] - 0.5f, v0 = p.minP[v] + 0.5f, v1 = p.maxP[v] - 0.5f;
        if (u1 <= u0) { u0 = p.minP[u]; u1 = p.maxP[u]; }
        if (v1 <= v0) { v0 = p.minP[v]; v1 = p.maxP[v]; }
        for (int side = 0; side < 2; side++) {
            float at = side == 0 ? p.minP[k] - 0.05f : p.maxP[k] + 0.05f;
            float n = side == 0 ? -1 : 1;
            float[][] cs = side == 0 ? new float[][]{{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}} : new float[][]{{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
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
