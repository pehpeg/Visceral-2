package com.vesper;

import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

@Config(modid = Vesper.MODID, name = "vesper")
public class VConfig {

    public enum Quality { LOW, MEDIUM, HIGH }

    public enum Look { DARK_FANTASY, NATURAL, WARM, GRIM, VIVID, CUSTOM }

    @Config.Comment("Turn every effect on or off (also the toggle key, F10 by default).")
    public static boolean enabled = true;

    @Config.Comment("LOW: cheapest, effects at reduced resolution with few samples. HIGH: sharper and smoother, costs more.")
    public static Quality quality = Quality.MEDIUM;

    @Config.Comment("Color style. DARK_FANTASY: muted colors, cold shadows, warm firelight, grey mist. CUSTOM uses the numbers in 'grading' below.")
    public static Look look = Look.DARK_FANTASY;

    @Config.Comment("How strongly the look is applied: 0 none, 1 as designed, 1.5 heavier.")
    @Config.RangeDouble(min = 0, max = 1.5)
    public static double lookStrength = 1.0;

    @Config.Comment("Soft shadows where blocks meet (screen-space ambient occlusion).")
    public static boolean ambientOcclusion = true;
    @Config.RangeDouble(min = 0, max = 2)
    public static double aoStrength = 1.0;
    @Config.Comment("How far the shadow reaches, in blocks.")
    @Config.RangeDouble(min = 0.2, max = 4)
    public static double aoRadius = 1.0;

    @Config.Comment("A glow around bright things: torches, lava, glowstone, the sun.")
    public static boolean bloom = true;
    @Config.RangeDouble(min = 0, max = 2)
    public static double bloomStrength = 0.7;
    @Config.Comment("How bright a pixel must be before it glows (0..1).")
    @Config.RangeDouble(min = 0, max = 1)
    public static double bloomThreshold = 0.62;

    @Config.Comment("Rays of light from the sun and moon through trees, clouds and terrain.")
    public static boolean lightShafts = true;
    @Config.RangeDouble(min = 0, max = 2)
    public static double shaftStrength = 0.4;

    @Config.Comment("Moving light: a torch (or any light block) in a hand, dropped light items, burning mobs, fireballs, blazes.\n"
            + "Done in the shader, so no chunk is ever rebuilt for it.")
    public static boolean dynamicLights = true;
    @Config.Comment("1 = as bright as the same item placed as a block.")
    @Config.RangeDouble(min = 0, max = 1.5)
    public static double dynamicLightStrength = 1.0;
    @Config.Comment("Tint held lights with the item's color (blue for sea lanterns, red for redstone...). Off: exactly like a placed block.")
    public static boolean coloredDynamicLights = false;
    @Config.Comment("How far away (blocks) a light source is still considered.")
    @Config.RangeDouble(min = 8, max = 96)
    public static double dynamicLightRange = 40;
    @Config.Comment("At most this many lights at once (the nearest ones).")
    @Config.RangeInt(min = 1, max = 16)
    public static int dynamicLightMax = 12;
    @Config.Comment("Extra light items: 'modid:item=level' or 'modid:item=level:RRGGBB' (hex color). '*' works as a wildcard.\n"
            + "Blocks that give light (torches, lanterns, glowstone...) already work when held, modded ones too.")
    public static String[] dynamicLightItems = {"minecraft:lava_bucket=15:FF6A1E"};
    @Config.Comment("Extra light-giving creatures and projectiles, same format: 'modid:entity=level' or '...=level:RRGGBB'.\n"
            + "Burning creatures, fireballs (modded ones too) and names like fire/flame/blaze/wisp/lantern already glow.")
    public static String[] dynamicLightEntities = {};

    @Config.Comment("Light bouncing off nearby surfaces: a lit wall tints the floor next to it, colored blocks spill their color.")
    public static boolean indirectLight = true;
    @Config.RangeDouble(min = 0, max = 2)
    public static double indirectStrength = 0.7;

    @Config.Comment("A soft light outline on the edges of blocks and creatures against what's behind them.")
    public static boolean rimLight = true;
    @Config.RangeDouble(min = 0, max = 2)
    public static double rimStrength = 0.4;

    @Config.Comment("Monitor mode used in fullscreen: 'native' (your desktop's) or like '1920x1080@60'.\n"
            + "Easiest to pick with the Resolution... button on the pause menu.")
    public static String fullscreenResolution = "native";

