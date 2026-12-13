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
 * The camera. Everything is a spring or a smoothed value stepped every frame (in small substeps), so it moves the
 * same at any frame rate and never snaps:
 * - steps: vanilla's bobbing rhythm with rounded curves, a gentle side-to-side sway of the head with each stride and
 *   a soft heel-strike dip on every footstep, easing in and out as you start and stop walking;
 * - strafe tilt: a lean toward the side you're moving;
 * - mouse sway: the view trails the mouse very slightly and settles, and leans into fast turns;
 * - landing: the view dips and nods on landing, more for longer falls, and springs back;
 * - hits: a punch in the direction you were knocked (tilt, nod and a short shake) plus a quick FOV kick.
 * The tilt, sway and impacts only apply in first person.
 */
public final class Cam {

    private Cam() {
    }

    /** test switch: everything off without touching the config */
    public static boolean forceOff;

    private static long last = System.nanoTime();

    // steps
    private static float bobAmp, bobPitch, lastStep;
    private static final Spring heel = new Spring(18f, 0.6f);
    // leans and sways (degrees)
    // critically damped or more: they glide into place and never overshoot
    private static final Spring strafe = new Spring(9f, 1.0f);
    private static final Spring turnRoll = new Spring(9f, 1.1f);
    private static final Spring lagYaw = new Spring(11f, 1.1f);
    private static final Spring lagPitch = new Spring(11f, 1.1f);
    /** the mouse's turn speed, smoothed (raw per-frame speed is jittery) */
    private static float yawRateS, pitchRateS;
    private static float lastYaw, lastPitch;
    private static boolean haveLook;
    // landing (blocks, degrees)
    private static final Spring dip = new Spring(12f, 0.5f);
    private static final Spring nod = new Spring(10f, 0.5f);
    // hits (degrees, blocks, FOV)
    private static final Spring hitPitch = new Spring(13f, 0.38f);
    private static final Spring hitRoll = new Spring(12f, 0.38f);
    private static final Spring hitYaw = new Spring(12f, 0.45f);
    private static final Spring hitDrop = new Spring(14f, 0.45f);
    private static final Spring fov = new Spring(10f, 0.55f);
    private static float shake, shakeT, seed;
    private static final float SHAKE_LEN = 0.45f;
    private static final Random RNG = new Random();

    // per tick
    private static float maxFall;
    private static boolean wasOnGround = true;
    private static int lastHurt, pendingHit;
    private static double lastMx, lastMz;

    static boolean on() {
        return SConfig.enabled && !forceOff;
    }

    /** a damped spring toward 0 (or a target), stepped in substeps */
    static final class Spring {
        final float w, z;
        float x, v;

        Spring(float w, float z) {
            this.w = w;
            this.z = z;
        }

        void step(float target, float h) {
            v += (-(w * w) * (x - target) - 2 * z * w * v) * h;
            x += v * h;
        }

        void kick(float dv) {
            v += dv;
        }
    }

    // ------------------------------------------------------------------ steps (in place of EntityRenderer.applyBobbing)

    /**
     * Firm Grip draws the hand itself and cancels the game's view bobbing on it by applying the exact opposite of
     * vanilla's bob. So with Firm Grip installed, the hand pass gets vanilla's bob (which Firm Grip then removes) and
     * no FOV kick; Sway only moves the world camera.
     */
    private static Boolean firmGrip;
    /** between the end of the world and the hand being drawn (the hand pass) */
    private static boolean handPass;

    static boolean leaveHand() {
        if (firmGrip == null) firmGrip = net.minecraftforge.fml.common.Loader.isModLoaded("firmgrip");
        return firmGrip && handPass;
    }

    @SubscribeEvent
    public static void onWorldLast(net.minecraftforge.client.event.RenderWorldLastEvent e) {
        handPass = true;
    }

