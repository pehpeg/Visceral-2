package com.flinch.client;

import com.flinch.Flinch;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelBox;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.entity.EntityLivingBase;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A creature's body plan, read from its own model, whatever mod it comes from. The model is posed a few times
 * the way Minecraft poses it: the parts that turn when it looks around are its head; the ones that swing when it
 * walks are its limbs (legs if they reach the ground, arms otherwise); the biggest part that does neither is its
 * body; everything else that hangs off something (tails, wings, necks, forearms, jaws) is a chain that trails and
 * swings. Read once per model and kept.
 */
final class Rig {

    enum Role { CORE, HEAD, ARM, LEG, CHAIN, NONE }

    static final class Part {
        ModelRenderer mr;
        Part parent;
        final List<Part> kids = new ArrayList<>();
        Role role = Role.NONE;
        int index;
        boolean root;
        /** rest pose: the part's frame in model space (pixels), and the parent's */
        float[] frame, parentFrame;
        float restX, restY, restZ;
        /** model space (pixels): joint, centre, and the far end (for legs: the foot) */
        float[] pivot, centre, tip;
        float vol, length, mass;
        int group;   // legs: which ones step together
        String name;
        /** seen being drawn (models sometimes keep spare parts they never draw) */
        boolean drawn;
        /** a part drawn over another at the same joint and pose (a player's sleeve, a hat layer): moves exactly with it */
        Part leader;

        Part lead() {
            return leader != null ? leader : this;
        }

        /** same parent, joint and pose as another part (an overlay of it) */
        boolean leaderCandidateOf(Part o) {
            return o != null && o.parent == parent && Math.abs(o.restX - restX) < 0.01f && Math.abs(o.restY - restY) < 0.01f
                    && Math.abs(o.restZ - restZ) < 0.01f && pivot != null && o.pivot != null && Mat.len(Mat.sub(pivot, o.pivot)) < 0.01f;
        }
    }

    final List<Part> parts = new ArrayList<>();
    final Map<ModelRenderer, Part> byMr = new IdentityHashMap<>();
    /** armour and other layer models whose parts copy this model's: their part -> ours */
    final Map<ModelRenderer, Part> twins = new IdentityHashMap<>();
    final Set<ModelRenderer> notTwins = Collections.newSetFromMap(new IdentityHashMap<>());
    Part core, head;
    final List<Part> legs = new ArrayList<>();
    /** where the whole body leans and turns about (model space, pixels): the hips, or the body's bottom */
    float[] leanPivot;
    float height = 24, mass = 1;
    String summary = "";

    // ------------------------------------------------------------------ reading a model

    private static final Map<ModelBase, Rig> CACHE = new IdentityHashMap<>();
    private static final Map<ModelBase, String> FAILED = new IdentityHashMap<>();

    static Rig of(ModelBase model, EntityLivingBase e) {
        if (model == null) return null;
        Rig r = CACHE.get(model);
        if (r != null || FAILED.containsKey(model)) return r;
        try {
            r = build(model, e);
        } catch (Throwable t) {
            Flinch.LOG.warn("Flinch: couldn't read the model of {} ({})", e.getName(), t.toString());
            r = null;
        }
        if (r == null) {
            FAILED.put(model, "its model has no usable parts");
            return null;
        }
        CACHE.put(model, r);
        return r;
    }

    static String whyNot(ModelBase model) {
        return model == null ? "no model" : FAILED.getOrDefault(model, "not read yet");
    }

    static void forget() {
        CACHE.clear();
        FAILED.clear();
    }

    private static Rig build(ModelBase model, EntityLivingBase e) {
        if (model.boxList == null || model.boxList.isEmpty()) return null;
        Rig rig = new Rig();
        // the top-level parts: those no other part holds
        Set<ModelRenderer> held = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ModelRenderer mr : model.boxList) if (mr.childModels != null) held.addAll(mr.childModels);
        List<ModelRenderer> roots = new ArrayList<>();
        for (ModelRenderer mr : model.boxList) if (!held.contains(mr)) roots.add(mr);
        if (roots.isEmpty()) return null;

