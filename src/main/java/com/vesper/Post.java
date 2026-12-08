package com.vesper;

import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.Entity;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

import java.nio.FloatBuffer;

/**
 * The effect chain. It runs on the finished world image just before the hand and the HUD are drawn, so it
 * doesn't matter which mod drew the world (vanilla, Relictium, Simplify): it only reads the color and depth.
 *
 * <pre>
 * scene color + depth  --copy-->  ao (reduced res)  --.
 *                                 bright -> blur x2 --+--> composite (AO, haze, bloom, shafts, grading) -> game image
 *                                 shafts (reduced)  --'
 * </pre>
 */
public final class Post {

    // ------------------------------------------------------------------ state

    private static boolean broken;          // something can't work on this machine: stay off
    public static String status = "starting";
    private static boolean loaded, warned;
    private static Shader ao, bright, blur, shafts, composite, bloomDown, bloomUp;
    private static Target scene, aoT, shaftT, shaftB;
    private static Target[] bloomDownT = new Target[0], bloomUpT = new Target[0];
    private static int builtW = -1, builtH = -1, builtDepthFmt = -1;
    private static VConfig.Quality builtQuality;
    public static int depthFormat;
    /** true: depth is blitted (fast); false: copied with glCopyTexSubImage2D (any format) */
    public static boolean blitDepth = true;
    private static boolean depthChecked;
    private static int errorFrames;
    public static final Gl.Timer TIMER = new Gl.Timer();
    public static int frames;
    /** 0 off, 1 ambient occlusion, 2 depth contours, 3 raw ambient occlusion (for the test and bug reports) */
    public static int debugView;

    private static final FloatBuffer BUF = BufferUtils.createFloatBuffer(16);
    static final float[] proj = new float[16], view = new float[16];
    private static final float[] invProj = new float[16], invView = new float[16];
    private static final float[] cloudProj = new float[16], invCloudProj = new float[16];
    private static final int[] savedTex = new int[7];

    static void reload() {
        if (!loaded) return;     // compiled on first use
        deleteShaders();
        loaded = false;
        if (broken && status.startsWith("shader")) broken = false;
    }

