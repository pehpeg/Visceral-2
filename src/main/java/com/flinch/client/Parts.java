package com.flinch.client;

import com.flinch.Flinch;
import com.flinch.client.Rig.Part;
import com.flinch.client.Rig.Role;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.EntityLivingBase;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Called around every model part as it's drawn (see core.PartHook). While a reacting creature is drawn, its parts
 * are turned by their springs, its top-level parts lean with the body, and its legs aim at their planted feet; each
 * part is put back exactly as it was right after. Anything else draws as before.
 */
public final class Parts {

    private Parts() {
    }

    /** The creature being drawn right now, if it's reacting (or has a hit waiting to be placed on its model). */
    static Ctx ctx;
    private static boolean broken;
    static boolean seen;

    static final class Ctx {
        EntityLivingBase e;
        Rig rig;
        Reaction r;
        float[] view;
        double ox, oy, oz;           // the world position of the draw's origin
        boolean first = true;
        float scale = 0.0625f;
        float[] modelEye;            // model (GL units) -> eye, at the first part
        boolean capture;
        final List<Cap> caps = new ArrayList<>();
    }

    static final class Cap {
        Part part;
        float[] frame;   // the part's own frame, in eye space (GL units)
        float scale;
    }

    private static final int MAX = 256;
    private static final ModelRenderer[] STACK = new ModelRenderer[MAX];
    private static final float[][] SAVED = new float[MAX][3];
    private static final boolean[] PUSHED = new boolean[MAX];
    private static final boolean[] REPEAT = new boolean[MAX];
    private static int depth;
    private static final FloatBuffer BUF = BufferUtils.createFloatBuffer(16);

