package com.vesper;

import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

@Config(modid = Vesper.MODID, name = "vesper")
public class VConfig {

    public enum Quality { LOW, MEDIUM, HIGH }

    public enum Look { NATURAL, WARM, GRIM, VIVID, CUSTOM }

    @Config.Comment("Turn every effect on or off (also the toggle key, F7 by default).")
    public static boolean enabled = true;

    @Config.Comment("LOW: cheapest, effects at reduced resolution with few samples. HIGH: sharper and smoother, costs more.")
    public static Quality quality = Quality.MEDIUM;

    @Config.Comment("Color style. CUSTOM uses the numbers in 'grading' below.")
    public static Look look = Look.NATURAL;

    @Config.Comment("Soft shadows where blocks meet (screen-space ambient occlusion).")
    public static boolean ambientOcclusion = true;
    @Config.RangeDouble(min = 0, max = 2)
    public static double aoStrength = 0.8;
    @Config.Comment("How far the shadow reaches, in blocks.")
    @Config.RangeDouble(min = 0.2, max = 4)
    public static double aoRadius = 1.0;

    @Config.Comment("A glow around bright things: torches, lava, glowstone, the sun.")
    public static boolean bloom = true;
    @Config.RangeDouble(min = 0, max = 2)
    public static double bloomStrength = 0.45;
    @Config.Comment("How bright a pixel must be before it glows (0..1).")
    @Config.RangeDouble(min = 0, max = 1)
    public static double bloomThreshold = 0.68;

    @Config.Comment("Rays of light from the sun and moon through trees, clouds and terrain.")
    public static boolean lightShafts = true;
    @Config.RangeDouble(min = 0, max = 2)
    public static double shaftStrength = 0.5;

    @Config.Comment("Haze in the distance and low valleys, tinted by the sun.")
    public static boolean atmosphere = true;
    @Config.RangeDouble(min = 0, max = 3)
    public static double hazeDensity = 0.7;

    @Config.Comment("Color grading and vignette.")
    public static boolean colorGrading = true;
    @Config.RangeDouble(min = 0, max = 1)
    public static double vignette = 0.3;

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
    }

    /** exposure, contrast, saturation, warmth for the current look */
    public static float[] grade() {
        switch (look) {
            case WARM: return new float[]{1.03f, 1.08f, 1.12f, 0.09f};
            case GRIM: return new float[]{0.96f, 1.16f, 0.78f, -0.05f};
            case VIVID: return new float[]{1.02f, 1.12f, 1.3f, 0.03f};
            case CUSTOM: return new float[]{(float) grading.exposure, (float) grading.contrast, (float) grading.saturation, (float) grading.warmth};
            default: return new float[]{1.0f, 1.06f, 1.1f, 0.03f};
        }
    }

    public static class Sync {
        @SubscribeEvent
        public static void onChanged(ConfigChangedEvent.OnConfigChangedEvent e) {
            if (e.getModID().equals(Vesper.MODID)) ConfigManager.sync(Vesper.MODID, Config.Type.INSTANCE);
        }
    }

    public static void save() {
        ConfigManager.sync(Vesper.MODID, Config.Type.INSTANCE);
    }
}
