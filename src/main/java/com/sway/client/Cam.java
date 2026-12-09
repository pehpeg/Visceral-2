package com.sway.client;

import com.sway.SConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Random;

/**
 * The camera. Everything is a small spring or a smoothed value updated once per frame, so it moves at any frame
 * rate and never snaps:
 * - bobbing: vanilla's step rhythm, but with rounded curves (vanilla's bounce has a sharp corner at the top of every
 *   step) and an amplitude that eases in and out when you start and stop walking;
 * - strafe tilt: a slight lean toward the side you're moving;
 * - turn sway: a lean into fast turns that lags a little behind, like on a bike;
 * - landing: the view dips and nods on landing, more for longer falls, and springs back;
 * - damage: a short jolt and shake when hurt, on top of vanilla's hurt tilt.
 * Only the first-person view changes (the tilt and impacts aren't applied in third person).
 */
public final class Cam {

    private Cam() {
    }

    /** test switch: everything off without touching the config */
    public static boolean forceOff;

    private static long last = System.nanoTime();
    private static float dt;

    // bobbing
    private static float bobAmp, bobPitch;
    // leans (degrees) and their speeds
    private static float strafe, strafeV, turn, turnV;
    private static float lastYaw;
    private static boolean haveYaw;
    // landing: dip (blocks) and nod (degrees)
    private static float dip, dipV, nod, nodV;
    // damage: jolt (degrees) and shake
    private static float jolt, joltV, shake, shakeT, seed;
    private static final Random RNG = new Random();

    // fall tracking (per tick)
    private static float maxFall;
    private static boolean wasOnGround = true;
    private static int lastHurt;

    static boolean on() {
        return SConfig.enabled && !forceOff;
    }

    // ------------------------------------------------------------------ bobbing (from EntityRenderer.applyBobbing)

    /** Called first thing in EntityRenderer.applyBobbing. Returns true when Sway did the bobbing (vanilla's is skipped). */
    public static boolean bob(float pt) {
        if (!on()) return false;
        Minecraft mc = Minecraft.getMinecraft();
        Entity v = mc.getRenderViewEntity();
        if (!(v instanceof EntityPlayer)) return false;
        EntityPlayer p = (EntityPlayer) v;
        float walked = p.distanceWalkedModified - p.prevDistanceWalkedModified;
        float t = -(p.distanceWalkedModified + walked * pt) * (float) Math.PI;
        float a = bobAmp * (float) SConfig.bobbing;
        float s = MathHelper.sin(t), c = MathHelper.cos(t), c2 = MathHelper.cos(t - 0.2f);
        // vanilla: x = sin*a/2, y = -|cos|*a, roll = sin*a*3, pitch = |cos(t-0.2)|*a*5; |cos| has a sharp corner at
        // the top of each step, cos^2 has the same rhythm and range without it
        GlStateManager.translate(s * a * 0.5f, -(c * c) * a, 0);
        GlStateManager.rotate(s * a * 2.4f, 0, 0, 1);
        GlStateManager.rotate((c2 * c2) * a * 4f, 1, 0, 0);
        GlStateManager.rotate(bobPitch * (float) Math.min(1, SConfig.bobbing), 1, 0, 0);
        return true;
    }

    // ------------------------------------------------------------------ once per frame: springs

