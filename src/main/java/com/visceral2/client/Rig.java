package com.visceral2.client;

import com.visceral2.Visceral2;
import com.visceral2.common.Gore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelBox;
import net.minecraft.client.model.ModelChicken;
import net.minecraft.client.model.ModelOcelot;
import net.minecraft.client.model.ModelQuadruped;
import net.minecraft.client.model.ModelRabbit;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.model.ModelWolf;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderLivingBase;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Method;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A creature's body plan, read from its own model (any mod's): the boxes grouped into parts (head,
 * body, arms, legs, tail, wings...), what each part is, which hangs from which, and where each sits.
 * Worked out once per model. Which part is what: the parts that turn when the creature looks around
 * are its head; the ones that swing when it walks are its limbs; the one in the middle of its mass is
 * its body.
 */
final class Rig {
    static final float S = M.S;

    static final class Part {
        final List<ModelRenderer> roots = new ArrayList<>();
        final Map<ModelRenderer, List<ModelRenderer>> kids = new IdentityHashMap<>();
        /** From the model's top part down to this part's first root. */
        final List<ModelRenderer> chain = new ArrayList<>();
        int index, parent = -1, role = Gore.OTHER, side;
        boolean upper;
        final float[] minP = {1e9f, 1e9f, 1e9f}, maxP = {-1e9f, -1e9f, -1e9f};   // pixels, part space
        float cx, cy, cz, hx, hy, hz, vol;     // centre and half size, blocks, part space
        float[] restLocal = new float[3];      // centre in the creature's frame at rest (blocks)
        float[] restJoint = new float[3];
        int axis;                              // its long axis (cuts go across it)
        float near, far;                       // along that axis (pixels): the end at its joint, the far end

        /** The cut through this part at frac of the way from its joint: plane (part space, pixels) keeping the joint side: a.x + b.y + c.z + d >= 0. */
        float[] cutPlane(float frac) {
            float at = near + (far - near) * MathHelper.clamp(frac, 0f, 1f);
            float s = Math.signum(far - near);
            if (s == 0) s = 1;
            float[] p = new float[4];
            p[axis] = -s;
            p[3] = s * at;
            return p;
        }
    }

    final ModelBase model;
    final List<Part> parts = new ArrayList<>();
    int core = -1, head = -1;
    float coreLocalY;

    private Rig(ModelBase model) {
        this.model = model;
    }

    // ------------------------------------------------------------------ finding a creature's rig

    private static final Map<ModelBase, Rig> CACHE = new IdentityHashMap<>();
    private static final Set<ModelBase> FAILED = Collections.newSetFromMap(new IdentityHashMap<>());
    private static Method preRender, getTex;
    private static boolean looked;

    private static void lookup() {
        if (looked) return;
        looked = true;
        try {
            preRender = ObfuscationReflectionHelper.findMethod(RenderLivingBase.class, "func_77041_b", void.class, EntityLivingBase.class, float.class);
        } catch (Throwable t) {
            Visceral2.LOG.warn("Visceral 2: can't read creature sizes from their renderers ({})", t.toString());
        }
        try {
            getTex = ObfuscationReflectionHelper.findMethod(Render.class, "func_110775_a", ResourceLocation.class, Entity.class);
        } catch (Throwable t) {
            Visceral2.LOG.warn("Visceral 2: can't find creature textures ({})", t.toString());
        }
    }

    static RenderLivingBase<?> renderer(Entity e) {
        Render<?> r = Minecraft.getMinecraft().getRenderManager().getEntityRenderObject(e);
        return r instanceof RenderLivingBase ? (RenderLivingBase<?>) r : null;
    }