    @Config.Comment("Haze in the distance and low valleys, tinted by the sun.")
    public static boolean atmosphere = true;
    @Config.RangeDouble(min = 0, max = 3)
    public static double hazeDensity = 0.8;

    @Config.Comment("Color grading and vignette.")
    public static boolean colorGrading = true;
    @Config.RangeDouble(min = 0, max = 1)
    public static double vignette = 0.5;
    @Config.Comment("Fine film grain (0 = none).")
    @Config.RangeDouble(min = 0, max = 1)
    public static double filmGrain = 0.25;

    @Config.Comment("Used when look = CUSTOM.")
    public static Grading grading = new Grading();

    @Config.Comment("Show the cost of the effects (milliseconds per frame) on the F3 screen.")
    public static boolean showTiming = true;

    @Config.Comment("Show a 'Shaders' button on the pause menu.")
    public static boolean pauseButton = true;

    public static class Grading {
        @Config.RangeDouble(min = 0.5, max = 2)
        public double exposure = 1.0;
        @Config.RangeDouble(min = 0.5, max = 2)
        public double contrast = 1.06;
        @Config.RangeDouble(min = 0, max = 2)
        public double saturation = 1.1;
        @Config.Comment("Negative is cooler (blue), positive warmer (orange).")
        @Config.RangeDouble(min = -0.5, max = 0.5)
        public double warmth = 0.03;
        @Config.Comment("0: haze takes the sky's color, 1: a cold grey mist.")
        @Config.RangeDouble(min = 0, max = 1)
        public double mist = 0;
    }

    /** exposure, contrast, saturation, warmth, shadow tint rgb, highlight tint rgb, mist, green mute, sky darkening */
    static final float[] NEUTRAL = {1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 0, 0, 0};

    public static float[] grade() {
        float[] g;
        switch (look) {
            case DARK_FANTASY: g = new float[]{0.84f, 1.22f, 0.5f, 0.0f, 0.82f, 0.94f, 1.06f, 1.1f, 0.97f, 0.8f, 1.0f, 0.7f, 0.38f}; break;
            case WARM: g = new float[]{1.03f, 1.08f, 1.12f, 0.09f, 1, 1, 1, 1, 1, 1, 0, 0, 0}; break;
            case GRIM: g = new float[]{0.95f, 1.16f, 0.75f, -0.05f, 0.94f, 0.98f, 1.06f, 1.03f, 1.0f, 0.95f, 0.45f, 0.3f, 0.15f}; break;
            case VIVID: g = new float[]{1.02f, 1.12f, 1.3f, 0.03f, 1, 1, 1, 1, 1, 1, 0, 0, 0}; break;
            case CUSTOM: g = new float[]{(float) grading.exposure, (float) grading.contrast, (float) grading.saturation, (float) grading.warmth,
                    1, 1, 1, 1, 1, 1, (float) grading.mist, 0, 0}; break;
            default: g = new float[]{1.0f, 1.06f, 1.1f, 0.03f, 1, 1, 1, 1, 1, 1, 0, 0, 0};
        }
        // the look's strength: 0 is no grading at all, 1 as designed, up to 1.5 even heavier
        float k = (float) lookStrength;
        for (int i = 0; i < g.length; i++) g[i] = NEUTRAL[i] + (g[i] - NEUTRAL[i]) * k;
        return g;
    }

    public static class Sync {
        @SubscribeEvent
        public static void onChanged(ConfigChangedEvent.OnConfigChangedEvent e) {
            if (e.getModID().equals(Vesper.MODID)) {
                ConfigManager.sync(Vesper.MODID, Config.Type.INSTANCE);
                Lights.clearCache();
            }
        }
    }

    /** 'modid:name' against a pattern where '*' matches anything */
    static boolean matches(String pattern, String id) {
        if (pattern.equals(id)) return true;
        if (!pattern.contains("*")) return false;
        String[] parts = pattern.split("\\*", -1);
        StringBuilder re = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) re.append(".*");
            re.append(java.util.regex.Pattern.quote(parts[i]));
        }
        return id.matches(re.toString());
    }

    public static void save() {
        ConfigManager.sync(Vesper.MODID, Config.Type.INSTANCE);
    }
}