    // ------------------------------------------------------------------ the frame

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onWorldLast(RenderWorldLastEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!VConfig.enabled) { status = "off"; return; }
        if (broken) return;
        if (mc.gameSettings.anaglyph) { status = "off in 3D anaglyph mode"; return; }
        if (!net.minecraft.client.renderer.OpenGlHelper.isFramebufferEnabled()) { status = "off: turn on Use VBOs/FBOs (Video Settings > Framebuffers)"; return; }
        if (mc.world == null || mc.getRenderViewEntity() == null) return;
        if (Compat.simplifyWireframe()) { status = "paused (Simplify wireframe)"; return; }
        try {
            if (!setup(mc)) return;
            status = "on";
            frame(mc, e.getPartialTicks());
        } catch (Throwable t) {
            fail("error: " + t, t);
        }
    }

    private static boolean setup(Minecraft mc) {
        if (!loaded) {
            Gl.init();
            if (!Gl.ok) { fail("off: " + Gl.why, null); return false; }
            StringBuilder err = new StringBuilder();
            ao = Shader.load("ao", err);
            bright = Shader.load("bright", err);
            blur = Shader.load("blur", err);
            shafts = Shader.load("shafts", err);
            composite = Shader.load("composite", err);
            bloomDown = Shader.load("bloom_down", err);
            bloomUp = Shader.load("bloom_up", err);
            loaded = true;
            if (err.length() > 0) {
                deleteShaders();
                fail("shader error (see log)", null);
                Vesper.LOG.error("Vesper shaders failed to compile:\n{}", err);
                return false;
            }
        }
        Framebuffer main = mc.getFramebuffer();
        int w = main.framebufferWidth, h = main.framebufferHeight;
        if (w != builtW || h != builtH || VConfig.quality != builtQuality || scene == null) {
            int fmt = main.depthBuffer > 0 ? Gl.renderbufferFormat(main.depthBuffer) : Gl.DEPTH_COMPONENT24;
            if (fmt == 0 || fmt == GL11.GL_DEPTH_COMPONENT) fmt = Gl.DEPTH_COMPONENT24;
            build(w, h, blitDepth ? fmt : Gl.DEPTH_COMPONENT24);
            depthFormat = fmt;
            main.bindFramebuffer(false);
        }
        return scene != null;
    }

    private static void build(int w, int h, int depthFmt) {
        deleteTargets();
        VConfig.Quality q = VConfig.quality;
        float aoScale = q == VConfig.Quality.HIGH ? 1f : 0.5f;
        int shaftDiv = q == VConfig.Quality.HIGH ? 2 : 4;
        scene = new Target(w, h, true);
        if (!scene.addDepth(depthFmt)) {
            // a format the driver won't attach: plain 24-bit depth, copied instead of blitted
            scene.delete();
            scene = new Target(w, h, true);
            blitDepth = false;
            if (!scene.addDepth(Gl.DEPTH_COMPONENT24)) { fail("off: no depth texture on this driver", null); scene = null; return; }
        }
        aoT = new Target((int) (w * aoScale), (int) (h * aoScale), true);
        // the bloom chain: half size, then halved again per level (wider and softer the deeper it goes)
        int levels = q == VConfig.Quality.LOW ? 4 : q == VConfig.Quality.MEDIUM ? 5 : 6;
        bloomDownT = new Target[levels];
        bloomUpT = new Target[levels - 1];
        for (int i = 0; i < levels; i++) {
            bloomDownT[i] = new Target(w >> (i + 1), h >> (i + 1), true);
            if (i < levels - 1) bloomUpT[i] = new Target(w >> (i + 1), h >> (i + 1), true);
        }
        shaftT = new Target(w / shaftDiv, h / shaftDiv, true);
        shaftB = new Target(w / shaftDiv, h / shaftDiv, true);
        java.util.List<Target> all = new java.util.ArrayList<>(java.util.Arrays.asList(aoT, shaftT, shaftB));
        all.addAll(java.util.Arrays.asList(bloomDownT));
        all.addAll(java.util.Arrays.asList(bloomUpT));
        for (Target t : all) if (!t.complete()) { fail("off: framebuffer incomplete", null); deleteTargets(); return; }
        builtW = w; builtH = h; builtQuality = q; builtDepthFmt = depthFmt;
        status = "on";
    }

    private static void frame(Minecraft mc, float pt) {
        Framebuffer main = mc.getFramebuffer();
        int w = main.framebufferWidth, h = main.framebufferHeight;
        while (GL11.glGetError() != 0) { /* not ours */ }

        // the camera, as the world was drawn
        BUF.clear(); GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, BUF); BUF.get(proj);
        BUF.clear(); GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, BUF); BUF.get(view);
        if (!M.invert(proj, invProj) || !M.invert(view, invView)) return;
        // clouds are drawn with the far plane four times further out: the same camera, another depth range
        System.arraycopy(proj, 0, cloudProj, 0, 16);
        float near = proj[14] / (proj[10] - 1f), far = proj[14] / (proj[10] + 1f);
        float far4 = far * 4f;
        cloudProj[10] = -(far4 + near) / (far4 - near);
        cloudProj[14] = -2f * far4 * near / (far4 - near);
        if (!M.invert(cloudProj, invCloudProj)) System.arraycopy(invProj, 0, invCloudProj, 0, 16);
        BUF.clear(); GL11.glGetFloat(GL11.GL_FOG_COLOR, BUF);
        float fogR = BUF.get(0), fogG = BUF.get(1), fogB = BUF.get(2);

        Entity cam = mc.getRenderViewEntity();
        double camY = cam.lastTickPosY + (cam.posY - cam.lastTickPosY) * pt + cam.getEyeHeight();
        Material at = ActiveRenderInfo.getBlockStateAtEntityViewpoint(mc.world, cam, pt).getMaterial();
        boolean submerged = at.isLiquid();
        boolean surface = mc.world.provider.isSurfaceWorld();
        float rain = mc.world.getRainStrength(pt);

        // sun or moon
        double th = mc.world.getCelestialAngle(pt) * Math.PI * 2;
        float sx = (float) -Math.sin(th), sy = (float) Math.cos(th), sz = 0;
        float lr, lg, lb, li;
        if (sy > -0.06f) {
            float k = M.smooth(0f, 0.35f, sy);
            lr = 1.0f; lg = 0.55f + 0.38f * k; lb = 0.28f + 0.52f * k;
            li = M.smooth(-0.06f, 0.04f, sy);
        } else {
            sx = -sx; sy = -sy;
            lr = 0.45f; lg = 0.55f; lb = 0.8f;
            li = 0.35f * M.smooth(0.0f, 0.15f, sy);
        }
        li *= 1f - rain * 0.85f;
        if (!surface || submerged) li = 0;

        // the light's place on the screen
        float vx = view[0] * sx + view[4] * sy + view[8] * sz;
        float vy = view[1] * sx + view[5] * sy + view[9] * sz;
        float vz = view[2] * sx + view[6] * sy + view[10] * sz;
        float facing = M.clamp(-vz / (float) Math.sqrt(vx * vx + vy * vy + vz * vz + 1e-6f), 0, 1);
        float cx = proj[0] * vx * 100 + proj[4] * vy * 100 + proj[8] * vz * 100 + proj[12];
        float cy = proj[1] * vx * 100 + proj[5] * vy * 100 + proj[9] * vz * 100 + proj[13];
        float cw = proj[3] * vx * 100 + proj[7] * vy * 100 + proj[11] * vz * 100 + proj[15];
        float sunU = 0.5f, sunV = 0.5f;
        if (cw > 1e-4f) { sunU = cx / cw * 0.5f + 0.5f; sunV = cy / cw * 0.5f + 0.5f; }
        float shaftAmount = VConfig.lightShafts && cw > 1e-4f ? (float) VConfig.shaftStrength * li * facing * facing : 0;
        // fade out as the light leaves the screen
        float off = Math.max(Math.max(-sunU, sunU - 1), Math.max(-sunV, sunV - 1));
        shaftAmount *= 1f - M.smooth(0f, 0.6f, off);

        VConfig.Quality q = VConfig.quality;
        boolean doAo = VConfig.ambientOcclusion && VConfig.aoStrength > 0;
        boolean doBloom = VConfig.bloom && VConfig.bloomStrength > 0;
        boolean doIndirect = VConfig.indirectLight && VConfig.indirectStrength > 0;
        // the moving lights, from the camera entity's feet (where the world is drawn from)
        double fx = cam.lastTickPosX + (cam.posX - cam.lastTickPosX) * pt;
        double fy = cam.lastTickPosY + (cam.posY - cam.lastTickPosY) * pt;
        double fz = cam.lastTickPosZ + (cam.posZ - cam.lastTickPosZ) * pt;
        Lights.collect(mc, pt, fx, fy, fz);
        boolean doShafts = shaftAmount > 0.002f;

        // ---------------------------------------------------------- GL state we touch
        int prevFbo = GL11.glGetInteger(Gl.FRAMEBUFFER_BINDING);
        int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        for (int i = 0; i < savedTex.length; i++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
            savedTex[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        }
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_VIEWPORT_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_POLYGON_BIT);
        TIMER.begin();
        try {
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glColorMask(true, true, true, true);
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);

            // 0. the world's light levels around the camera (for held lights that match placed ones)
            boolean volume = VConfig.dynamicLights && Lights.count > 0;
            if (volume) {
                GL13.glActiveTexture(GL13.GL_TEXTURE5);
                LightVolume.update(mc.world, fx, fy, fz);
            }

            // 1. copy the world image and its depth
            Gl.bind(Gl.READ_FRAMEBUFFER, main.framebufferObject);
            Gl.bind(Gl.DRAW_FRAMEBUFFER, scene.fbo);
            if (blitDepth) {
                Gl.blit(w, h, GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
                if (!depthChecked) {
                    depthChecked = true;
                    if (GL11.glGetError() != 0) {
                        // the driver won't blit between these depth formats: copy instead from now on
                        Vesper.LOG.warn("Vesper: depth blit refused for {}, copying depth instead", Gl.name(depthFormat));
                        blitDepth = false;
                        builtW = -1;
                        return;
                    }
                }
            } else {
                Gl.blit(w, h, GL11.GL_COLOR_BUFFER_BIT);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, scene.depth);
                GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
            }
            float tx = 1f / w, ty = 1f / h;

            // 2. ambient occlusion and bounced light
            if (doAo || doIndirect) {
                target(aoT);
                ao.use();
                bind(0, scene.depth);
                bind(1, scene.color);
                ao.i("depthTex", 0);
                ao.i("sceneTex", 1);
                ao.mat("invProj", invProj);
                ao.f("projScale", proj[0], proj[5]);
                ao.f("radius", (float) VConfig.aoRadius);
                ao.i("samples", q == VConfig.Quality.LOW ? 6 : q == VConfig.Quality.MEDIUM ? 10 : 14);
                ao.f("texel", tx, ty);
                quad();
            }

            // 3. bloom: the bright parts, down a chain of ever smaller images and back up
            if (doBloom) {
                target(bloomDownT[0]);
                bright.use();
                bind(0, scene.color);
                bind(1, scene.depth);
                bright.i("sceneTex", 0);
                bright.i("depthTex", 1);
                bright.f("texel", tx, ty);
                bright.f("threshold", (float) VConfig.bloomThreshold);
                quad();
                bloomDown.use();
                bloomDown.i("tex", 0);
                for (int i = 1; i < bloomDownT.length; i++) {
                    target(bloomDownT[i]);
                    bind(0, bloomDownT[i - 1].color);
                    bloomDown.f("texel", 1f / bloomDownT[i - 1].w, 1f / bloomDownT[i - 1].h);
                    quad();
                }
                bloomUp.use();
                bloomUp.i("cur", 0);
                bloomUp.i("low", 1);
                for (int i = bloomUpT.length - 1; i >= 0; i--) {
                    Target low = i == bloomUpT.length - 1 ? bloomDownT[i + 1] : bloomUpT[i + 1];
                    target(bloomUpT[i]);
                    bind(0, bloomDownT[i].color);
                    bind(1, low.color);
                    bloomUp.f("lowTexel", 1f / low.w, 1f / low.h);
                    quad();
                }
            }

            // 4. light shafts
            if (doShafts) {
                target(shaftT);
                shafts.use();
                bind(0, scene.color);
                bind(1, scene.depth);
                shafts.i("sceneTex", 0);
                shafts.i("depthTex", 1);
                shafts.f("sun", sunU, sunV);
                shafts.i("steps", q == VConfig.Quality.LOW ? 24 : q == VConfig.Quality.MEDIUM ? 40 : 56);
                quad();
                // soften the rays so the steps never show as lines
                blur.use();
                blur.i("tex", 0);
                target(shaftB);
                bind(0, shaftT.color);
                blur.f("dir", 1.5f / shaftT.w, 0);
                quad();
                target(shaftT);
                bind(0, shaftB.color);
                blur.f("dir", 0, 1.5f / shaftT.h);
                quad();
            }

            // 5. everything together, back into the game's image
            Gl.bind(Gl.FRAMEBUFFER, main.framebufferObject);
            GL11.glViewport(0, 0, w, h);
            composite.use();
            bind(0, scene.color);
            bind(1, scene.depth);
            bind(2, aoT.color);
            bind(3, bloomUpT.length > 0 ? bloomUpT[0].color : bloomDownT[0].color);
            bind(4, shaftT.color);
            composite.i("sceneTex", 0);
            composite.i("depthTex", 1);
            composite.i("aoTex", 2);
            composite.i("bloomTex", 3);
            composite.i("shaftTex", 4);
            composite.mat("invProj", invProj);
            composite.mat("invView", invView);
            composite.mat("invCloudProj", invCloudProj);
            composite.f("cloudY", mc.world.provider.getCloudHeight());
            composite.f("texel", tx, ty);
            composite.f("aoTexel", 1f / aoT.w, 1f / aoT.h);
            float[] g = VConfig.grade();
            boolean grade = VConfig.colorGrading;
            if (!grade) g = VConfig.NEUTRAL;
            composite.f("useAo", doAo ? (float) VConfig.aoStrength : 0);
            if (!doAo && doIndirect) composite.f("useAo", 0.0001f);
            composite.f("bloomStrength", doBloom ? (float) VConfig.bloomStrength / bloomDownT.length * 1.6f : 0);
            composite.f("indirect", doIndirect ? (float) VConfig.indirectStrength : 0);
            composite.f("rim", VConfig.rimLight ? (float) VConfig.rimStrength : 0);
            composite.i("lightCount", Lights.count);
            composite.arr4("lightPos", Lights.POS, Lights.count);
            composite.arr4("lightCol", Lights.COL, Lights.count);
            int lightmap = lightmapTexture(mc);
            boolean exact = volume && LightVolume.ready() && lightmap != 0;
            if (exact) {
                bind(5, LightVolume.tex);
                bind(6, lightmap);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            }
            composite.i("volTex", 5);
            composite.i("lightmapTex", 6);
            composite.i("volReady", exact ? 1 : 0);
            composite.f("feetMod", (float) Math.floorMod((long) Math.floor(fx), LightVolume.N) + (float) (fx - Math.floor(fx)),
                    (float) Math.floorMod((long) Math.floor(fy), LightVolume.N) + (float) (fy - Math.floor(fy)),
                    (float) Math.floorMod((long) Math.floor(fz), LightVolume.N) + (float) (fz - Math.floor(fz)));
            composite.f("lightTint", VConfig.coloredDynamicLights ? 1f : 0f);
            composite.f("shaftStrength", doShafts ? shaftAmount : 0);
            composite.f("haze", VConfig.atmosphere && surface && !submerged ? (float) VConfig.hazeDensity * (1f + rain) * (1f + g[10]) : 0);
            composite.f("camY", (float) camY);
            composite.f("seaLevel", mc.world.getSeaLevel());
            composite.f("fogColor", fogR, fogG, fogB);
            composite.f("lightColor", lr, lg, lb);
            composite.f("lightDir", sx, sy, sz);
            composite.f("lightAmount", li);
            composite.f("grade", g[0], g[1], g[2], g[3]);
            composite.f("shadowTint", g[4], g[5], g[6]);
            composite.f("highlightTint", g[7], g[8], g[9]);
            composite.f("mist", g[10]);
            composite.f("greenMute", g[11]);
            composite.f("skyDark", g[12]);
            composite.f("vignette", grade ? (float) VConfig.vignette : 0);
            composite.f("grain", grade ? (float) VConfig.filmGrain * 0.06f : 0);
            composite.f("frame", frames % 1000);
            composite.i("debugView", debugView);
            quad();
        } finally {
            TIMER.end();
            GL11.glPopAttrib();
            for (int i = savedTex.length - 1; i >= 0; i--) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, savedTex[i]);
            }
            GL13.glActiveTexture(prevActive);
            GL20.glUseProgram(prevProgram);
            Gl.bind(Gl.FRAMEBUFFER, prevFbo);
        }
        frames++;
        int err = GL11.glGetError();
        if (err != 0) {
            if (++errorFrames > 30) fail("off: OpenGL error 0x" + Integer.toHexString(err), null);
            else if (errorFrames == 1) Vesper.LOG.warn("Vesper: OpenGL error 0x{} during the effects", Integer.toHexString(err));
        } else errorFrames = 0;
    }

    private static java.lang.reflect.Field lightmapField;

    /** Minecraft's lightmap (light level -> brightness and color, with gamma, night vision and torch flicker). */
    private static int lightmapTexture(Minecraft mc) {
        try {
            if (lightmapField == null) {
                lightmapField = net.minecraftforge.fml.relauncher.ReflectionHelper.findField(net.minecraft.client.renderer.EntityRenderer.class, "lightmapTexture", "field_78513_d");
            }
            net.minecraft.client.renderer.texture.DynamicTexture t = (net.minecraft.client.renderer.texture.DynamicTexture) lightmapField.get(mc.entityRenderer);
            return t == null ? 0 : t.getGlTextureId();
        } catch (Throwable e) {
            return 0;
        }
    }

    private static void target(Target t) {
        Gl.bind(Gl.FRAMEBUFFER, t.fbo);
        GL11.glViewport(0, 0, t.w, t.h);
    }

    private static void bind(int unit, int tex) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
    }

    private static void quad() {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(-1, -1);
        GL11.glVertex2f(1, -1);
        GL11.glVertex2f(1, 1);
        GL11.glVertex2f(-1, 1);
        GL11.glEnd();
    }

    // ------------------------------------------------------------------ trouble

    private static void fail(String why, Throwable t) {
        broken = true;
        status = why;
        if (t != null) Vesper.LOG.error("Vesper turned itself off", t);
        else Vesper.LOG.warn("Vesper turned itself off: {}", why);
        Minecraft mc = Minecraft.getMinecraft();
        if (!warned && mc.player != null) {
            warned = true;
            mc.player.sendMessage(new TextComponentString(TextFormatting.GOLD + "[Vesper] " + TextFormatting.RESET
                    + "shaders turned off: " + why + ". The game is unaffected."));
        }
    }

    private static void deleteShaders() {
        for (Shader s : new Shader[]{ao, bright, blur, shafts, composite, bloomDown, bloomUp}) if (s != null) s.delete();
        ao = bright = blur = shafts = composite = bloomDown = bloomUp = null;
    }

    private static void deleteTargets() {
        for (Target t : new Target[]{scene, aoT, shaftT, shaftB}) if (t != null) t.delete();
        LightVolume.reset();
        for (Target t : bloomDownT) if (t != null) t.delete();
        for (Target t : bloomUpT) if (t != null) t.delete();
        bloomDownT = new Target[0];
        bloomUpT = new Target[0];
        scene = aoT = shaftT = shaftB = null;
        builtW = -1;
    }

    // ------------------------------------------------------------------ F3

    @SubscribeEvent
    public static void onDebugText(RenderGameOverlayEvent.Text e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!mc.gameSettings.showDebugInfo || !VConfig.showTiming) return;
        StringBuilder b = new StringBuilder("Vesper: ").append(status);
        if (VConfig.enabled && !broken && "on".equals(status)) {
            b.append(", ").append(VConfig.quality);
            if (TIMER.avg >= 0) b.append(String.format(", %.2f ms/frame", TIMER.avg));
            if (VConfig.dynamicLights) b.append(Lights.otherModHandlesIt() ? ", moving lights left to the Dynamic Lights mod" : ", " + Lights.count + " moving lights");
        }
        e.getRight().add("");
        e.getRight().add(b.toString());
        if (scene != null) e.getRight().add("Vesper depth: " + Gl.name(depthFormat) + (blitDepth ? " (blit)" : " (copy)")
                + (Compat.relictiumLoaded() ? ", Relictium" : "") + (Compat.simplifyLoaded() ? ", Simplify" : ""));
    }
}