    @SubscribeEvent
    public static void onRender(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.START) return;
        long now = System.nanoTime();
        float d = Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.isGamePaused()) d = 0;
        dt = d;
        Entity v = mc.getRenderViewEntity();
        if (!(v instanceof EntityPlayer) || mc.world == null) {
            haveYaw = false;
            return;
        }
        EntityPlayer p = (EntityPlayer) v;
        float pt = e.renderTickTime;

        // bobbing amplitude eases toward vanilla's (in 1/7 s when starting, 1/5 s when stopping)
        float target = p.prevCameraYaw + (p.cameraYaw - p.prevCameraYaw) * pt;
        float rate = target > bobAmp ? 7f : 5f;
        bobAmp += (target - bobAmp) * (1 - (float) Math.exp(-d * rate));
        float pitchT = p.prevCameraPitch + (p.cameraPitch - p.prevCameraPitch) * pt;
        bobPitch += (pitchT - bobPitch) * (1 - (float) Math.exp(-d * 6));

        // strafe: sideways speed (blocks/tick) -> lean, about 1.5 degrees walking
        float yawR = (p.prevRotationYaw + (p.rotationYaw - p.prevRotationYaw) * pt) * (float) Math.PI / 180f;
        double vx = p.posX - p.lastTickPosX, vz = p.posZ - p.lastTickPosZ;
        float side = (float) (vx * -MathHelper.cos(yawR) + vz * -MathHelper.sin(yawR));
        float strafeT = clamp(side * 7f, 3f) * (float) SConfig.strafeTilt * (p.onGround ? 1f : 0.5f);
        if (p.isRiding() || p.capabilities.isFlying || p.isElytraFlying()) strafeT *= 0.3f;

        // turning: degrees per second -> lean into it, up to 2.5 degrees
        float yaw = p.rotationYaw;
        float rateT = 0;
        if (haveYaw && d > 0) rateT = MathHelper.wrapDegrees(yaw - lastYaw) / d;
        lastYaw = yaw;
        haveYaw = true;
        float turnT = clamp(rateT * 0.0035f, 2.5f) * (float) SConfig.turnSway;

        int steps = 4;
        float h = d / steps;
        for (int i = 0; i < steps; i++) {
            // strafe: quick and smooth (critically damped); turn: slower, with a little overshoot (sway)
            float[] r = spring(strafe, strafeV, strafeT, 11f, 1f, h);
            strafe = r[0];
            strafeV = r[1];
            r = spring(turn, turnV, turnT, 6.5f, 0.55f, h);
            turn = r[0];
            turnV = r[1];
            r = spring(dip, dipV, 0, 13f, 0.5f, h);
            dip = r[0];
            dipV = r[1];
            r = spring(nod, nodV, 0, 11f, 0.55f, h);
            nod = r[0];
            nodV = r[1];
            r = spring(jolt, joltV, 0, 16f, 0.45f, h);
            jolt = r[0];
            joltV = r[1];
        }
        if (shakeT > 0) {
            shakeT = Math.max(0, shakeT - d);
        }
    }

    private static float[] spring(float x, float v, float target, float w, float zeta, float h) {
        v += (-(w * w) * (x - target) - 2 * zeta * w * v) * h;
        x += v * h;
        return new float[]{x, v};
    }

    // ------------------------------------------------------------------ once per tick: landings and hurts

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer p = mc.player;
        if (p == null || mc.world == null) {
            wasOnGround = true;
            maxFall = 0;
            return;
        }
        if (!p.onGround) {
            maxFall = Math.max(maxFall, p.fallDistance);
        } else if (!wasOnGround) {
            float f = maxFall;
            maxFall = 0;
            if (f > 1.2f && !p.isInWater() && !p.capabilities.isFlying && on()) {
                float s = (float) Math.sqrt(Math.min(f, 20f)) * (float) SConfig.landing;
                dipV -= 0.8f * s;    // blocks/s downward
                nodV += 20f * s;     // degrees/s, nose down
            }
        }
        if (p.onGround) maxFall = 0;
        wasOnGround = p.onGround;

        if (p.hurtTime > lastHurt && p.hurtTime >= p.maxHurtTime - 1 && on()) {
            float s = (float) SConfig.damageShake;
            joltV -= 45f * s;        // the head snaps up a little
            shake = 0.7f * s;
            shakeT = 0.3f;
            seed = RNG.nextFloat() * 6.28f;
        }
        lastHurt = p.hurtTime;
    }

    // ------------------------------------------------------------------ the view

    @SubscribeEvent
    public static void onCamera(EntityViewRenderEvent.CameraSetup e) {
        if (!on()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.gameSettings.thirdPersonView != 0 || !(e.getEntity() instanceof EntityPlayer)) return;
        float roll = strafe + turn;
        float pitch = nod + jolt;
        if (shakeT > 0) {
            // a smooth wobble (two unrelated frequencies), fading out
            float k = shakeT / 0.3f, ph = (0.3f - shakeT);
            roll += MathHelper.sin(ph * 47f + seed) * shake * k;
            pitch += MathHelper.sin(ph * 39f + seed * 1.7f) * shake * k * 0.7f;
        }
        e.setRoll(e.getRoll() + roll);
        e.setPitch(e.getPitch() + pitch);
        // landing dip: the view moves down (a translation in view space, before the camera turns)
        if (dip != 0) GlStateManager.translate(0, -dip, 0);
    }

    private static float clamp(float v, float m) {
        return v > m ? m : v < -m ? -m : v;
    }
}
