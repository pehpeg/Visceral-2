package com.visceral2.client;

import com.visceral2.V2Config;
import com.visceral2.common.Gore;
import com.visceral2.common.Sounds;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.world.World;

import java.util.Random;

/** Plays the gore sounds for what happened, picked for what the creature is made of. Every player hears them, since every player's game gets the same news. */
final class Snd {
    private Snd() {}

    static void play(World w, double x, double y, double z, String name, float vol, float pitch) {
        SoundEvent s = Sounds.get(name);
        float v = vol * (float) V2Config.visuals.soundVolume;
        if (s == null || v <= 0) return;
        w.playSound(x, y, z, s, SoundCategory.NEUTRAL, v, pitch, false);
    }

    private static float pitch(Random r, float base) {
        return base * (0.92f + r.nextFloat() * 0.16f);
    }

    static void hit(World w, double x, double y, double z, BloodType t, int weapon, boolean crit, float strength, boolean body, int seed) {
        Random r = new Random(seed * 13L + 1);
        String fam = t.sound;
        if (fam.equals("flesh")) {
            if (body) play(w, x, y, z, "flesh.thud", 0.9f, pitch(r, 1f));
            else if (weapon == Gore.SHARP || weapon == Gore.CHOP) play(w, x, y, z, "flesh.cut", 0.8f + Math.min(0.3f, strength * 0.1f), pitch(r, 1f));
            else play(w, x, y, z, strength > 1.4f ? "flesh.heavy" : "flesh.hit", 0.8f + Math.min(0.3f, strength * 0.1f), pitch(r, 1f));
            if (crit) play(w, x, y, z, "flesh.crit", 1.0f, pitch(r, 1f));
        } else if (fam.equals("bone")) {
            play(w, x, y, z, crit ? "bone.shatter" : "bone.crack", 0.85f, pitch(r, 1f));
        } else {
            play(w, x, y, z, fam + ".hit", 0.85f, pitch(r, 1f));
            if (crit) play(w, x, y, z, "flesh.crit", 0.5f, pitch(r, 1.15f));
        }
    }

    static void sever(World w, double x, double y, double z, BloodType t, int mode, boolean harvest, int seed) {
        Random r = new Random(seed * 17L + 5);
        String fam = t.sound;
        if (harvest) {
            play(w, x, y, z, "flesh.tear", 1f, pitch(r, 0.9f));
            play(w, x, y, z, "flesh.gush", 0.7f, pitch(r, 1f));
            return;
        }
        if (!fam.equals("flesh") && !fam.equals("slime")) {
            play(w, x, y, z, fam.equals("bone") ? "bone.shatter" : fam + ".burst", 1f, pitch(r, 1f));
            return;
        }
        if (mode == Gore.CUT) {
            play(w, x, y, z, "flesh.slice", 1f, pitch(r, 1f));
        } else if (mode == Gore.RIP) {
            play(w, x, y, z, "flesh.tear", 1f, pitch(r, 1f));
        } else {
            play(w, x, y, z, fam.equals("slime") ? "slime.burst" : "flesh.burst", 1f, pitch(r, 1f));
        }
    }

    static void land(World w, double x, double y, double z, BloodType t, int seed) {
        Random r = new Random(seed);
        String fam = t.sound;
        play(w, x, y, z, fam.equals("flesh") ? "flesh.splat" : fam.equals("bone") ? "bone.clatter" : fam.equals("metal") ? "metal.land" : fam.equals("slime") ? "slime.land" : "flesh.splat", 0.55f, pitch(r, 1f));
    }

    static void bodyFall(World w, double x, double y, double z, BloodType t, int seed) {
        Random r = new Random(seed);
        String fam = t.sound;
        play(w, x, y, z, fam.equals("bone") ? "bone.clatter" : fam.equals("metal") ? "metal.land" : "body.fall", 0.9f, pitch(r, 1f));
    }
}