        // pose it a few ways and see what moves
        Map<ModelRenderer, float[]> saved = snapshot(model);
        Set<ModelRenderer> looks = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<ModelRenderer> swings = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<ModelRenderer, float[]> rest = saved;
        try {
            float age = e.ticksExisted + 0.5f;
            pose(model, e, 0, 0, age, 0, 0);
            Map<ModelRenderer, float[]> a = snapshot(model);
            pose(model, e, 0, 0, age, 35, 20);
            Map<ModelRenderer, float[]> b = snapshot(model);
            pose(model, e, 0, 0.9f, age, 0, 0);
            Map<ModelRenderer, float[]> c = snapshot(model);
            pose(model, e, 1.6f, 0.9f, age, 0, 0);
            Map<ModelRenderer, float[]> d = snapshot(model);
            for (ModelRenderer mr : a.keySet()) {
                if (moved(a.get(mr), b.get(mr))) looks.add(mr);
                else if (moved(c.get(mr), d.get(mr))) swings.add(mr);
            }
            pose(model, e, 0, 0, age, 0, 0);
            rest = snapshot(model);
        } catch (Throwable ignored) {
            // a model that won't be posed from outside: it keeps the pose it has
        } finally {
            restore(saved);
        }

        // every part, with its rest frame in model space
        float scale = 1f;   // pixels
        for (ModelRenderer mr : roots) add(rig, mr, null, Mat.identity(), rest);
        if (rig.parts.isEmpty()) return null;
        if (rig.parts.size() > 200) return null;

