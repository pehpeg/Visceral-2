package com.visceral2.client;

import net.minecraft.client.model.ModelBox;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.model.PositionTextureVertex;
import net.minecraft.client.model.TexturedQuad;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Draws a model part cut through: every box of the part is clipped at the cut (each face trimmed,
 * its texture trimmed with it), and the open end of each box is closed with a pixel slab of meat and
 * bone exactly the size of that box's cross-section. Parts hanging below the cut are left off (or,
 * for the piece that came off, only those are kept). No clip planes, no loose quads.
 */
final class CutDraw {
    private CutDraw() {}

    private static Field quadsField;
    private static boolean looked;

    private static TexturedQuad[] quads(ModelBox b) {
        if (!looked) {
            looked = true;
            try {
                quadsField = ObfuscationReflectionHelper.findField(ModelBox.class, "field_78254_i");
            } catch (Throwable t) {
                quadsField = null;
            }
        }
        if (quadsField == null) return null;
        try {
            return (TexturedQuad[]) quadsField.get(b);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Which side of the plane (part space, pixels) a point is on: >= 0 is kept. */
    static float side(float[] pl, float x, float y, float z) {
        return pl[0] * x + pl[1] * y + pl[2] * z + pl[3];
    }

    /**
     * Draws a part as ModelRenderer.render would (GL in its parent's space), cut by plane (in this
     * part's own space, pixels). Children whose joint is on the kept side are drawn whole.
     */
    static void render(ModelRenderer mr, float scale, float[] plane, BloodType meat) {
        if (mr.isHidden || !mr.showModel) return;
        GlStateManager.pushMatrix();
        Hooks.partTransform(mr, scale);
        boxes(mr, scale, plane, meat);
        if (mr.childModels != null) {
            for (ModelRenderer c : mr.childModels) {
                float px = c.rotationPointX + c.offsetX / scale, py = c.rotationPointY + c.offsetY / scale, pz = c.rotationPointZ + c.offsetZ / scale;
                if (side(plane, px, py, pz) >= 0) c.render(scale);
            }
        }
        GlStateManager.popMatrix();
    }

    /** The part's own boxes, cut, with caps. GL already in the part's space. */
    static void boxes(ModelRenderer mr, float scale, float[] plane, BloodType meat) {
        if (mr.cubeList == null || mr.cubeList.isEmpty()) return;
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        List<float[]> caps = new ArrayList<>();
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_NORMAL);
        for (ModelBox box : mr.cubeList) {
            float x0 = Math.min(box.posX1, box.posX2), x1 = Math.max(box.posX1, box.posX2);
            float y0 = Math.min(box.posY1, box.posY2), y1 = Math.max(box.posY1, box.posY2);
            float z0 = Math.min(box.posZ1, box.posZ2), z1 = Math.max(box.posZ1, box.posZ2);
            // all of it on one side?
            float mn = Float.MAX_VALUE, mx = -Float.MAX_VALUE;
            for (int i = 0; i < 8; i++) {
                float s = side(plane, (i & 1) == 0 ? x0 : x1, (i & 2) == 0 ? y0 : y1, (i & 4) == 0 ? z0 : z1);
                mn = Math.min(mn, s); mx = Math.max(mx, s);
            }
            if (mx <= 0) continue;   // all cut away
            TexturedQuad[] qs = quads(box);
            if (qs == null) {
                if (mn >= 0 || side(plane, (x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2) >= 0) {
                    t.draw();
                    box.render(b, scale);
                    b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_NORMAL);
                }
                continue;
            }
            for (TexturedQuad q : qs) emit(b, q, plane, scale, mn >= 0);
            if (mn < 0) caps.add(new float[]{x0, y0, z0, x1, y1, z1});
        }
        t.draw();
        if (!caps.isEmpty()) caps(caps, plane, scale, meat);
    }

    /** A face clipped by the plane, as quads (a clipped quad can have five corners: drawn as two). */
    private static void emit(BufferBuilder b, TexturedQuad q, float[] plane, float scale, boolean whole) {
        PositionTextureVertex[] v = q.vertexPositions;
        if (v == null || v.length < 4) return;
        Vec3d e1 = v[1].vector3D.subtractReverse(v[0].vector3D), e2 = v[1].vector3D.subtractReverse(v[2].vector3D);
        Vec3d n = e2.crossProduct(e1).normalize();
        float nx = (float) n.x, ny = (float) n.y, nz = (float) n.z;
        List<float[]> poly = new ArrayList<>(6);
        for (PositionTextureVertex p : v) poly.add(new float[]{(float) p.vector3D.x, (float) p.vector3D.y, (float) p.vector3D.z, p.texturePositionX, p.texturePositionY});
        if (!whole) poly = clip(poly, plane);
        if (poly.size() < 3) return;
        // a fan of quads (the last corner repeated when there are three)
        for (int i = 1; i + 1 < poly.size(); i += 2) {
            float[] a = poly.get(0), p1 = poly.get(i), p2 = poly.get(i + 1), p3 = i + 2 < poly.size() ? poly.get(i + 2) : poly.get(i + 1);
            for (float[] p : new float[][]{a, p1, p2, p3}) b.pos(p[0] * scale, p[1] * scale, p[2] * scale).tex(p[3], p[4]).normal(nx, ny, nz).endVertex();
            if (i + 2 >= poly.size()) break;
        }
    }

    /** Sutherland–Hodgman against one plane, carrying the texture coordinates along. */
    private static List<float[]> clip(List<float[]> in, float[] pl) {
        List<float[]> out = new ArrayList<>(in.size() + 2);
        for (int i = 0; i < in.size(); i++) {
            float[] a = in.get(i), b = in.get((i + 1) % in.size());
            float sa = side(pl, a[0], a[1], a[2]), sb = side(pl, b[0], b[1], b[2]);
            if (sa >= 0) out.add(a);
            if ((sa >= 0) != (sb >= 0)) {
                float t = sa / (sa - sb);
                float[] c = new float[5];
                for (int k = 0; k < 5; k++) c[k] = a[k] + (b[k] - a[k]) * t;
                out.add(c);
            }
        }
        return out;
    }

    /** Each cut box's open end, closed with meat and bone: the box's cross-section at the plane. */
    private static void caps(List<float[]> boxes, float[] pl, float scale, BloodType meat) {
        int k = Math.abs(pl[0]) >= Math.abs(pl[1]) && Math.abs(pl[0]) >= Math.abs(pl[2]) ? 0 : Math.abs(pl[1]) >= Math.abs(pl[2]) ? 1 : 2;
        int u = (k + 1) % 3, v = (k + 2) % 3;
        float at = -pl[3] / pl[k];
        float out = pl[k] > 0 ? -1f : 1f;   // the cap faces away from the kept side
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, Tex.meatId(meat));
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_NORMAL);
        for (float[] bx : boxes) {
            float u0 = bx[u], u1 = bx[u + 3], v0 = bx[v], v1 = bx[v + 3];
            float cu = (u0 + u1) * 0.5f, cv = (v0 + v1) * 0.5f;
            float[][] cs = out > 0 ? new float[][]{{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}} : new float[][]{{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
            for (float[] c : cs) {
                float[] p = new float[3], n = new float[3];
                p[k] = at; p[u] = c[0]; p[v] = c[1];
                n[k] = out;
                b.pos(p[0] * scale, p[1] * scale, p[2] * scale).tex(0.5f + (c[0] - cu) / 16f, 0.5f + (c[1] - cv) / 16f).normal(n[0], n[1], n[2]).endVertex();
            }
        }
        t.draw();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);
    }
}
