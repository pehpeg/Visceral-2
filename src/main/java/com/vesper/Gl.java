package com.vesper;

import org.lwjgl.opengl.ARBFramebufferObject;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

/** Framebuffer calls through OpenGL 3.0 or, on older/legacy contexts (macOS), ARB_framebuffer_object. */
final class Gl {

    static final int FRAMEBUFFER = 0x8D40, READ_FRAMEBUFFER = 0x8CA8, DRAW_FRAMEBUFFER = 0x8CA9, RENDERBUFFER = 0x8D41;
    static final int COLOR_ATTACHMENT0 = 0x8CE0, DEPTH_ATTACHMENT = 0x8D00, DEPTH_STENCIL_ATTACHMENT = 0x821A;
    static final int FRAMEBUFFER_COMPLETE = 0x8CD5, RENDERBUFFER_INTERNAL_FORMAT = 0x8D44, FRAMEBUFFER_BINDING = 0x8CA6;
    static final int DEPTH24_STENCIL8 = 0x88F0, DEPTH_STENCIL = 0x84F9, UNSIGNED_INT_24_8 = 0x84FA;
    static final int DEPTH_COMPONENT24 = 0x81A6, DEPTH_COMPONENT32F = 0x8CAC, DEPTH32F_STENCIL8 = 0x8CAD;
    static final int TIME_ELAPSED = 0x88BF;

    static boolean core, ok, timer;
    static String why = "";

    static void init() {
        ContextCapabilities c = GLContext.getCapabilities();
        core = c.OpenGL30;
        ok = core || c.GL_ARB_framebuffer_object;
        timer = c.OpenGL33 || c.GL_ARB_timer_query;
        if (!ok) why = "this graphics driver has no framebuffer objects (OpenGL 3.0 / ARB_framebuffer_object)";
        if (!c.OpenGL20) { ok = false; why = "this graphics driver has no GLSL shaders (OpenGL 2.0)"; }
    }

    static int genFramebuffer() { return core ? GL30.glGenFramebuffers() : ARBFramebufferObject.glGenFramebuffers(); }

    static void deleteFramebuffer(int f) { if (core) GL30.glDeleteFramebuffers(f); else ARBFramebufferObject.glDeleteFramebuffers(f); }

    static void bind(int target, int f) { if (core) GL30.glBindFramebuffer(target, f); else ARBFramebufferObject.glBindFramebuffer(target, f); }

    static void texture(int attachment, int tex) {
        if (core) GL30.glFramebufferTexture2D(FRAMEBUFFER, attachment, GL11.GL_TEXTURE_2D, tex, 0);
        else ARBFramebufferObject.glFramebufferTexture2D(FRAMEBUFFER, attachment, GL11.GL_TEXTURE_2D, tex, 0);
    }

    static int status() { return core ? GL30.glCheckFramebufferStatus(FRAMEBUFFER) : ARBFramebufferObject.glCheckFramebufferStatus(FRAMEBUFFER); }

    static void blit(int w, int h, int mask) {
        if (core) GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, mask, GL11.GL_NEAREST);
        else ARBFramebufferObject.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, mask, GL11.GL_NEAREST);
    }

    static int renderbufferFormat(int rb) {
        if (core) {
            GL30.glBindRenderbuffer(RENDERBUFFER, rb);
            int f = GL30.glGetRenderbufferParameteri(RENDERBUFFER, RENDERBUFFER_INTERNAL_FORMAT);
            GL30.glBindRenderbuffer(RENDERBUFFER, 0);
            return f;
        }
        ARBFramebufferObject.glBindRenderbuffer(RENDERBUFFER, rb);
        int f = ARBFramebufferObject.glGetRenderbufferParameteri(RENDERBUFFER, RENDERBUFFER_INTERNAL_FORMAT);
        ARBFramebufferObject.glBindRenderbuffer(RENDERBUFFER, 0);
        return f;
    }

    static String name(int fmt) {
        switch (fmt) {
            case DEPTH24_STENCIL8: return "DEPTH24_STENCIL8";
            case DEPTH_COMPONENT24: return "DEPTH_COMPONENT24";
            case DEPTH_COMPONENT32F: return "DEPTH_COMPONENT32F";
            case DEPTH32F_STENCIL8: return "DEPTH32F_STENCIL8";
            case GL11.GL_DEPTH_COMPONENT: return "DEPTH_COMPONENT";
            default: return "0x" + Integer.toHexString(fmt);
        }
    }

    /** GPU time of the effects, read a frame late so it never waits on the GPU. */
    static final class Timer {
        private final int[] q = new int[3];
        private int frame;
        private boolean[] used = new boolean[3];
        double ms = -1, avg = -1;

        void begin() {
            if (!timer) return;
            int i = frame % 3;
            if (q[i] == 0) q[i] = GL15.glGenQueries();
            GL15.glBeginQuery(TIME_ELAPSED, q[i]);
        }

        void end() {
            if (!timer) return;
            int i = frame % 3;
            GL15.glEndQuery(TIME_ELAPSED);
            used[i] = true;
            frame++;
            int old = frame % 3;   // the oldest query, two frames back
            if (used[old] && GL15.glGetQueryObjecti(q[old], GL15.GL_QUERY_RESULT_AVAILABLE) == GL11.GL_TRUE) {
                ms = GL15.glGetQueryObjecti(q[old], GL15.GL_QUERY_RESULT) / 1e6;
                avg = avg < 0 ? ms : avg * 0.95 + ms * 0.05;
                used[old] = false;
            }
        }
    }
}
