package com.vesper;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.EntityBlaze;
import net.minecraft.entity.monster.EntityMagmaCube;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Dynamic lights: light-giving things that move (a torch in a hand, a dropped glowstone, a burning zombie, a fireball)
 * are collected each frame and lit in the composite pass from the depth image. Nothing in the world's light data
 * changes, so no chunk is ever rebuilt for it (the usual cost of dynamic lights, and with Relictium a big one).
 */
final class Lights {

    static final int MAX = 16;
    /** per light: x, y, z (relative to the camera entity's feet), radius; then r, g, b, strength */
    static final float[] POS = new float[MAX * 4], COL = new float[MAX * 4];
    static int count;

    private static final class L {
        double x, y, z, d2;
        int level;
        float r, g, b;
    }

    private static final List<L> found = new ArrayList<>();
    private static final Map<Item, int[]> cache = new HashMap<>();   // item -> {level, rgb}

    /** after a config change (the item list may differ) */
    static void clearCache() {
        cache.clear();
    }

    static void collect(Minecraft mc, float pt, double fx, double fy, double fz) {
        count = 0;
        found.clear();
        if (!VConfig.dynamicLights || mc.world == null) return;
        double range = VConfig.dynamicLightRange;
        double r2 = range * range;
        for (Entity e : mc.world.loadedEntityList) {
            double ex = e.lastTickPosX + (e.posX - e.lastTickPosX) * pt;
            double ey = e.lastTickPosY + (e.posY - e.lastTickPosY) * pt;
            double ez = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * pt;
            double dx = ex - fx, dy = ey - fy, dz = ez - fz;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > r2) continue;
            int level = 0, rgb = 0;
            double hy = e.height * 0.5;
            if (e instanceof EntityLivingBase) {
                EntityLivingBase l = (EntityLivingBase) e;
                for (ItemStack s : new ItemStack[]{l.getHeldItemMainhand(), l.getHeldItemOffhand()}) {
                    int[] v = of(s);
                    if (v[0] > level) { level = v[0]; rgb = v[1]; }
                }
                hy = e.height * 0.7;
                if (e instanceof EntityBlaze && level < 10) { level = 10; rgb = 0xFF8C30; }
                if (e instanceof EntityMagmaCube && level < 8) { level = 8; rgb = 0xFF6020; }
            } else if (e instanceof EntityItem) {
                int[] v = of(((EntityItem) e).getItem());
                level = v[0]; rgb = v[1];
                hy = 0.25;
            } else if (e instanceof EntityFireball) {
                level = 13; rgb = 0xFF7A2A;
            } else if (e instanceof EntityArrow && e.isBurning()) {
                level = 9; rgb = 0xFF8A3A;
            }
            if (e.isBurning() && level < 13) { level = 13; rgb = 0xFF7A2A; }
            if (level <= 0) continue;
            L l = new L();
            l.x = dx; l.y = dy + hy; l.z = dz; l.d2 = d2; l.level = level;
            l.r = ((rgb >> 16) & 255) / 255f; l.g = ((rgb >> 8) & 255) / 255f; l.b = (rgb & 255) / 255f;
            found.add(l);
        }
        found.sort((a, b) -> Double.compare(a.d2, b.d2));
        int max = Math.min(MAX, VConfig.dynamicLightMax);
        long t = System.currentTimeMillis();
        for (L l : found) {
            if (count >= max) break;
            int i = count * 4;
            // a gentle flicker for flames
            float flick = l.r > l.b * 1.5f ? 0.93f + 0.07f * (float) Math.sin(t * 0.017 + i * 1.7) * (float) Math.sin(t * 0.0071 + i) : 1f;
            POS[i] = (float) l.x; POS[i + 1] = (float) l.y; POS[i + 2] = (float) l.z;
            POS[i + 3] = l.level * 0.62f;                       // reach in blocks
            COL[i] = l.r; COL[i + 1] = l.g; COL[i + 2] = l.b;
            COL[i + 3] = l.level / 15f * flick * (float) VConfig.dynamicLightStrength;
            count++;
        }
    }

    /** {light level, color} an item gives off when held or dropped. */
    private static int[] of(ItemStack s) {
        if (s == null || s.isEmpty()) return new int[]{0, 0};
        Item item = s.getItem();
        int[] v = cache.get(item);
        if (v != null) return v;
        v = lookup(item);
        cache.put(item, v);
        return v;
    }

    @SuppressWarnings("deprecation")
    private static int[] lookup(Item item) {
        ResourceLocation id = item.getRegistryName();
        String name = id == null ? "" : id.toString();
        // the config list wins: "modid:item=level" or "modid:item=level:RRGGBB"
        for (String entry : VConfig.dynamicLightItems) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            String key = entry.substring(0, eq).trim();
            if (!VConfig.matches(key, name)) continue;
            String[] p = entry.substring(eq + 1).trim().split(":");
            try {
                int level = Integer.parseInt(p[0].trim());
                int rgb = p.length > 1 ? Integer.parseInt(p[1].trim(), 16) : colorFor(name);
                return new int[]{level, rgb};
            } catch (NumberFormatException ignored) {
            }
        }
        if (item instanceof ItemBlock) {
            Block b = ((ItemBlock) item).getBlock();
            int level = b.getDefaultState().getLightValue();
            if (level > 0) return new int[]{level, colorFor(name)};
        }
        if (item == Items.LAVA_BUCKET) return new int[]{15, 0xFF6A1E};
        if (item == Items.BLAZE_ROD) return new int[]{10, 0xFF9A3A};
        if (item == Items.BLAZE_POWDER) return new int[]{8, 0xFF9A3A};
        if (item == Items.GLOWSTONE_DUST) return new int[]{8, 0xFFD890};
        if (item == Items.FIRE_CHARGE) return new int[]{10, 0xFF7A2A};
        if (item == Items.MAGMA_CREAM) return new int[]{6, 0xFF7A2A};
        if (item == Items.NETHER_STAR) return new int[]{12, 0xDDE6FF};
        if (item == Items.PRISMARINE_CRYSTALS) return new int[]{6, 0x9FE6FF};
        return new int[]{0, 0};
    }

    private static int colorFor(String name) {
        String n = name.toLowerCase();
        if (n.contains("redstone")) return 0xFF3020;
        if (n.contains("sea_lantern") || n.contains("beacon") || n.contains("end_rod") || n.contains("prismarine")
                || n.contains("crystal") || n.contains("soul") || n.contains("ice") || n.contains("frost")) return 0xA8D4FF;
        if (n.contains("glowstone") || n.contains("lamp") || n.contains("lantern")) return 0xFFD9A0;
        if (n.contains("lava") || n.contains("magma") || n.contains("fire")) return 0xFF6A1E;
        return 0xFFB060;   // torches and the like
    }
}
