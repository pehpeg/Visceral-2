package com.flinch.common;

/** What kind of blow it was: each feels different (how hard it shoves, twists, how much of the body it moves). */
public enum Weapon {
    FIST(1.0f, 0.7f, 0.8f, 0.9f),
    LIGHT(0.8f, 0.4f, 0.9f, 0.6f),
    SWORD(1.1f, 0.5f, 1.2f, 1.0f),
    HEAVY(1.7f, 1.6f, 0.6f, 1.6f),
    BLUNT(1.3f, 1.1f, 0.7f, 1.2f),
    ARROW(0.8f, 0.25f, 0.3f, 0.4f),
    BLAST(1.5f, 1.8f, 0.4f, 2.0f),
    OTHER(0.9f, 0.6f, 0.6f, 0.8f);

    /** shove of the struck part, how much of the body it moves, twist, lean */
    public final float shove, body, twist, lean;

    Weapon(float shove, float body, float twist, float lean) {
        this.shove = shove;
        this.body = body;
        this.twist = twist;
        this.lean = lean;
    }

    public static Weapon of(int i) {
        Weapon[] v = values();
        return i >= 0 && i < v.length ? v[i] : OTHER;
    }
}