    /** Called first thing in EntityRenderer.applyBobbing (world and hand). True when Sway did the bobbing. */
    public static boolean bob(float pt) {
        if (!on()) return false;
        boolean hand = handPass;
        if (hand) {
            // the hand's bobbing is the last one of a frame pass; the next call is the world camera again
            handPass = false;
            if (firmGrip == null) firmGrip = net.minecraftforge.fml.common.Loader.isModLoaded("firmgrip");
            if (firmGrip) return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        Entity v = mc.getRenderViewEntity();
        if (!(v instanceof EntityPlayer)) return false;
        EntityPlayer p = (EntityPlayer) v;
        float t = stepPhase(p, pt);
        float a = bobAmp * (float) SConfig.bobbing;
        float s = MathHelper.sin(t), c = MathHelper.cos(t), c2 = MathHelper.cos(t - 0.2f);
        // vanilla: x = sin*a/2, y = -|cos|*a, roll = sin*a*3, pitch = |cos(t-0.2)|*a*5. |cos| has a sharp corner at the
        // top of every step; cos^2 has the same rhythm and range, rounded. Plus the heel strike of each footstep.
        GlStateManager.translate(s * a * 0.5f, -(c * c) * a - heel.x, 0);
        GlStateManager.rotate(s * a * 3f, 0, 0, 1);
        GlStateManager.rotate((c2 * c2) * a * 4.5f + heel.x * 15f, 1, 0, 0);
        GlStateManager.rotate(bobPitch * (float) Math.min(1, SConfig.bobbing), 1, 0, 0);
        return true;
    }

    private static float stepPhase(EntityPlayer p, float pt) {
        float walked = p.distanceWalkedModified - p.prevDistanceWalkedModified;
        return -(p.distanceWalkedModified + walked * pt) * (float) Math.PI;
    }

    // ------------------------------------------------------------------ once per frame

    @SubscribeEvent
    public static void onRender(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.START) return;
        handPass = false;
        long now = System.nanoTime();
        float d = Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.isGamePaused()) d = 0;
        Entity v = mc.getRenderViewEntity();
        if (!(v instanceof EntityPlayer) || mc.world == null) {
            haveLook = false;
            return;
        }
        EntityPlayer p = (EntityPlayer) v;
        float pt = e.renderTickTime;

        // step amplitude eases toward vanilla's: in over 1/7 s, out over 1/4 s
        float target = p.prevCameraYaw + (p.cameraYaw - p.prevCameraYaw) * pt;
        bobAmp += (target - bobAmp) * (1 - (float) Math.exp(-d * (target > bobAmp ? 7f : 4f)));
        float pitchT = p.prevCameraPitch + (p.cameraPitch - p.prevCameraPitch) * pt;
        bobPitch += (pitchT - bobPitch) * (1 - (float) Math.exp(-d * 6));
        // a footstep lands every half stride (where the bounce bottoms out): a soft heel strike
        float phase = stepPhase(p, pt) / (float) Math.PI + 0.5f;
        float stepNo = (float) Math.floor(phase);
        if (stepNo != lastStep && bobAmp > 0.01f && on()) heel.kick(bobAmp * 6f * (float) SConfig.bobbing);
        lastStep = stepNo;

        // strafe: sideways speed (blocks/tick) -> lean, about 2 degrees walking
        float yawR = (p.prevRotationYaw + (p.rotationYaw - p.prevRotationYaw) * pt) * (float) Math.PI / 180f;
        double vx = p.posX - p.lastTickPosX, vz = p.posZ - p.lastTickPosZ;
        float side = (float) (vx * -MathHelper.cos(yawR) + vz * -MathHelper.sin(yawR));
        float strafeT = clamp(side * 9f, 3.5f) * (float) SConfig.strafeTilt * (p.onGround ? 1f : 0.5f);
        if (p.isRiding() || p.capabilities.isFlying || p.isElytraFlying()) strafeT *= 0.3f;

        // mouse: how fast the view turns (degrees per second)
        float yawRate = 0, pitchRate = 0;
        if (haveLook && d > 0) {
            yawRate = MathHelper.wrapDegrees(p.rotationYaw - lastYaw) / d;
            pitchRate = (p.rotationPitch - lastPitch) / d;
        }
        lastYaw = p.rotationYaw;
        lastPitch = p.rotationPitch;
        haveLook = true;
        float sm = 1 - (float) Math.exp(-d * 30f);
        yawRateS += (yawRate - yawRateS) * sm;
        pitchRateS += (pitchRate - pitchRateS) * sm;
        float m = (float) SConfig.turnSway;
        float rollT = clamp(yawRateS * 0.006f, 4f) * m;          // lean into the turn
        float lagYT = clamp(-yawRateS * 0.0045f, 2.5f) * m;      // trail the mouse a little, then glide back
        float lagPT = clamp(-pitchRateS * 0.0035f, 2f) * m;

