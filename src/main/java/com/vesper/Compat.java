package com.vesper;

import net.minecraftforge.fml.common.Loader;

import java.lang.reflect.Field;

/** Other mods Vesper works alongside, read without depending on them. */
final class Compat {

    private static Boolean simplify;
    private static Field debugField, wireframeField;

    static boolean simplifyLoaded() {
        if (simplify == null) simplify = Loader.isModLoaded("simplify");
        return simplify;
    }

    static boolean relictiumLoaded() {
        return Loader.isModLoaded("vintagium");
    }

    /** Simplify's wireframe view (F9) draws the world as lines: the effects would only get in the way. */
    static boolean simplifyWireframe() {
        if (!simplifyLoaded()) return false;
        try {
            if (debugField == null) {
                Class<?> cfg = Class.forName("com.simplify.SimplifyConfig");
                debugField = cfg.getField("DEBUG");
                wireframeField = debugField.getType().getField("wireframe");
            }
            return wireframeField.getBoolean(debugField.get(null));
        } catch (Throwable t) {
            simplify = false;   // a Simplify without this setting: nothing to check
            return false;
        }
    }
}
