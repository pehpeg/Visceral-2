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
    /** per light: x, y, z (relative to the camera entity's feet), light level; then r, g, b, strength */
    static final float[] POS = new float[MAX * 4], COL = new float[MAX * 4];
    static int count;

    private static final class L {
        double x, y, z, d2;
        int level;
        float r, g, b;
    }

    private static final List<L> found = new ArrayList<>();
    private static final Map<Item, int[]> cache = new HashMap<>();   // item -> {level, rgb}
    private static final Map<Class<?>, int[]> entityCache = new HashMap<>();

    /** after a config change (the item list may differ) */
    static void clearCache() {
        cache.clear();
        entityCache.clear();
        other = null;
    }

    private static Boolean other;

    /** Another dynamic lights mod (AtomicStryker's and its forks): theirs already lights the world, ours steps aside. */
    static boolean otherModHandlesIt() {
        if (other == null) {
            other = false;
            for (net.minecraftforge.fml.common.ModContainer m : net.minecraftforge.fml.common.Loader.instance().getActiveModList()) {
                String id = m.getModId().toLowerCase();
                if (id.startsWith("dynamiclight") || id.equals("dynamic_lights") || id.equals("dynlights")) { other = true; break; }
            }
        }
        return other;
    }

    /** Modded light-giving creatures and projectiles, by config or by name. */
    private static int[] ofEntity(Entity e) {
        int[] v = entityCache.get(e.getClass());
        if (v != null) return v;
        ResourceLocation id = net.minecraft.entity.EntityList.getKey(e);
        String name = id == null ? e.getClass().getName().toLowerCase() : id.toString().toLowerCase();
        v = fromList(VConfig.dynamicLightEntities, name);
        if (v == null) {
            String n = name.contains(":") ? name.substring(name.indexOf(':') + 1) : name;
            // a creature only by its specific words: a "fire dragon" or "fire golem" isn't a lamp
            if (e instanceof EntityLivingBase && (n.contains("dragon") || !(n.contains("wisp") || n.contains("will_o") || n.contains("firefly")
                    || n.contains("phoenix") || n.contains("blaze") || n.contains("ember") || n.contains("magma") || n.contains("inferno")))) v = new int[]{0, 0};
            else v = byName(n, true);
        }
        entityCache.put(e.getClass(), v);
        return v;
    }

    /** "modid:name=level[:RRGGBB]" entries */
    private static int[] fromList(String[] list, String name) {
        for (String entry : list) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            if (!VConfig.matches(entry.substring(0, eq).trim().toLowerCase(), name)) continue;
            String[] p = entry.substring(eq + 1).trim().split(":");
            try {
                return new int[]{Integer.parseInt(p[0].trim()), p.length > 1 ? Integer.parseInt(p[1].trim(), 16) : colorFor(name)};
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    /** Guessed from the name, for mods that don't make their light items blocks: "ember_lantern", "fire_wisp"... */
    private static int[] byName(String n, boolean entity) {
        String[][] words = entity
                ? new String[][]{{"wisp", "9"}, {"will_o", "9"}, {"firefly", "5"}, {"phoenix", "13"}, {"inferno", "12"}, {"blaze", "10"},
                {"magma", "8"}, {"lava", "12"}, {"ember", "9"}, {"flame", "10"}, {"fire", "10"}, {"glow", "7"}, {"lantern", "12"}, {"soul", "7"}}
                : new String[][]{{"torch", "14"}, {"lantern", "14"}, {"lamp", "13"}, {"candle", "10"}, {"lava", "15"}, {"magma", "8"},
                {"blaze", "10"}, {"ember", "9"}, {"flame", "11"}, {"fire", "10"}, {"glowstone", "12"}, {"glow", "8"}, {"lumin", "10"},
                {"sunstone", "12"}, {"phoenix", "12"}, {"inferno", "11"}};
        for (String[] w : words) {
            if (!n.contains(w[0])) continue;
            if (!entity && (n.contains("resist") || n.contains("proof") || n.contains("protect") || n.contains("ward") || n.contains("firework"))) break;
            return new int[]{Integer.parseInt(w[1]), colorFor(n)};
        }
        return new int[]{0, 0};
    }

    static void collect(Minecraft mc, float pt, double fx, double fy, double fz) {
        count = 0;
        found.clear();
        if (!VConfig.dynamicLights || mc.world == null || otherModHandlesIt()) return;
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
            } else {
                int[] v = ofEntity(e);
                if (v[0] > 0) { level = v[0]; rgb = v[1]; }
                else if (e instanceof EntityFireball) { level = 13; rgb = 0xFF7A2A; }
                else if (e instanceof EntityArrow && e.isBurning()) { level = 9; rgb = 0xFF8A3A; }
            }
            if (e instanceof EntityLivingBase && level == 0) {
                int[] v = ofEntity(e);
                if (v[0] > 0) { level = v[0]; rgb = v[1]; }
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
            POS[i + 3] = Math.min(15f, l.level * (float) VConfig.dynamicLightStrength);   // light level, like a placed block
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
        int[] listed = fromList(VConfig.dynamicLightItems, name.toLowerCase());
        if (listed != null) return listed;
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
        // a modded item: by its name
        return byName(name.contains(":") ? name.substring(name.indexOf(':') + 1).toLowerCase() : name.toLowerCase(), false);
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