        int steps = Math.max(1, (int) Math.ceil(d / 0.004f));
        float h = d / steps;
        for (int i = 0; i < steps; i++) {
            heel.step(0, h);
            strafe.step(strafeT, h);
            turnRoll.step(rollT, h);
            lagYaw.step(lagYT, h);
            lagPitch.step(lagPT, h);
            dip.step(0, h);
            nod.step(0, h);
            hitPitch.step(0, h);
            hitRoll.step(0, h);
            hitYaw.step(0, h);
            hitDrop.step(0, h);
            fov.step(0, h);
        }
        if (shakeT > 0) shakeT = Math.max(0, shakeT - d);
    }

    // ------------------------------------------------------------------ once per tick: landings and hits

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
            if (f > 1.2f && !p.isInWater() && !p.capabilities.isFlying && on()) {
                float s = (float) Math.sqrt(Math.min(f, 20f)) * (float) SConfig.landing;
                dip.kick(-1.0f * s);   // blocks/s down
                nod.kick(28f * s);     // degrees/s nose down
            }
        }
        if (p.onGround) maxFall = 0;
        wasOnGround = p.onGround;

        // a hit: wait up to three ticks for the knockback, to see which way it came from
        double dmx = p.motionX - lastMx, dmz = p.motionZ - lastMz;
        lastMx = p.motionX;
        lastMz = p.motionZ;
        if (p.hurtTime > lastHurt && p.hurtTime >= p.maxHurtTime - 1 && on()) pendingHit = 3;
        lastHurt = p.hurtTime;
        if (pendingHit > 0) {
            pendingHit--;
            double k = Math.sqrt(dmx * dmx + dmz * dmz);
            if (k > 0.08) hit(p, dmx / k, dmz / k);
            else if (pendingHit == 0) hit(p, 0, 0);
        }
    }

    /** the camera takes the blow: pushed the way the knockback goes (dx, dz: world direction, or 0 if unknown) */
    private static void hit(EntityPlayer p, double dx, double dz) {
        pendingHit = 0;
        float s = (float) SConfig.damageShake;
        float yaw = p.rotationYaw * (float) Math.PI / 180f;
        // in view terms: how much of the push is backward and how much to the right
        float back = (float) -(dx * -MathHelper.sin(yaw) + dz * MathHelper.cos(yaw));
        float right = (float) (dx * -MathHelper.cos(yaw) + dz * -MathHelper.sin(yaw));
        if (dx == 0 && dz == 0) back = 1;
        hitPitch.kick(-(70f + 60f * Math.max(0, back)) * s);      // the head snaps up and back
        hitRoll.kick(right * 110f * s + (RNG.nextFloat() - 0.5f) * 30f * s);
        hitYaw.kick(right * 40f * s);
        hitDrop.kick(-0.6f * s);
        fov.kick(60f * s);
        shake = 1.3f * s;
        shakeT = SHAKE_LEN;
        seed = RNG.nextFloat() * 6.28f;
    }

    // ------------------------------------------------------------------ the view

    @SubscribeEvent
    public static void onCamera(EntityViewRenderEvent.CameraSetup e) {
        if (!on()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.gameSettings.thirdPersonView != 0 || !(e.getEntity() instanceof EntityPlayer)) return;
        float roll = strafe.x + turnRoll.x + hitRoll.x;
        float pitch = nod.x + hitPitch.x + lagPitch.x;
        float yaw = hitYaw.x + lagYaw.x;
        if (shakeT > 0) {
            // a smooth wobble (three unrelated frequencies), fading out
            float k = shakeT / SHAKE_LEN, ph = SHAKE_LEN - shakeT;
            k *= k;
            roll += MathHelper.sin(ph * 41f + seed) * shake * k;
            pitch += MathHelper.sin(ph * 33f + seed * 1.7f) * shake * k * 0.8f;
            yaw += MathHelper.sin(ph * 27f + seed * 2.3f) * shake * k * 0.5f;
        }
        e.setRoll(e.getRoll() + roll);
        e.setPitch(e.getPitch() + pitch);
        e.setYaw(e.getYaw() + yaw);
        // landing dip and the hit's drop: the view moves down (in view space, before the camera turns)
        float down = -(dip.x + hitDrop.x);
        if (down != 0) GlStateManager.translate(0, down, 0);
    }

    @SubscribeEvent
    public static void onFov(EntityViewRenderEvent.FOVModifier e) {
        if (!on() || fov.x == 0 || leaveHand()) return;
        e.setFOV(e.getFOV() + fov.x);
    }

    private static float clamp(float v, float m) {
        return v > m ? m : v < -m ? -m : v;
    }
}