    static ResourceLocation texture(Entity e) {
        lookup();
        Render<?> r = Minecraft.getMinecraft().getRenderManager().getEntityRenderObject(e);
        if (r == null || getTex == null) return null;
        try {
            ResourceLocation rl = (ResourceLocation) getTex.invoke(r, e);
            return usable(rl) ? rl : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** A texture that exists (not the purple-and-black missing one). */
    static boolean usable(ResourceLocation rl) {
        if (rl == null) return false;
        net.minecraft.client.renderer.texture.TextureManager tm = Minecraft.getMinecraft().getTextureManager();
        net.minecraft.client.renderer.texture.ITextureObject o = tm.getTexture(rl);
        if (o == null) {
            try {
                Minecraft.getMinecraft().getResourceManager().getResource(rl).close();
                return true;
            } catch (Throwable t) {
                return false;
            }
        }
        return o != net.minecraft.client.renderer.texture.TextureUtil.MISSING_TEXTURE;
    }

    /** The rig for this creature's model, or null if its model isn't made of parts. */
    private static final Map<ModelBase, String> WHY = new IdentityHashMap<>();

    static Rig of(EntityLivingBase e) {
        lookup();
        RenderLivingBase<?> rl = renderer(e);
        if (rl == null) return null;
        ModelBase model = rl.getMainModel();
        if (model == null || model.boxList == null || model.boxList.isEmpty() || FAILED.contains(model)) return null;
        Rig r = CACHE.get(model);
        if (r != null) return r;
        String why = null;
        try {
            r = build(model, rl, e);
            if (r != null) why = r.check(e);
        } catch (Throwable t) {
            Visceral2.LOG.warn("Visceral 2: couldn't read the model of {} ({})", e.getName(), t.toString());
            Debug.error("reading the model of " + Debug.name(e), t);
            why = "error " + t;
            r = null;
        }
        if (r == null || r.parts.isEmpty() || why != null) {
            FAILED.add(model);
            WHY.put(model, why == null ? "no parts" : why);
            Debug.event("no rig for " + Debug.name(e) + ": " + WHY.get(model) + " (drawn whole instead)");
            return null;
        }
        CACHE.put(model, r);
        Debug.event("rig for " + Debug.name(e) + ": " + r.parts.size() + " parts");
        return r;
    }

    /** Why a creature has no rig (for the report). */
    static String whyNot(EntityLivingBase e) {
        RenderLivingBase<?> rl = renderer(e);
        if (rl == null) return "its renderer isn't a living-creature renderer";
        ModelBase m = rl.getMainModel();
        if (m == null || m.boxList == null || m.boxList.isEmpty()) return "its model has no parts";
        String w = WHY.get(m);
        return w == null ? "unknown" : w;
    }

    /** A rig that would make a mess (parts far bigger than the creature, or hundreds of them) isn't used. */
    private String check(EntityLivingBase e) {
        if (parts.size() > 40) return parts.size() + " parts";
        float size = Math.max(0.5f, Math.max(e.width, e.height));
        for (Part p : parts) {
            float dx = (p.maxP[0] - p.minP[0]) * S, dy = (p.maxP[1] - p.minP[1]) * S, dz = (p.maxP[2] - p.minP[2]) * S;
            if (Math.sqrt(dx * dx + dy * dy + dz * dz) > size * 3 + 1.5) return "a part bigger than the creature";
            if (Math.abs(p.restLocal[0]) > size * 3 + 2 || Math.abs(p.restLocal[1]) > size * 3 + 2 || Math.abs(p.restLocal[2]) > size * 3 + 2) return "a part far from the creature";
        }
        return null;
    }

    static void forget() {
        CACHE.clear();
        FAILED.clear();
    }

    // ------------------------------------------------------------------ building

    private static final class Piece {
        ModelRenderer node;
        float[] mat;
        final List<ModelRenderer> kept = new ArrayList<>();
        final List<ModelRenderer> path = new ArrayList<>();
    }

    private static Rig build(ModelBase model, RenderLivingBase<?> rl, EntityLivingBase e) {
        Rig rig = new Rig(model);
        List<ModelRenderer> roots = roots(model);
        if (roots.isEmpty()) return null;
        Map<ModelRenderer, float[]> saved = new IdentityHashMap<>();
        for (ModelRenderer mr : roots) savePose(saved, mr);
        // which parts does it really draw? (a skeleton's model still holds the zombie arms it replaced)
        Set<ModelRenderer> drawn = drawnParts(model, e);
        restore(saved);
        if (!drawn.isEmpty()) {
            List<ModelRenderer> keep = new ArrayList<>();
            for (ModelRenderer mr : roots) if (drawn.contains(mr)) keep.add(mr);
            if (!keep.isEmpty()) roots = keep;
        }
        Set<ModelRenderer> heads = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<ModelRenderer> limbs = Collections.newSetFromMap(new IdentityHashMap<>());
        try {
            float age = e.ticksExisted;
            model.swingProgress = 0f;
            model.isRiding = false;
            model.isChild = e.isChild();
            pose(model, e, 0f, 0f, age, 0f, 0f);
            Map<ModelRenderer, float[]> a0 = snap(model);
            pose(model, e, 0f, 0f, age, 40f, 25f);
            Map<ModelRenderer, float[]> a1 = snap(model);
            pose(model, e, 0f, 1f, age, 0f, 0f);
            Map<ModelRenderer, float[]> b0 = snap(model);
            pose(model, e, 1.7f, 1f, age, 0f, 0f);
            Map<ModelRenderer, float[]> b1 = snap(model);
            for (Map.Entry<ModelRenderer, float[]> en : a0.entrySet()) {
                ModelRenderer mr = en.getKey();
                if (differ(en.getValue(), a1.get(mr))) heads.add(mr);
                else if (differ(b0.get(mr), b1.get(mr))) limbs.add(mr);
            }
            pose(model, e, 0f, 0f, age, 0f, 0f);   // standing still, for the rest positions
        } catch (Throwable ignored) {
            // a model that doesn't like being posed by someone else: keep its pose
        }

        float total = 0f;
        for (ModelRenderer mr : roots) if (!mr.isHidden && mr.showModel) total += subVol(mr, 0);
        total = Math.max(1f, total);
        List<Piece> pieces = new ArrayList<>();
        for (ModelRenderer mr : roots) {
            if (mr.isHidden || !mr.showModel) continue;
            split(mr, M.ident(), total, pieces, new ArrayList<>(), 0);
        }
        List<float[]> mats = new ArrayList<>();
        for (Piece pc : pieces) {
            Part into = null;
            for (int i = 0; i < rig.parts.size(); i++) {
                if (same(mats.get(i), pc.mat) && overlap(rig.parts.get(i), pc)) { into = rig.parts.get(i); break; }
            }
            if (into == null) {
                into = new Part();
                into.index = rig.parts.size();
                into.chain.addAll(pc.path);
                into.chain.add(pc.node);
                rig.parts.add(into);
                mats.add(pc.mat);
            }
            into.roots.add(pc.node);
            into.kids.put(pc.node, pc.kept);
            bounds(into, pc);
            if (anyIn(heads, pc)) into.role = Gore.HEAD;
            else if (anyIn(limbs, pc) && into.role != Gore.HEAD) into.role = Gore.LIMB;
        }
        if (rig.parts.isEmpty()) return null;

        // sizes, rest positions in the creature's own frame
        float[] ent = entityMatrix(rl, e, 0f, 1f, true);
        float tv = 0, ax = 0, ay = 0, az = 0, maxV = 0;
        for (int i = 0; i < rig.parts.size(); i++) {
            Part p = rig.parts.get(i);
            p.cx = (p.minP[0] + p.maxP[0]) * 0.5f * S;
            p.cy = (p.minP[1] + p.maxP[1]) * 0.5f * S;
            p.cz = (p.minP[2] + p.maxP[2]) * 0.5f * S;
            p.hx = Math.max(0.5f, (p.maxP[0] - p.minP[0]) * 0.5f) * S;
            p.hy = Math.max(0.5f, (p.maxP[1] - p.minP[1]) * 0.5f) * S;
            p.hz = Math.max(0.5f, (p.maxP[2] - p.minP[2]) * 0.5f) * S;
            p.vol = Math.max(1f, (p.maxP[0] - p.minP[0]) * (p.maxP[1] - p.minP[1]) * (p.maxP[2] - p.minP[2]));
            float[] w = M.mul(ent, mats.get(i));
            float[] c = M.apply(w, p.cx, p.cy, p.cz);
            p.restLocal = c;   // at yaw 0, world x is the creature's left and z its front
            p.restJoint = M.apply(w, 0, 0, 0);
            float[] mc = M.apply(mats.get(i), p.cx, p.cy, p.cz);
            tv += p.vol; ax += mc[0] * p.vol; ay += mc[1] * p.vol; az += mc[2] * p.vol;
            maxV = Math.max(maxV, p.vol);
            // long axis, and which end is at the joint
            float[] ext = {p.maxP[0] - p.minP[0], p.maxP[1] - p.minP[1], p.maxP[2] - p.minP[2]};
            int k = 1;   // up/down unless clearly longer another way (heads and bodies are cut across)
            if (ext[0] > ext[k] * 1.3f) k = 0;
            if (ext[2] > ext[k] * 1.3f && ext[2] > ext[0]) k = 2;
            p.axis = k;
            float lo = p.minP[k], hi = p.maxP[k];
            if (Math.abs(lo) <= Math.abs(hi)) { p.near = lo; p.far = hi; } else { p.near = hi; p.far = lo; }
        }
        ax /= tv; ay /= tv; az /= tv;
        // the body: nearest the middle of the mass, bigger is likelier
        double best = 1e18;
        for (int i = 0; i < rig.parts.size(); i++) {
            Part p = rig.parts.get(i);
            if (p.role == Gore.HEAD) continue;
            float[] mc = M.apply(mats.get(i), p.cx, p.cy, p.cz);
            double d = (mc[0] - ax) * (mc[0] - ax) + (mc[1] - ay) * (mc[1] - ay) + (mc[2] - az) * (mc[2] - az);
            d /= Math.cbrt(p.vol);
            if (d < best) { best = d; rig.core = i; }
        }
        if (rig.core < 0) rig.core = 0;
        Part core = rig.parts.get(rig.core);
        core.role = Gore.CORE;
        rig.coreLocalY = core.restLocal[1];
        // parts that hold still when walking (a zombie's arms held out, a villager's folded arms, wings, tails)
        // are limbs too if they're limb-sized
        for (Part p : rig.parts) {
            if (p.role != Gore.OTHER) continue;
            if (p.vol <= core.vol * 0.9f && p.vol >= maxV * 0.04f) p.role = Gore.LIMB;
        }
        for (Part p : rig.parts) if (p.role == Gore.LIMB && p.vol < maxV * 0.03f) p.role = Gore.OTHER;
        // the head: the biggest of the parts that turn with the look
        float hv = 0;
        for (Part p : rig.parts) if (p.role == Gore.HEAD && p.vol > hv) { hv = p.vol; rig.head = p.index; }
        // which hangs from which
        for (Part p : rig.parts) {
            if (p.index == rig.core) continue;
            int par = -1;
            for (int k = p.chain.size() - 2; k >= 0 && par < 0; k--) {
                ModelRenderer anc = p.chain.get(k);
                for (Part q : rig.parts) if (q != p && q.roots.contains(anc)) { par = q.index; break; }
            }
            p.parent = par >= 0 ? par : rig.core;
            p.side = p.restLocal[0] > 0.04f ? 1 : p.restLocal[0] < -0.04f ? -1 : 0;
            p.upper = p.restJoint[1] > rig.coreLocalY;
        }
        core.upper = true;
        // a part that carries the head, or two or more limbs, is part of the body (a spine, a chest), not a limb
        if (rig.head < 0) {
            // no part turned with the look: the highest smallish part on top of the body
            float topBest = -1e9f;
            for (Part p : rig.parts) {
                if (p.index == rig.core || p.role == Gore.LIMB || p.vol > core.vol * 1.2f) continue;
                float top = p.restLocal[1];
                if (top > core.restLocal[1] && top > topBest) { topBest = top; rig.head = p.index; }
            }
            if (rig.head >= 0) rig.parts.get(rig.head).role = Gore.HEAD;
        }
        for (Part p : rig.parts) {
            if (p.index == rig.core || p.role == Gore.HEAD) continue;
            int under = 0;
            boolean carriesHead = false;
            for (int j : rig.subtree(p.index)) {
                if (j == p.index) continue;
                Part q = rig.parts.get(j);
                if (q.role == Gore.HEAD) carriesHead = true;
                if (q.role == Gore.LIMB) under++;
            }
            if (carriesHead || under >= 2) p.role = Gore.CORE;
        }
        restore(saved);
        return rig;
    }

    /** Draws the model once with nothing written to the screen, noting every part drawn. */
    private static Set<ModelRenderer> drawnParts(ModelBase model, EntityLivingBase e) {
        Set<ModelRenderer> set = Collections.newSetFromMap(new IdentityHashMap<>());
        GlStateManager.pushMatrix();
        GlStateManager.colorMask(false, false, false, false);
        GlStateManager.depthMask(false);
        Hooks.capture = set;
        Hooks.suspend++;
        try {
            model.render(e, 0f, 0f, e.ticksExisted, 0f, 0f, S);
        } catch (Throwable t) {
            set.clear();
        } finally {
            Hooks.suspend--;
            Hooks.capture = null;
            GlStateManager.colorMask(true, true, true, true);
            GlStateManager.depthMask(true);
            GlStateManager.popMatrix();
        }
        return set;
    }

    // ------------------------------------------------------------------ posing a creature now

    /** Where each part is right now: part space (blocks) to world, relative to the creature's position. */
    static final class Pose {
        Rig rig;
        float[][] mats;
        Map<ModelRenderer, float[]> angles = new IdentityHashMap<>();
        double x, y, z;
        float yaw;
        ResourceLocation tex;
    }

    /** The creature as it stands now (its own animation), or null. */
    static Pose pose(EntityLivingBase e, float pt) {
        Rig rig = of(e);
        if (rig == null) return null;
        RenderLivingBase<?> rl = renderer(e);
        Pose p = new Pose();
        p.rig = rig;
        p.tex = texture(e);
        float yaw = M.lerpAngle(e.prevRenderYawOffset, e.renderYawOffset, pt);
        p.yaw = yaw;
        p.x = e.lastTickPosX + (e.posX - e.lastTickPosX) * pt;
        p.y = e.lastTickPosY + (e.posY - e.lastTickPosY) * pt;
        p.z = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * pt;
        Map<ModelRenderer, float[]> saved = new IdentityHashMap<>();
        List<ModelRenderer> roots = roots(rig.model);
        for (ModelRenderer mr : roots) savePose(saved, mr);
        try {
            float headYaw = MathHelper.wrapDegrees(M.lerpAngle(e.prevRotationYawHead, e.rotationYawHead, pt) - yaw);
            float pitch = e.prevRotationPitch + (e.rotationPitch - e.prevRotationPitch) * pt;
            float lsa = Math.min(1f, e.prevLimbSwingAmount + (e.limbSwingAmount - e.prevLimbSwingAmount) * pt);
            float ls = e.limbSwing - e.limbSwingAmount * (1f - pt);
            rig.model.swingProgress = e.getSwingProgress(pt);
            rig.model.isRiding = e.isRiding();
            rig.model.isChild = e.isChild();
            pose(rig.model, e, ls, lsa, e.ticksExisted + pt, headYaw, pitch);
        } catch (Throwable ignored) {
        }
        float[] ent = entityMatrix(rl, e, yaw, pt, false);
        p.mats = new float[rig.parts.size()][];
        for (Part part : rig.parts) {
            float[] m = ent;
            for (ModelRenderer mr : part.chain) m = M.mul(m, M.part(mr));
            p.mats[part.index] = m;
            for (ModelRenderer mr : part.roots) savePose(p.angles, mr);
        }
        restore(saved);
        return p;
    }

    /**
     * The creature's own transform as RenderLivingBase draws it, relative to its position: turn,
     * flip, its renderer's scale, lift. At rest (for the rig) the turn is left out so x is its left.
     */
    static float[] entityMatrix(RenderLivingBase<?> rl, EntityLivingBase e, float yaw, float pt, boolean rest) {
        float[] m = M.mul(M.scale(-1f, -1f, 1f), preMatrix(rl, e, pt));
        m = M.mul(m, M.translate(0f, -1.501f, 0f));
        ModelBase model = rl.getMainModel();
        if (e.isChild() && (model instanceof ModelBiped || model instanceof ModelQuadruped || model instanceof ModelChicken
                || model instanceof ModelWolf || model instanceof ModelOcelot || model instanceof ModelRabbit)) {
            m = M.mul(m, M.mul(M.scale(0.5f, 0.5f, 0.5f), M.translate(0f, 24f * S, 0f)));
        }
        return M.mul(M.rotY(rest ? 180f : 180f - yaw), m);
    }

    private static final FloatBuffer FB = BufferUtils.createFloatBuffer(16);

    private static float[] preMatrix(RenderLivingBase<?> rl, EntityLivingBase e, float pt) {
        if (preRender == null || rl == null) return M.ident();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.loadIdentity();
            preRender.invoke(rl, e, pt);
            FB.clear();
            GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, FB);
            float[] m = new float[16];
            for (int c = 0; c < 4; c++) for (int r = 0; r < 4; r++) m[r * 4 + c] = FB.get(c * 4 + r);
            if (Float.isNaN(m[0]) || Math.abs(m[15]) < 1e-6f) return M.ident();
            return m;
        } catch (Throwable t) {
            return M.ident();
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.color(1f, 1f, 1f, 1f);
        }
    }