    public static void enter(ModelRenderer mr, float scale, int kind) {
        seen = true;
        Ctx c = ctx;
        if (c == null || broken) return;
        if (depth > 0 && STACK[depth - 1] == mr && depth < MAX) {
            // the same part again (a subclass's drawing calling ModelRenderer's): already turned
            STACK[depth] = mr;
            REPEAT[depth] = true;
            PUSHED[depth] = false;
            depth++;
            return;
        }
        try {
            if (c.first && kind != 2) {
                c.first = false;
                first(c, scale);
            }
            Part p = c.rig.byMr.get(mr);
            boolean own = p != null;
            if (p == null) p = c.rig.twinOf(mr);
            if (p == null || depth >= MAX) return;
            if (own && kind != 2) p.drawn = true;
            int d = depth++;
            STACK[d] = mr;
            REPEAT[d] = false;
            SAVED[d][0] = mr.rotateAngleX;
            SAVED[d][1] = mr.rotateAngleY;
            SAVED[d][2] = mr.rotateAngleZ;
            PUSHED[d] = false;
            Reaction r = c.r;
            if (r != null) {
                if (p.root && r.leaning()) {
                    if (kind != 2) {
                        GlStateManager.pushMatrix();
                        PUSHED[d] = true;
                    }
                    float[] lp = c.rig.leanPivot, o = r.offModel;
                    GlStateManager.translate((o[0] + lp[0]) * scale, (o[1] + lp[1]) * scale, (o[2] + lp[2]) * scale);
                    GlStateManager.rotate((float) Math.toDegrees(r.twist), 0, 1, 0);
                    GlStateManager.rotate((float) Math.toDegrees(r.leanX * 0.6f), 1, 0, 0);
                    GlStateManager.rotate((float) Math.toDegrees(r.leanZ * 0.5f), 0, 0, 1);
                    GlStateManager.translate(-lp[0] * scale, -lp[1] * scale, -lp[2] * scale);
                    // the body's own spring turns everything above the hips about the hips (as the preview's body
                    // part does), not about the body part's joint, which for most models is at the neck
                    Part core = c.rig.core;
                    if (core != null && p.lead().role != Role.LEG) {
                        int ci = core.index * 3;
                        GlStateManager.translate(lp[0] * scale, lp[1] * scale, lp[2] * scale);
                        GlStateManager.rotate((float) Math.toDegrees(r.rot[ci + 2]), 0, 0, 1);
                        GlStateManager.rotate((float) Math.toDegrees(r.rot[ci + 1]), 0, 1, 0);
                        GlStateManager.rotate((float) Math.toDegrees(r.rot[ci]), 1, 0, 0);
                        GlStateManager.translate(-lp[0] * scale, -lp[1] * scale, -lp[2] * scale);
                    }
                }
                Part lead = p.lead();
                if (lead.role == Role.LEG) {
                    int li = c.rig.legs.indexOf(lead);
                    float w = r.plantW;
                    if (li >= 0 && w > 0.001f) {
                        mr.rotateAngleX += (r.legAngles[li * 3] - mr.rotateAngleX) * w;
                        mr.rotateAngleY += (r.legAngles[li * 3 + 1] - mr.rotateAngleY) * w;
                        mr.rotateAngleZ += (r.legAngles[li * 3 + 2] - mr.rotateAngleZ) * w;
                    }
                    int i = lead.index * 3;
                    mr.rotateAngleX += r.rot[i];
                    mr.rotateAngleY += r.rot[i + 1];
                    mr.rotateAngleZ += r.rot[i + 2];
                } else if (lead.role != Role.NONE && lead != c.rig.core) {
                    int i = lead.index * 3;
                    mr.rotateAngleX += r.rot[i];
                    mr.rotateAngleY += r.rot[i + 1];
                    mr.rotateAngleZ += r.rot[i + 2];
                }
            }
            if (c.capture && own && kind != 2) {
                Cap cap = new Cap();
                cap.part = p;
                cap.scale = scale;
                cap.frame = Mat.part(modelview(), scale, mr.offsetX, mr.offsetY, mr.offsetZ,
                        mr.rotationPointX, mr.rotationPointY, mr.rotationPointZ, mr.rotateAngleX, mr.rotateAngleY, mr.rotateAngleZ);
                c.caps.add(cap);
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    public static void leave(ModelRenderer mr, float scale, int kind) {
        if (depth == 0 || STACK[depth - 1] != mr) return;
        int d = --depth;
        STACK[d] = null;
        if (REPEAT[d]) {
            REPEAT[d] = false;
            return;
        }
        mr.rotateAngleX = SAVED[d][0];
        mr.rotateAngleY = SAVED[d][1];
        mr.rotateAngleZ = SAVED[d][2];
        if (PUSHED[d]) GlStateManager.popMatrix();
        PUSHED[d] = false;
    }

    /** At the creature's first part: where its model sits this frame, and where its feet go. */
    private static void first(Ctx c, float scale) {
        c.scale = scale;
        c.modelEye = modelview();
        if (c.r != null && !c.rig.legs.isEmpty()) c.r.feet(c.e, modelToWorld(c));
    }

    /** model pixels -> world blocks, for this frame's draw */
    static float[] modelToWorld(Ctx c) {
        float[] m = Mat.translate(Mat.identity(), (float) c.ox, (float) c.oy, (float) c.oz);
        m = Mat.mul(m, Mat.invert(c.view));
        m = Mat.mul(m, c.modelEye);
        float[] s = Mat.identity();
        s[0] = s[5] = s[10] = c.scale;
        return Mat.mul(m, s);
    }

    static float[] modelview() {
        BUF.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, BUF);
        float[] m = new float[16];
        BUF.get(m);
        return m;
    }

    /** After a creature is drawn: anything left open is put back. */
    static void unwind() {
        while (depth > 0) {
            int d = --depth;
            ModelRenderer mr = STACK[d];
            if (REPEAT[d]) {
                REPEAT[d] = false;
                STACK[d] = null;
                continue;
            }
            if (mr != null) {
                mr.rotateAngleX = SAVED[d][0];
                mr.rotateAngleY = SAVED[d][1];
                mr.rotateAngleZ = SAVED[d][2];
                if (PUSHED[d]) GlStateManager.popMatrix();
            }
            STACK[d] = null;
            PUSHED[d] = false;
        }
    }

    private static void fail(Throwable t) {
        broken = true;
        unwind();
        ctx = null;
        Flinch.LOG.error("Flinch: drawing a reacting creature went wrong; reactions are off until the game restarts", t);
    }

    static boolean broken() {
        return broken;
    }
}