        // sizes
        float ground = -1e9f, top = 1e9f;
        for (Part p : rig.parts) {
            float[] lo = {1e9f, 1e9f, 1e9f}, hi = {-1e9f, -1e9f, -1e9f};
            float vol = 0;
            if (p.mr.cubeList != null) for (ModelBox b : p.mr.cubeList) {
                vol += Math.abs((b.posX2 - b.posX1) * (b.posY2 - b.posY1) * (b.posZ2 - b.posZ1));
                for (int k = 0; k < 8; k++) {
                    float[] q = Mat.point(p.frame, (k & 1) == 0 ? b.posX1 : b.posX2, (k & 2) == 0 ? b.posY1 : b.posY2, (k & 4) == 0 ? b.posZ1 : b.posZ2);
                    for (int i = 0; i < 3; i++) { lo[i] = Math.min(lo[i], q[i]); hi[i] = Math.max(hi[i], q[i]); }
                }
            }
            p.vol = vol;
            p.pivot = Mat.point(p.frame, 0, 0, 0);
            if (vol > 0) {
                p.centre = new float[]{(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2};
                ground = Math.max(ground, hi[1]);
                top = Math.min(top, lo[1]);
                // the far end: the box corner farthest from the joint
                float best = -1;
                for (ModelBox b : p.mr.cubeList) for (int k = 0; k < 8; k++) {
                    float[] q = Mat.point(p.frame, (k & 1) == 0 ? b.posX1 : b.posX2, (k & 2) == 0 ? b.posY1 : b.posY2, (k & 4) == 0 ? b.posZ1 : b.posZ2);
                    float dd = Mat.len(Mat.sub(q, p.pivot));
                    if (dd > best) { best = dd; p.tip = q; }
                }
                // for a hanging limb the foot is the bottom middle, not a corner
                float[] bottom = {(lo[0] + hi[0]) / 2, hi[1], (lo[2] + hi[2]) / 2};
                if (hi[1] - p.pivot[1] > (hi[0] - lo[0]) && hi[1] - p.pivot[1] > (hi[2] - lo[2])) p.tip = bottom;
                p.length = Math.max(1, Mat.len(Mat.sub(p.tip, p.pivot)));
            } else {
                p.centre = p.pivot;
                p.tip = p.pivot;
                p.length = 1;
            }
        }
        if (ground < -1e8f) return null;
        rig.height = Math.max(4, ground - top);

        // roles. First what moved when posed: turning with the look = head, swinging when walking = a limb.
        for (Part p : rig.parts) {
            if (looks.contains(p.mr) && !underRole(p, Role.HEAD, rig)) p.role = Role.HEAD;
            else if (swings.contains(p.mr)) p.role = Role.ARM;   // arms or legs, sorted below
        }
        // the head: the biggest part (with what it holds) that turns with the look
        for (Part p : rig.parts) if (p.role == Role.HEAD && (rig.head == null || subVol(p) > subVol(rig.head))) rig.head = p;
        for (Part p : rig.parts) if (p.role == Role.HEAD && p != rig.head && !underRole(p, Role.HEAD, rig) && !p.leaderCandidateOf(rig.head)) p.role = Role.NONE;
        // the body: the biggest part that isn't the head or in it, and doesn't swing
        Part core = null;
        float coreVol = 0;
        for (Part p : rig.parts) {
            if (p.role != Role.NONE || p.vol <= coreVol || inSubtree(p, rig.head) || underRole(p, Role.ARM, rig)) continue;
            coreVol = p.vol;
            core = p;
        }
        if (core == null) for (Part p : rig.parts) if (p.vol > coreVol && !inSubtree(p, rig.head)) { coreVol = p.vol; core = p; }
        if (core == null) return null;
        core.role = Role.CORE;
        rig.core = core;
        float total = 0;
        for (Part p : rig.parts) total += p.vol;
        float coreHalfX = 0;
        if (core.mr.cubeList != null) for (ModelBox bx : core.mr.cubeList) coreHalfX = Math.max(coreHalfX, Math.abs(bx.posX2 - bx.posX1) / 2);
        float tol = Math.max(2.5f, rig.height * 0.12f);

        // Then by build, for every limb that hangs off the body (or off what holds the body, like a hip bone): a
        // limb whose lowest point reaches the ground is a leg, one hanging at the side is an arm, anything else
        // (tails, wings, crests) is a chain. A limb found by posing keeps being a limb; a "swinging" one that
        // reaches the ground is a leg even when its foot is a part of its own (dragon legs in three pieces).
        java.util.Set<Part> spine = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Part q = core; q != null; q = q.parent) spine.add(q);
        List<Part> limbRoots = new ArrayList<>();
        for (Part p : rig.parts) {
            if (spine.contains(p) || inSubtree(p, rig.head) && p != rig.head) continue;
            boolean offSpine = p.parent == null || spine.contains(p.parent);
            if (!offSpine || p == rig.head || p.role == Role.HEAD || p.leaderCandidateOf(core)) continue;
            if (subVol(p) < total * 0.008f) continue;
            limbRoots.add(p);
        }
        for (Part limb : limbRoots) {
            float[] low = lowest(limb);
            boolean reaches = low != null && low[1] >= ground - tol;
            boolean belowBody = limb.pivot[1] >= core.centre[1] - 1 || (low != null && low[1] > core.centre[1] + rig.height * 0.25f);
            Part swing = firstWith(limb, Role.ARM);
            if (reaches && belowBody) {
                Part leg = swing != null ? swing : limb;
                leg.role = Role.LEG;
                leg.tip = lowest(leg) != null ? lowest(leg) : leg.tip;
                leg.length = Math.max(1, Mat.len(Mat.sub(leg.tip, leg.pivot)));
                for (Part d : subtree(leg)) if (d != leg && d.role != Role.LEG) d.role = Role.NONE;
            } else if (swing != null) {
                // posed limbs above the ground stay arms
            } else {
                boolean side = Math.abs(limb.pivot[0] - core.centre[0]) >= Math.max(1, coreHalfX * 0.6f);
                boolean high = limb.pivot[1] <= core.centre[1] + 1;
                if (side && high && Mat.len(Mat.sub(lowest(limb) == null ? limb.tip : lowest(limb), limb.pivot)) >= 5) limb.role = Role.ARM;
                else limb.role = Role.CHAIN;
            }
        }
        // what's left that holds boxes: chains (forearms, tail segments, necks), unless it's a detail of the head
        for (Part p : rig.parts) {
            if (p.role != Role.NONE || p.vol <= 0) continue;
            if (inSubtree(p, rig.head) || underRole(p, Role.LEG, rig)) continue;
            if (p.vol < coreVol * 0.01f) continue;   // tiny details ride along
            p.role = Role.CHAIN;
        }
        // layers over a part (sleeves, hats, outer skins): same parent, same joint, same pose -> they follow it
        for (int i = 0; i < rig.parts.size(); i++) {
            Part p = rig.parts.get(i);
            for (int j = 0; j < i; j++) {
                Part q = rig.parts.get(j);
                if (q.parent != p.parent || q.leader != null) continue;
                if (Mat.len(Mat.sub(p.pivot, q.pivot)) < 0.01f && Math.abs(p.restX - q.restX) < 0.01f && Math.abs(p.restY - q.restY) < 0.01f
                        && Math.abs(p.restZ - q.restZ) < 0.01f && q.role != Role.NONE && p != core
                        // a layer covers the same box (a biped's body shares the head's joint but sits below it)
                        && p.centre != null && q.centre != null && Mat.len(Mat.sub(p.centre, q.centre)) < 1.5f) {
                    p.leader = q;
                    p.role = q.role;
                    break;
                }
            }
        }

