package com.visceral2.client;

import com.visceral2.Visceral2;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.DoubleBuffer;
import java.util.Map;

/**
 * Called by every model part as it's drawn (see the core transformer). While a creature with gore is
 * being drawn, its parts get turned by their hit reactions and cut where a limb came off, with a
 * flesh cap over the cut. Anything else draws exactly as before.
 */
public final class Hooks {
    private Hooks() {}

    /** Above zero while Visceral 2 draws parts itself (ragdolls, gibs): leave them alone. */
    static int suspend;
    /** The parts of the creature being drawn right now that need something done, or null. */
    static Map<ModelRenderer, Mod> mods;
    private static boolean broken;

    /** What to do to a part: turn it a bit, and/or cut it (plane in part space, pixels, keeping a.x+b.y+c.z+d >= 0). */
    static final class Mod {
        float rx, ry, rz;
        float[] plane;
        Rig.Part part;
    }

    private static final ModelRenderer[] STACK = new ModelRenderer[64];
    private static final float[][] SAVED = new float[64][3];
    private static final boolean[] CLIPPED = new boolean[64];
    private static int depth, clips;
    private static final DoubleBuffer DB = BufferUtils.createDoubleBuffer(4);

    /** While a rig is being read: every part the model really draws (models often keep spare parts they never draw). */
    static java.util.Set<ModelRenderer> capture;
    /** Set once the hook has been called at all (the core transformer worked). */
    static boolean hooked;

    public static void pre(ModelRenderer mr, float scale) {
        hooked = true;
        if (capture != null) capture.add(mr);
        if (mods == null || suspend > 0 || broken) return;
        try {
            Mod m = mods.get(mr);
            if (m == null || depth >= STACK.length) return;
            int d = depth++;
            STACK[d] = mr;
            SAVED[d][0] = mr.rotateAngleX; SAVED[d][1] = mr.rotateAngleY; SAVED[d][2] = mr.rotateAngleZ;
            mr.rotateAngleX += m.rx; mr.rotateAngleY += m.ry; mr.rotateAngleZ += m.rz;
            CLIPPED[d] = false;
            if (m.plane != null && clips < 5 && mr.showModel && !mr.isHidden) {
                GlStateManager.pushMatrix();
                partTransform(mr, scale);
                DB.clear();
                DB.put(m.plane[0]).put(m.plane[1]).put(m.plane[2]).put(m.plane[3] * scale);
                DB.flip();
                GL11.glClipPlane(GL11.GL_CLIP_PLANE0 + clips, DB);
                GlStateManager.popMatrix();
                GL11.glEnable(GL11.GL_CLIP_PLANE0 + clips);
                clips++;
                CLIPPED[d] = true;
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    public static void post(ModelRenderer mr, float scale) {
        if (depth == 0 || STACK[depth - 1] != mr) return;
        int d = --depth;
        STACK[d] = null;
        try {
            if (CLIPPED[d]) {
                clips--;
                GL11.glDisable(GL11.GL_CLIP_PLANE0 + clips);
                Mod m = mods == null ? null : mods.get(mr);
                if (m != null && m.part != null && m.part.roots.get(0) == mr) {
                    GlStateManager.pushMatrix();
                    partTransform(mr, scale);
                    cap(m.part, m.plane, scale, false);
                    GlStateManager.popMatrix();
                }
            }
        } catch (Throwable t) {
            fail(t);
        } finally {
            mr.rotateAngleX = SAVED[d][0]; mr.rotateAngleY = SAVED[d][1]; mr.rotateAngleZ = SAVED[d][2];
        }
    }

    /** As ModelRenderer.render moves into a part: offset, joint, turn Z, Y, X. */
    static void partTransform(ModelRenderer mr, float scale) {
        GlStateManager.translate(mr.offsetX, mr.offsetY, mr.offsetZ);
        GlStateManager.translate(mr.rotationPointX * scale, mr.rotationPointY * scale, mr.rotationPointZ * scale);
        if (mr.rotateAngleZ != 0f) GlStateManager.rotate(mr.rotateAngleZ * (180f / (float) Math.PI), 0f, 0f, 1f);
        if (mr.rotateAngleY != 0f) GlStateManager.rotate(mr.rotateAngleY * (180f / (float) Math.PI), 0f, 1f, 0f);
        if (mr.rotateAngleX != 0f) GlStateManager.rotate(mr.rotateAngleX * (180f / (float) Math.PI), 1f, 0f, 0f);
    }

    /**
     * The flesh over a cut: a pixel-art slab of meat (and bone in the middle) across the part where
     * the plane cuts it. far: the cap faces the other way (on the piece that flew off).
     */
    static void cap(Rig.Part p, float[] plane, float scale, boolean far) {
        int k = p.axis;
        int u = (k + 1) % 3, v = (k + 2) % 3;
        float at = -plane[3] / plane[k];                  // where along the axis (pixels)
        float s = plane[k] > 0 ? 1f : -1f;                // the kept side is where (x - at) * s >= 0
        float face = far ? -s : s;
        float u0 = p.minP[u] + 0.05f, u1 = p.maxP[u] - 0.05f, v0 = p.minP[v] + 0.05f, v1 = p.maxP[v] - 0.05f;
        float a = (at + s * 0.01f) * scale;
        if (far) a = (at - s * 0.01f) * scale;
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        Tex.bindMeat();
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_NORMAL);
        float[] n = new float[3];
        n[k] = -face;   // facing out of what's left
        float[][] corners = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
        if (face > 0) corners = new float[][]{{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
        float cu = (u0 + u1) * 0.5f, cv = (v0 + v1) * 0.5f;
        for (float[] c : corners) {
            float[] pos = new float[3];
            pos[k] = a;
            pos[u] = c[0] * scale;
            pos[v] = c[1] * scale;
            float uu = 0.5f + (c[0] - cu) / 16f, vv = 0.5f + (c[1] - cv) / 16f;   // a pixel of the model is a pixel of meat, bone in the middle
            b.pos(pos[0], pos[1], pos[2]).tex(uu, vv).normal(n[0], n[1], n[2]).endVertex();
        }
        t.draw();
        GlStateManager.bindTexture(prev);
    }

    private static void fail(Throwable t) {
        broken = true;
        depth = 0;
        for (int i = 0; i < clips; i++) GL11.glDisable(GL11.GL_CLIP_PLANE0 + i);
        clips = 0;
        Visceral2.LOG.error("Visceral 2: drawing a part went wrong; hit reactions and cuts on living creatures are off until restart", t);
    }

    /** After a creature is drawn: anything left open is closed. */
    static void reset() {
        for (int i = 0; i < clips; i++) GL11.glDisable(GL11.GL_CLIP_PLANE0 + i);
        clips = 0;
        while (depth > 0) {
            int d = --depth;
            ModelRenderer mr = STACK[d];
            if (mr != null) { mr.rotateAngleX = SAVED[d][0]; mr.rotateAngleY = SAVED[d][1]; mr.rotateAngleZ = SAVED[d][2]; }
            STACK[d] = null;
        }
        mods = null;
    }
}
