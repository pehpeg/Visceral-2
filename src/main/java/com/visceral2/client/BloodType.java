package com.visceral2.client;

import com.visceral2.V2Config;
import com.visceral2.common.Gore;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.EnumCreatureAttribute;
import net.minecraft.entity.boss.EntityDragon;
import net.minecraft.entity.boss.EntityWither;
import net.minecraft.entity.monster.AbstractSkeleton;
import net.minecraft.entity.monster.EntityBlaze;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.entity.monster.EntityEndermite;
import net.minecraft.entity.monster.EntityGhast;
import net.minecraft.entity.monster.EntityGolem;
import net.minecraft.entity.monster.EntityMagmaCube;
import net.minecraft.entity.monster.EntityShulker;
import net.minecraft.entity.monster.EntitySlime;
import net.minecraft.entity.monster.EntitySnowman;
import net.minecraft.entity.monster.EntityVex;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.entity.passive.EntitySquid;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** What a creature is full of: the colours of its blood and insides, whether it stains, what it sounds like. */
enum BloodType {
    RED(0x8a0a0a, 0x5c0505, 0x4a1a12, true, "flesh", 0xb3262a, 0x6e0d10, 0xe8dcc0),
    DARK(0x4d0f0a, 0x2e0805, 0x2a1a10, true, "flesh", 0x6b2a20, 0x3a1410, 0xc8c0a0),
    GREEN(0x4f8a1a, 0x2f5a0c, 0x34401a, true, "slime", 0x6ea832, 0x3a6a14, 0xd8e0b0),
    PURPLE(0x6a1a8a, 0x3a0a55, 0x2a1a35, true, "flesh", 0x8a3ab0, 0x4a1a6a, 0xe0d0f0),
    BLUE(0x1a3a8a, 0x0a2055, 0x1a2035, true, "flesh", 0x3a5ab0, 0x1a306a, 0xd0e0f0),
    BONE(0xe8e2cc, 0xb8b09a, 0x9a9280, false, "bone", 0xd8d0b8, 0xa8a090, 0xf4f0e4),
    METAL(0xd8d8d8, 0x8a8a8a, 0x5a5a5a, false, "metal", 0xb0b0b0, 0x707070, 0xe8e8e8),
    EMBER(0xffaa22, 0xdd5500, 0x3a2a20, false, "ember", 0xffc040, 0xc05010, 0xfff0a0),
    ECTO(0xf0f0ff, 0xc0c8e0, 0xa0a8c0, false, "ecto", 0xe0e8ff, 0xa0a8c8, 0xffffff),
    SLIME(0x7ac24a, 0x4f8f2a, 0x3f6a25, true, "slime", 0x8ad25a, 0x5a9a3a, 0xc8f0b0);

    final int fresh, deep, dried;
    final boolean stains;
    final String sound;
    final int meatLight, meatDark, bone;

    BloodType(int fresh, int deep, int dried, boolean stains, String sound, int meatLight, int meatDark, int bone) {
        this.fresh = fresh; this.deep = deep; this.dried = dried; this.stains = stains; this.sound = sound;
        this.meatLight = meatLight; this.meatDark = meatDark; this.bone = bone;
    }

    boolean glows() {
        return this == EMBER || this == ECTO;
    }

    boolean liquid() {
        return stains;
    }

    private static final Map<Class<?>, BloodType> CACHE = new HashMap<>();
    private static String[] cachedFor;

    static BloodType of(Entity e) {
        if (cachedFor != V2Config.visuals.bloodTypes) { CACHE.clear(); cachedFor = V2Config.visuals.bloodTypes; }
        BloodType t = CACHE.get(e.getClass());
        if (t != null) return t;
        t = guess(e);
        CACHE.put(e.getClass(), t);
        return t;
    }

    private static BloodType guess(Entity e) {
        String id = Gore.id(e);
        for (String line : V2Config.visuals.bloodTypes) {
            int eq = line == null ? -1 : line.indexOf('=');
            if (eq <= 0) continue;
            if (V2Config.matches(new String[]{line.substring(0, eq)}, id)) {
                try {
                    return valueOf(line.substring(eq + 1).trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        if (e instanceof AbstractSkeleton || e instanceof EntityWither) return BONE;
        if (e instanceof EntityBlaze || e instanceof EntityMagmaCube) return EMBER;
        if (e instanceof EntitySlime) return SLIME;
        if (e instanceof EntityGolem && !(e instanceof EntitySnowman) && !(e instanceof EntityShulker)) return METAL;
        if (e instanceof EntitySnowman) return ECTO;
        if (e instanceof EntityGhast || e instanceof EntityVex) return ECTO;
        if (e instanceof EntityEnderman || e instanceof EntityEndermite || e instanceof EntityShulker || e instanceof EntityDragon) return PURPLE;
        if (e instanceof EntityCreeper) return GREEN;
        if (e instanceof EntitySquid) return BLUE;
        if (e instanceof EntityZombie) return DARK;
        String n = id == null ? "" : id.toLowerCase(Locale.ROOT);
        if (n.contains("skeleton") || n.contains("bone")) return BONE;
        if (n.contains("golem") || n.contains("robot") || n.contains("mech") || n.contains("automaton") || n.contains("construct")) return METAL;
        if (n.contains("ghost") || n.contains("wraith") || n.contains("spirit") || n.contains("phantom") || n.contains("specter") || n.contains("wisp")) return ECTO;
        if (n.contains("slime") || n.contains("ooze") || n.contains("jelly")) return SLIME;
        if (n.contains("blaze") || n.contains("fire_elemental") || n.contains("magma") || n.contains("ember")) return EMBER;
        if (n.contains("ender")) return PURPLE;
        if (e instanceof EntityLivingBase) {
            EnumCreatureAttribute a = ((EntityLivingBase) e).getCreatureAttribute();
            if (a == EnumCreatureAttribute.ARTHROPOD) return GREEN;
            if (a == EnumCreatureAttribute.UNDEAD) return DARK;
        }
        return RED;
    }
}