    // ------------------------------------------------------------------ finding a part

    /**
     * The part a target means: the exact one if given (and it exists), else the one of that kind
     * nearest the point. Same answer on every player's game.
     */
    int resolve(Gore.Target t) {
        if (t.group >= 0 && t.group < parts.size()) return t.group;
        if (t.role == Gore.HEAD) return head >= 0 ? head : nearest(t, Gore.HEAD, 0, false, false);
        if (t.role == Gore.CORE) return core;
        int best = nearest(t, Gore.LIMB, t.side, true, true);
        if (best < 0) best = nearest(t, Gore.LIMB, t.side, true, false);
        if (best < 0) best = nearest(t, Gore.LIMB, 0, false, false);
        return best;
    }

    private int nearest(Gore.Target t, int role, int side, boolean bySide, boolean byHalf) {
        int best = -1;
        float bd = Float.MAX_VALUE;
        for (Part p : parts) {
            if (p.role != role) continue;
            if (bySide && side != 0 && p.side != 0 && p.side != side) continue;
            if (byHalf && p.upper != t.upper) continue;
            float dx = p.restLocal[0] - t.lx, dy = p.restLocal[1] - t.ly, dz = p.restLocal[2] - t.lz;
            float d = dx * dx + dy * dy + dz * dz;
            if (d < bd) { bd = d; best = p.index; }
        }
        return best;
    }

