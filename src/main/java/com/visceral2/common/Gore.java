package com.visceral2.common;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Shared words for both sides: body parts, ways of coming apart, weapons, and the records sent between them. */
public final class Gore {
    private Gore() {}

    // body part roles
    public static final int HEAD = 0, CORE = 1, LIMB = 2, OTHER = 3;
    // ways a part comes apart
    public static final int CUT = 0, RIP = 1, CRUSH = 2;
    // what did it
    public static final int BLUNT = 0, SHARP = 1, CHOP = 2, PIERCE = 3, BLAST = 4, MAGIC = 5;

    /**
     * Where on a creature: which of its model's parts (group, -1 when only the rough region is known),
     * what that part is, which side and half of the body, and the point itself in the creature's own
     * frame (blocks; x to its left, y up from its feet, z forward).
     */
    public static class Target {
        public int group = -1, role = CORE, side = 0;
        public boolean upper = true;
        public float lx, ly, lz;

        public void write(ByteBuf b) {
            b.writeShort(group); b.writeByte(role); b.writeByte(side); b.writeBoolean(upper);
            b.writeFloat(lx); b.writeFloat(ly); b.writeFloat(lz);
        }

        public void read(ByteBuf b) {
            group = b.readShort(); role = b.readByte(); side = b.readByte(); upper = b.readBoolean();
            lx = b.readFloat(); ly = b.readFloat(); lz = b.readFloat();
        }

        public void copy(Target t) {
            group = t.group; role = t.role; side = t.side; upper = t.upper; lx = t.lx; ly = t.ly; lz = t.lz;
        }

        /** The key its damage adds up under: the exact part if known, else the region. */
        public String key() {
            if (group >= 0) return "g" + group;
            if (role == LIMB) return "l" + side + (upper ? "u" : "d");
            return "r" + role;
        }
    }

    /** A part that came off (or was crushed): where, how, how far along the limb (0 at its joint), and a seed so every player sees the same bits fly. */
    public static class Sever extends Target {
        public int mode = RIP;
        public float frac = 0.1f;
        public int seed;

        @Override
        public void write(ByteBuf b) {
            super.write(b);
            b.writeByte(mode); b.writeFloat(frac); b.writeInt(seed);
        }

        @Override
        public void read(ByteBuf b) {
            super.read(b);
            mode = b.readByte(); frac = b.readFloat(); seed = b.readInt();
        }

        public NBTTagCompound toNbt() {
            NBTTagCompound t = new NBTTagCompound();
            t.setShort("g", (short) group); t.setByte("r", (byte) role); t.setByte("s", (byte) side); t.setBoolean("u", upper);
            t.setFloat("x", lx); t.setFloat("y", ly); t.setFloat("z", lz);
            t.setByte("m", (byte) mode); t.setFloat("f", frac); t.setInteger("seed", seed);
            return t;
        }

        public static Sever fromNbt(NBTTagCompound t) {
            Sever s = new Sever();
            s.group = t.getShort("g"); s.role = t.getByte("r"); s.side = t.getByte("s"); s.upper = t.getBoolean("u");
            s.lx = t.getFloat("x"); s.ly = t.getFloat("y"); s.lz = t.getFloat("z");
            s.mode = t.getByte("m"); s.frac = t.getFloat("f"); s.seed = t.getInteger("seed");
            return s;
        }
    }

    // ------------------------------------------------------------------ frames

    /** A world point in a creature's own frame (x to its left, y up from its feet, z forward), turned by its body's yaw. */
    public static float[] toLocal(double px, double py, double pz, double ex, double ey, double ez, float yawDeg) {
        float r = yawDeg * 0.017453292f;
        float fx = -MathHelper.sin(r), fz = MathHelper.cos(r);      // forward
        float lxv = MathHelper.cos(r), lzv = MathHelper.sin(r);      // its left
        double dx = px - ex, dz = pz - ez;
        return new float[]{(float) (dx * lxv + dz * lzv), (float) (py - ey), (float) (dx * fx + dz * fz)};
    }

    public static Vec3d toWorld(float lx, float ly, float lz, double ex, double ey, double ez, float yawDeg) {
        float r = yawDeg * 0.017453292f;
        float fx = -MathHelper.sin(r), fz = MathHelper.cos(r);
        float lxv = MathHelper.cos(r), lzv = MathHelper.sin(r);
        return new Vec3d(ex + lx * lxv + lz * fx, ey + ly, ez + lx * lzv + lz * fz);
    }

    /**
     * The rough region of a point on a creature, from its shape alone (the server can't see models):
     * upright creatures have a head on top, arms out to the sides and legs below; long ones a head in
     * front and legs underneath.
     */
    public static void guessRegion(Target t, float width, float height) {
        float yf = t.ly / Math.max(0.1f, height);
        float half = Math.max(0.05f, width * 0.5f);
        boolean upright = height > width * 1.25f;
        t.group = -1;
        t.side = t.lx >= 0 ? 1 : -1;
        if (upright) {
            if (yf > 0.76f) { t.role = HEAD; t.side = 0; }
            else if (yf < 0.4f) { t.role = LIMB; t.upper = false; }
            else if (Math.abs(t.lx) > half * 0.55f) { t.role = LIMB; t.upper = true; }
            else { t.role = CORE; t.side = 0; }
        } else {
            if (t.lz > half * 0.55f && yf > 0.45f) { t.role = HEAD; t.side = 0; }
            else if (yf < 0.38f) { t.role = LIMB; t.upper = t.lz > 0; }
            else { t.role = CORE; t.side = 0; }
        }
    }

    /** "modid:name" of an entity, or null. */
    public static String id(Entity e) {
        ResourceLocation rl = EntityList.getKey(e);
        return rl == null ? null : rl.toString();
    }

    /** Ice and Fire dragons and anything else meant to keep its own body (to be harvested its own way). */
    public static boolean keepsOwnBody(Entity e) {
        if (com.visceral2.V2Config.matches(com.visceral2.V2Config.gameplay.keepOwnBody, id(e))) return true;
        for (Class<?> c = e.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().equals("com.github.alexthe666.iceandfire.entity.EntityDragonBase")) return true;
        }
        return false;
    }

    public static int hash(int a, int b) {
        int h = a * 0x9E3779B1 ^ (b + 0x7F4A7C15) * 0x85EBCA6B;
        h ^= h >>> 15; h *= 0x2C1B3C6D; h ^= h >>> 12;
        return h;
    }
}
