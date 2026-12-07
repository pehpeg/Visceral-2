package com.visceral2.client;

import net.minecraft.entity.Entity;

import java.lang.reflect.Method;

/**
 * Working with render optimizers. Simplify (and anything built like it) gives each entity a level of
 * detail every frame; Visceral 2's bodies and loose parts are real entities, so they're culled and
 * given a level like any other, and their physics runs slower the lower the detail.
 */
final class Compat {
    private Compat() {}

    private static Method lod;
    private static boolean looked;

    /** The entity's Simplify level of detail (0 full, 1-3 lower), or 0 without Simplify. */
    static int lod(Entity e) {
        if (!looked) {
            looked = true;
            try {
                Class<?> c = Class.forName("com.simplify.client.cull.LodHolder", false, Compat.class.getClassLoader());
                lod = c.getMethod("simplify$getLod");
            } catch (Throwable t) {
                lod = null;
            }
        }
        if (lod == null || !lod.getDeclaringClass().isInstance(e)) return 0;
        try {
            return (Integer) lod.invoke(e);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Physics substeps allowed by the entity's level of detail. */
    static int lodSubsteps(Entity e) {
        int l = lod(e);
        return l <= 0 ? Ragdoll.SUB : l == 1 ? 4 : 2;
    }
}