        // masses: by volume, relative to the body
        for (Part p : rig.parts) p.mass = (float) Math.max(0.08, Math.cbrt(Math.max(1, p.vol) / Math.max(1, coreVol)) * 2.5);
        // legs and how they step: alternate sides, and front against back
        for (Part p : rig.parts) if (p.role == Role.LEG && p.leader == null) rig.legs.add(p);
        float hip = -1e9f;
        for (Part l : rig.legs) {
            boolean left = l.pivot[0] > core.centre[0];
            boolean front = l.pivot[2] < core.centre[2];
            l.group = (left ? 1 : 0) ^ (rig.legs.size() > 2 && front ? 1 : 0);
            hip = Math.max(hip, l.pivot[1]);
        }
        rig.leanPivot = rig.legs.isEmpty() ? new float[]{core.centre[0], ground, core.centre[2]}
                : new float[]{core.centre[0], Math.min(hip, ground), core.centre[2]};
        rig.mass = Math.max(0.3f, Math.min(8f, coreVol / 384f));   // a zombie's body is 8 x 12 x 4

        int heads = 0, arms = 0, legsN = 0, chains = 0;
        for (Part p : rig.parts) {
            if (p.leader != null) continue;
            switch (p.role) {
                case HEAD: heads++; break;
                case ARM: arms++; break;
                case LEG: legsN++; break;
                case CHAIN: chains++; break;
                default: break;
            }
        }
        rig.summary = "body" + (heads > 0 ? ", head" : ", no head") + ", " + arms + " arm(s), " + legsN + " leg(s), " + chains + " chain part(s), "
                + rig.parts.size() + " parts in all";
        return rig;
    }

    static List<Part> subtree(Part p) {
        List<Part> out = new ArrayList<>();
        out.add(p);
        for (int i = 0; i < out.size(); i++) out.addAll(out.get(i).kids);
        return out;
    }

    private static boolean inSubtree(Part p, Part top) {
        if (top == null) return false;
        for (Part a = p; a != null; a = a.parent) if (a == top) return true;
        return false;
    }

    private static float subVol(Part p) {
        float v = 0;
        for (Part q : subtree(p)) v += q.vol;
        return v;
    }

    private static Part firstWith(Part p, Role r) {
        for (Part q : subtree(p)) if (q.role == r) return q;
        return null;
    }

    /** the bottom middle of the lowest box in a part and what it holds (model pixels), or null */
    private static float[] lowest(Part p) {
        float[] best = null;
        for (Part q : subtree(p)) {
            if (q.mr.cubeList == null) continue;
            for (ModelBox b : q.mr.cubeList) {
                float lo0 = 1e9f, hi0 = -1e9f, lo2 = 1e9f, hi2 = -1e9f, bottom = -1e9f;
                for (int k = 0; k < 8; k++) {
                    float[] c = Mat.point(q.frame, (k & 1) == 0 ? b.posX1 : b.posX2, (k & 2) == 0 ? b.posY1 : b.posY2, (k & 4) == 0 ? b.posZ1 : b.posZ2);
                    lo0 = Math.min(lo0, c[0]); hi0 = Math.max(hi0, c[0]);
                    lo2 = Math.min(lo2, c[2]); hi2 = Math.max(hi2, c[2]);
                    bottom = Math.max(bottom, c[1]);
                }
                if (best == null || bottom > best[1]) best = new float[]{(lo0 + hi0) / 2, bottom, (lo2 + hi2) / 2};
            }
        }
        return best;
    }

    private static boolean underRole(Part p, Role role, Rig rig) {
        for (Part a = p.parent; a != null; a = a.parent) if (a.role == role) return true;
        return false;
    }

    private static void add(Rig rig, ModelRenderer mr, Part parent, float[] parentFrame, Map<ModelRenderer, float[]> pose) {
        if (rig.byMr.containsKey(mr)) return;
        Part p = new Part();
        p.mr = mr;
        p.parent = parent;
        p.root = parent == null;
        p.index = rig.parts.size();
        p.name = mr.boxName != null ? mr.boxName : ("part " + p.index);
        float[] a = pose.get(mr);
        if (a == null) a = new float[]{mr.rotateAngleX, mr.rotateAngleY, mr.rotateAngleZ, mr.rotationPointX, mr.rotationPointY, mr.rotationPointZ};
        p.restX = a[0]; p.restY = a[1]; p.restZ = a[2];
        p.parentFrame = parentFrame;
        p.frame = Mat.part(parentFrame, 1f, mr.offsetX * 16f, mr.offsetY * 16f, mr.offsetZ * 16f, a[3], a[4], a[5], a[0], a[1], a[2]);
        rig.parts.add(p);
        rig.byMr.put(mr, p);
        if (parent != null) parent.kids.add(p);
        if (mr.childModels != null) for (ModelRenderer k : mr.childModels) add(rig, k, p, p.frame, pose);
    }

    private static void pose(ModelBase m, EntityLivingBase e, float swing, float amount, float age, float yaw, float pitch) {
        m.swingProgress = 0;
        m.isRiding = false;
        m.setLivingAnimations(e, swing, amount, 1f);
        m.setRotationAngles(swing, amount, age, yaw, pitch, 0.0625f, e);
    }

    private static Map<ModelRenderer, float[]> snapshot(ModelBase m) {
        Map<ModelRenderer, float[]> s = new IdentityHashMap<>();
        for (ModelRenderer mr : m.boxList)
            s.put(mr, new float[]{mr.rotateAngleX, mr.rotateAngleY, mr.rotateAngleZ, mr.rotationPointX, mr.rotationPointY, mr.rotationPointZ});
        return s;
    }

    private static void restore(Map<ModelRenderer, float[]> s) {
        for (Map.Entry<ModelRenderer, float[]> en : s.entrySet()) {
            ModelRenderer mr = en.getKey();
            float[] v = en.getValue();
            mr.rotateAngleX = v[0]; mr.rotateAngleY = v[1]; mr.rotateAngleZ = v[2];
            mr.rotationPointX = v[3]; mr.rotationPointY = v[4]; mr.rotationPointZ = v[5];
        }
    }

    private static boolean moved(float[] a, float[] b) {
        if (a == null || b == null) return false;
        for (int i = 0; i < 6; i++) if (Math.abs(a[i] - b[i]) > 0.02f) return true;
        return false;
    }

    /** A part of another model drawn with this creature (armour layers): ours if its joint and pose match a top-level part of ours. */
    Part twinOf(ModelRenderer mr) {
        Part p = twins.get(mr);
        if (p != null || notTwins.contains(mr)) return p;
        for (Part q : parts) {
            if (!q.root) continue;
            ModelRenderer o = q.mr;
            if (Math.abs(o.rotationPointX - mr.rotationPointX) < 0.01f && Math.abs(o.rotationPointY - mr.rotationPointY) < 0.01f
                    && Math.abs(o.rotationPointZ - mr.rotationPointZ) < 0.01f && Math.abs(o.rotateAngleX - mr.rotateAngleX) < 0.01f
                    && Math.abs(o.rotateAngleY - mr.rotateAngleY) < 0.01f && Math.abs(o.rotateAngleZ - mr.rotateAngleZ) < 0.01f) {
                p = q;
                break;
            }
        }
        if (p != null) twins.put(mr, p);
        else notTwins.add(mr);
        return p;
    }
}
