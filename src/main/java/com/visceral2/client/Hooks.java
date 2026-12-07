package com.visceral2.client;

import com.visceral2.Visceral2;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;

import java.util.Map;

/**
 * Called by every model part as it's drawn (see the core transformer). While a creature with gore is
 * being drawn, its parts are pushed by hit reactions (turned about their joint and shoved), and a
 * part that was cut is drawn cut (CutDraw) in place of the whole one. Anything else draws as before.
 */
public final class Hooks {
    private Hooks() {}

    /** Above zero while Visceral 2 draws parts itself (ragdolls, gibs): leave them alone. */
    static int suspend;
    /** The parts of the creature being drawn right now that need something done, or null. */
    static Map<ModelRenderer, Mod> mods;
    /** While a rig is being read: every part the model really draws (models often keep spare parts they never draw). */
    static java.util.Set<ModelRenderer> capture;
    private static boolean broken;

    /** What to do to a part: turn it (radians), shove it (pixels), and/or draw it cut (plane in its space, pixels: a.x+b.y+c.z+d >= 0 is kept). */
    static final class Mod {
        float rx, ry, rz, tx, ty, tz;
        float[] plane;
        boolean caps = true;
    }

    private static final ModelRenderer[] STACK = new ModelRenderer[64];
    private static final float[][] SAVED = new float[64][7];
    private static int depth;

    private static boolean seen;

    /** Has the core hook been called at all (it's in place)? */
    static boolean installed() {
        return seen;
    }

    /** The model parts of the creature being drawn whose texture we note (the one really used), once. */
    static java.util.Set<ModelRenderer> watchRoots;
    static int watchEntity;

    public static void pre(ModelRenderer mr, float scale) {
        seen = true;
        if (capture != null) capture.add(mr);
        if (watchRoots != null && watchRoots.contains(mr)) {
            ClientGore.TEX.put(watchEntity, org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D));
            watchRoots = null;
        }
        if (mods == null || suspend > 0 || broken) return;
        try {
            Mod m = mods.get(mr);
            if (m == null || depth >= STACK.length) return;
            int d = depth++;
            STACK[d] = mr;
            float[] s = SAVED[d];
            s[0] = mr.rotateAngleX; s[1] = mr.rotateAngleY; s[2] = mr.rotateAngleZ;
            s[3] = mr.rotationPointX; s[4] = mr.rotationPointY; s[5] = mr.rotationPointZ;
            s[6] = mr.showModel ? 1 : 0;
            mr.rotateAngleX += m.rx; mr.rotateAngleY += m.ry; mr.rotateAngleZ += m.rz;
            mr.rotationPointX += m.tx; mr.rotationPointY += m.ty; mr.rotationPointZ += m.tz;
            if (m.plane != null && mr.showModel && !mr.isHidden) {
                // drawn cut here; the part's own drawing is skipped
                CutDraw.render(mr, scale, m.plane, m.caps ? Tex.current : null);
                mr.showModel = false;
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    public static void post(ModelRenderer mr, float scale) {
        if (depth == 0 || STACK[depth - 1] != mr) return;
        int d = --depth;
        STACK[d] = null;
        float[] s = SAVED[d];
        mr.rotateAngleX = s[0]; mr.rotateAngleY = s[1]; mr.rotateAngleZ = s[2];
        mr.rotationPointX = s[3]; mr.rotationPointY = s[4]; mr.rotationPointZ = s[5];
        mr.showModel = s[6] > 0.5f;
    }

    /** As ModelRenderer.render moves into a part: offset, joint, turn Z, Y, X. */
    static void partTransform(ModelRenderer mr, float scale) {
        GlStateManager.translate(mr.offsetX, mr.offsetY, mr.offsetZ);
        GlStateManager.translate(mr.rotationPointX * scale, mr.rotationPointY * scale, mr.rotationPointZ * scale);
        if (mr.rotateAngleZ != 0f) GlStateManager.rotate(mr.rotateAngleZ * (180f / (float) Math.PI), 0f, 0f, 1f);
        if (mr.rotateAngleY != 0f) GlStateManager.rotate(mr.rotateAngleY * (180f / (float) Math.PI), 0f, 1f, 0f);
        if (mr.rotateAngleX != 0f) GlStateManager.rotate(mr.rotateAngleX * (180f / (float) Math.PI), 1f, 0f, 0f);
    }

    private static void fail(Throwable t) {
        broken = true;
        reset();
        Visceral2.LOG.error("Visceral 2: drawing a part went wrong; hit reactions and cuts on living creatures are off until restart", t);
        Debug.error("hook", t);
    }

    /** After a creature is drawn: anything left open is put back. */
    static void reset() {
        while (depth > 0) {
            int d = --depth;
            ModelRenderer mr = STACK[d];
            if (mr != null) {
                float[] s = SAVED[d];
                mr.rotateAngleX = s[0]; mr.rotateAngleY = s[1]; mr.rotateAngleZ = s[2];
                mr.rotationPointX = s[3]; mr.rotationPointY = s[4]; mr.rotationPointZ = s[5];
                mr.showModel = s[6] > 0.5f;
            }
            STACK[d] = null;
        }
        mods = null;
        watchRoots = null;
    }
}