    private Set<ModelRenderer> rootSet;

    /** The model parts each rig part starts from. */
    Set<ModelRenderer> rootSet() {
        if (rootSet == null) {
            rootSet = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Part p : parts) rootSet.addAll(p.roots);
        }
        return rootSet;
    }

    /** Every part below this one (hanging from it), this one included. */
    List<Integer> subtree(int i) {
        List<Integer> out = new ArrayList<>();
        out.add(i);
        for (int k = 0; k < out.size(); k++) {
            int cur = out.get(k);
            for (Part p : parts) if (p.parent == cur && p.index != cur && !out.contains(p.index)) out.add(p.index);
        }
        return out;
    }

    // ------------------------------------------------------------------ drawing a part

    /**
     * Draws a part where the GL matrix is (part space, blocks): its boxes as posed, with the small
     * children that stay on it (or everything below it, when whole).
     */
    static void draw(Part g, Map<ModelRenderer, float[]> pose, boolean whole) {
        draw(g, pose, whole, null, null);
    }

    /** As above, cut by plane (part space, pixels; the side kept) when given, capped with meat. */
    static void draw(Part g, Map<ModelRenderer, float[]> pose, boolean whole, float[] plane, BloodType meat) {
        Map<ModelRenderer, float[]> was = new IdentityHashMap<>();
        Map<ModelRenderer, List<ModelRenderer>> kidsWas = new IdentityHashMap<>();
        for (ModelRenderer mr : g.roots) {
            savePose(was, mr);
            kidsWas.put(mr, mr.childModels);
        }
        Hooks.suspend++;
        try {
            applyPose(pose);
            for (ModelRenderer mr : g.roots) {
                // roots of one part share a joint; draw each from the part's frame
                mr.offsetX = mr.offsetY = mr.offsetZ = 0f;
                mr.rotationPointX = mr.rotationPointY = mr.rotationPointZ = 0f;
                mr.rotateAngleX = mr.rotateAngleY = mr.rotateAngleZ = 0f;
                mr.showModel = true;
                mr.isHidden = false;
                if (!whole) {
                    List<ModelRenderer> k = g.kids.get(mr);
                    mr.childModels = k == null || k.isEmpty() ? null : new ArrayList<>(k);
                }
                if (plane != null) CutDraw.render(mr, S, plane, meat);
                else mr.render(S);
            }
        } finally {
            Hooks.suspend--;
            for (Map.Entry<ModelRenderer, List<ModelRenderer>> en : kidsWas.entrySet()) en.getKey().childModels = en.getValue();
            applyPose(was);
        }
    }

    // ------------------------------------------------------------------ model helpers

    private static void split(ModelRenderer node, float[] parentMat, float total, List<Piece> out, List<ModelRenderer> path, int depth) {
        Piece pc = new Piece();
        pc.node = node;
        pc.mat = M.mul(parentMat, M.part(node));
        pc.path.addAll(path);
        float own = ownVol(node);
        List<ModelRenderer> off = new ArrayList<>();
        if (node.childModels != null && depth < 16) {
            for (ModelRenderer c : node.childModels) {
                if (c.isHidden || !c.showModel) { pc.kept.add(c); continue; }
                float sv = subVol(c, 0);
                boolean big = sv >= 0.05f * total && (own >= 1.2f * sv || sv >= 0.15f * total);
                if (own <= 0f || big) off.add(c);
                else pc.kept.add(c);
            }
        }
        if (own > 0f || hasKeptBoxes(pc)) out.add(pc);
        if (off.isEmpty()) return;
        List<ModelRenderer> down = new ArrayList<>(path);
        down.add(node);
        for (ModelRenderer c : off) split(c, pc.mat, total, out, down, depth + 1);
    }

    private static boolean hasKeptBoxes(Piece pc) {
        for (ModelRenderer c : pc.kept) if (!c.isHidden && c.showModel && hasBoxes(c)) return true;
        return false;
    }

    private static float ownVol(ModelRenderer mr) {
        float v = 0f;
        if (mr.cubeList != null) for (ModelBox b : mr.cubeList) v += Math.abs((b.posX2 - b.posX1) * (b.posY2 - b.posY1) * (b.posZ2 - b.posZ1));
        return v;
    }

    private static float subVol(ModelRenderer mr, int depth) {
        if (mr.isHidden || !mr.showModel) return 0f;
        float v = ownVol(mr);
        if (mr.childModels != null && depth < 16) for (ModelRenderer c : mr.childModels) v += subVol(c, depth + 1);
        return v;
    }

    private static boolean anyIn(Set<ModelRenderer> set, Piece pc) {
        if (set.contains(pc.node)) return true;
        for (ModelRenderer c : pc.kept) if (inTree(set, c, 0)) return true;
        return false;
    }

    private static boolean inTree(Set<ModelRenderer> set, ModelRenderer mr, int depth) {
        if (set.contains(mr)) return true;
        if (mr.childModels != null && depth < 16) for (ModelRenderer c : mr.childModels) if (inTree(set, c, depth + 1)) return true;
        return false;
    }

    private static boolean same(float[] a, float[] b) {
        for (int i = 0; i < 16; i++) if (Math.abs(a[i] - b[i]) > 1e-4f) return false;
        return true;
    }

    private static Map<ModelRenderer, float[]> snap(ModelBase model) {
        Map<ModelRenderer, float[]> out = new IdentityHashMap<>();
        for (ModelRenderer mr : model.boxList) out.put(mr, new float[]{mr.rotateAngleX, mr.rotateAngleY, mr.rotateAngleZ});
        return out;
    }

    private static void pose(ModelBase model, EntityLivingBase e, float ls, float lsa, float age, float headYaw, float pitch) {
        model.setLivingAnimations(e, ls, lsa, 1f);
        model.setRotationAngles(ls, lsa, age, headYaw, pitch, S, e);
    }

    private static boolean differ(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return true;
        for (int i = 0; i < a.length; i++) if (Math.abs(a[i] - b[i]) > 0.02f) return true;
        return false;
    }

    static List<ModelRenderer> roots(ModelBase model) {
        Set<ModelRenderer> kids = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ModelRenderer mr : model.boxList) collectKids(mr, kids, 0);
        Set<ModelRenderer> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<ModelRenderer> out = new ArrayList<>();
        for (ModelRenderer mr : model.boxList) if (!kids.contains(mr) && seen.add(mr)) out.add(mr);
        return out;
    }

    private static void collectKids(ModelRenderer mr, Set<ModelRenderer> kids, int depth) {
        if (mr.childModels == null || depth > 16) return;
        for (ModelRenderer c : mr.childModels) if (kids.add(c)) collectKids(c, kids, depth + 1);
    }

    private static boolean hasBoxes(ModelRenderer mr) {
        if (mr.cubeList != null && !mr.cubeList.isEmpty()) return true;
        if (mr.childModels != null) for (ModelRenderer c : mr.childModels) if (hasBoxes(c)) return true;
        return false;
    }

    private static boolean overlap(Part g, Piece pc) {
        Part t = new Part();
        bounds(t, pc);
        float ix = Math.min(g.maxP[0], t.maxP[0]) - Math.max(g.minP[0], t.minP[0]);
        float iy = Math.min(g.maxP[1], t.maxP[1]) - Math.max(g.minP[1], t.minP[1]);
        float iz = Math.min(g.maxP[2], t.maxP[2]) - Math.max(g.minP[2], t.minP[2]);
        if (ix <= 0 || iy <= 0 || iz <= 0) return false;
        float vg = (g.maxP[0] - g.minP[0]) * (g.maxP[1] - g.minP[1]) * (g.maxP[2] - g.minP[2]);
        float vt = (t.maxP[0] - t.minP[0]) * (t.maxP[1] - t.minP[1]) * (t.maxP[2] - t.minP[2]);
        return ix * iy * iz >= 0.5f * Math.min(vg, vt);
    }

    private static void bounds(Part g, Piece pc) {
        boolean any = false;
        if (pc.node.cubeList != null && !pc.node.cubeList.isEmpty()) {
            boxes(g, pc.node, 0f, 0f, 0f);
            any = true;
        }
        for (ModelRenderer c : pc.kept) {
            if (c.isHidden || !c.showModel || !hasBoxes(c)) continue;
            subBounds(g, c, c.rotationPointX, c.rotationPointY, c.rotationPointZ, 1);
            any = true;
        }
        if (!any || g.minP[0] > g.maxP[0]) for (int i = 0; i < 3; i++) { g.minP[i] = Math.min(g.minP[i], -1f); g.maxP[i] = Math.max(g.maxP[i], 1f); }
    }

    private static void boxes(Part g, ModelRenderer mr, float ox, float oy, float oz) {
        if (mr.cubeList == null) return;
        for (ModelBox b : mr.cubeList) {
            g.minP[0] = Math.min(g.minP[0], ox + Math.min(b.posX1, b.posX2));
            g.minP[1] = Math.min(g.minP[1], oy + Math.min(b.posY1, b.posY2));
            g.minP[2] = Math.min(g.minP[2], oz + Math.min(b.posZ1, b.posZ2));
            g.maxP[0] = Math.max(g.maxP[0], ox + Math.max(b.posX1, b.posX2));
            g.maxP[1] = Math.max(g.maxP[1], oy + Math.max(b.posY1, b.posY2));
            g.maxP[2] = Math.max(g.maxP[2], oz + Math.max(b.posZ1, b.posZ2));
        }
    }

    private static void subBounds(Part g, ModelRenderer mr, float ox, float oy, float oz, int depth) {
        boxes(g, mr, ox, oy, oz);
        if (mr.childModels != null && depth < 16) {
            for (ModelRenderer c : mr.childModels) subBounds(g, c, ox + c.rotationPointX, oy + c.rotationPointY, oz + c.rotationPointZ, depth + 1);
        }
    }

    static void savePose(Map<ModelRenderer, float[]> into, ModelRenderer mr) {
        savePose(into, mr, 0);
    }

    private static void savePose(Map<ModelRenderer, float[]> into, ModelRenderer mr, int depth) {
        into.put(mr, new float[]{mr.rotationPointX, mr.rotationPointY, mr.rotationPointZ, mr.rotateAngleX, mr.rotateAngleY,
                mr.rotateAngleZ, mr.offsetX, mr.offsetY, mr.offsetZ, mr.showModel ? 1 : 0, mr.isHidden ? 1 : 0});
        if (mr.childModels != null && depth < 16) for (ModelRenderer c : mr.childModels) savePose(into, c, depth + 1);
    }

    static void applyPose(Map<ModelRenderer, float[]> pose) {
        for (Map.Entry<ModelRenderer, float[]> en : pose.entrySet()) {
            ModelRenderer mr = en.getKey();
            float[] v = en.getValue();
            mr.rotationPointX = v[0]; mr.rotationPointY = v[1]; mr.rotationPointZ = v[2];
            mr.rotateAngleX = v[3]; mr.rotateAngleY = v[4]; mr.rotateAngleZ = v[5];
            mr.offsetX = v[6]; mr.offsetY = v[7]; mr.offsetZ = v[8];
            mr.showModel = v[9] > 0.5f; mr.isHidden = v[10] > 0.5f;
        }
    }

    private static void restore(Map<ModelRenderer, float[]> saved) {
        applyPose(saved);
    }
}
