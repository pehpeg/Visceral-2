package com.visceral2.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

/** Pixel-art textures made at start: the meat (with bone) seen in a cut, and the pulp of a crushed part, for each kind of insides. */
final class Tex {
    private Tex() {}

    /** The insides to use for the cut caps drawn next. */
    static BloodType current = BloodType.RED;

    private static final Map<BloodType, ResourceLocation> MEAT = new EnumMap<>(BloodType.class);
    private static final Map<BloodType, ResourceLocation> PULP = new EnumMap<>(BloodType.class);

    static void bindMeat() {
        bind(meat(current));
    }

    static void bind(ResourceLocation rl) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(rl);
    }

    static ResourceLocation meat(BloodType t) {
        ResourceLocation rl = MEAT.get(t);
        if (rl == null) {
            rl = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("visceral2_meat_" + t.name().toLowerCase(), make(t, false));
            MEAT.put(t, rl);
        }
        return rl;
    }

    /** The GL texture of the meat, for drawing it with raw GL (inside display lists). */
    static int meatId(BloodType t) {
        ResourceLocation rl = meat(t == null ? BloodType.RED : t);
        net.minecraft.client.renderer.texture.ITextureObject o = Minecraft.getMinecraft().getTextureManager().getTexture(rl);
        return o == null ? 0 : o.getGlTextureId();
    }

    static int pulpId(BloodType t) {
        ResourceLocation rl = pulp(t == null ? BloodType.RED : t);
        net.minecraft.client.renderer.texture.ITextureObject o = Minecraft.getMinecraft().getTextureManager().getTexture(rl);
        return o == null ? 0 : o.getGlTextureId();
    }

    static ResourceLocation pulp(BloodType t) {
        ResourceLocation rl = PULP.get(t);
        if (rl == null) {
            rl = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("visceral2_pulp_" + t.name().toLowerCase(), make(t, true));
            PULP.put(t, rl);
        }
        return rl;
    }

    private static DynamicTexture make(BloodType t, boolean pulp) {
        DynamicTexture dt = new DynamicTexture(16, 16);
        int[] px = dt.getTextureData();
        Random r = new Random(t.ordinal() * 31 + (pulp ? 7 : 0));
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                float n = r.nextFloat();
                int c = n < 0.55f ? t.meatLight : n < 0.85f ? t.meatDark : mix(t.meatDark, 0x000000, 0.35f);
                if (!pulp && r.nextFloat() < 0.06f) c = mix(t.meatLight, 0xffffff, 0.25f);   // fat
                px[y * 16 + x] = 0xff000000 | c;
            }
        }
        if (!pulp) {
            // bone in the middle, ringed darker
            for (int y = 6; y <= 9; y++) for (int x = 6; x <= 9; x++) {
                boolean edge = x == 6 || x == 9 || y == 6 || y == 9;
                boolean corner = (x == 6 || x == 9) && (y == 6 || y == 9);
                if (corner) continue;
                px[y * 16 + x] = 0xff000000 | (edge ? mix(t.bone, 0x000000, 0.25f) : t.bone);
            }
            px[7 * 16 + 7] = 0xff000000 | mix(t.bone, t.meatDark, 0.5f);   // marrow
        } else {
            // bone chips and dark clots through the pulp
            for (int i = 0; i < 14; i++) {
                int x = r.nextInt(16), y = r.nextInt(16);
                px[y * 16 + x] = 0xff000000 | (i < 8 ? t.bone : mix(t.deep, 0x000000, 0.4f));
                if (i < 4 && x < 15) px[y * 16 + x + 1] = 0xff000000 | mix(t.bone, 0x000000, 0.2f);
            }
        }
        dt.updateDynamicTexture();
        return dt;
    }

    static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }
}
