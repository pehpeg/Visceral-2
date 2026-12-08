package com.vesper;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.nio.ByteBuffer;

/** A framebuffer with one color texture (and, for the scene copy, a depth texture). */
final class Target {

    final int w, h;
    final int fbo, color;
    int depth;

    Target(int w, int h, boolean linear) {
        this.w = Math.max(1, w);
        this.h = Math.max(1, h);
        color = tex(linear);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, this.w, this.h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        fbo = Gl.genFramebuffer();
        Gl.bind(Gl.FRAMEBUFFER, fbo);
        Gl.texture(Gl.COLOR_ATTACHMENT0, color);
    }

    /** Adds a depth texture in the given format (the same as the game's depth buffer, so it can be blitted). */
    boolean addDepth(int format) {
        depth = tex(false);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, 0x884C /* COMPARE_MODE */, GL11.GL_NONE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, 0x884B /* DEPTH_TEXTURE_MODE */, GL11.GL_LUMINANCE);
        boolean stencil = format == Gl.DEPTH24_STENCIL8 || format == Gl.DEPTH32F_STENCIL8;
        int type = format == Gl.DEPTH24_STENCIL8 ? Gl.UNSIGNED_INT_24_8
                : format == Gl.DEPTH32F_STENCIL8 ? 0x8DAD /* FLOAT_32_UNSIGNED_INT_24_8_REV */
                : format == Gl.DEPTH_COMPONENT32F ? GL11.GL_FLOAT : GL11.GL_UNSIGNED_INT;
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, format, w, h, 0, stencil ? Gl.DEPTH_STENCIL : GL11.GL_DEPTH_COMPONENT, type, (ByteBuffer) null);
        Gl.bind(Gl.FRAMEBUFFER, fbo);
        Gl.texture(stencil ? Gl.DEPTH_STENCIL_ATTACHMENT : Gl.DEPTH_ATTACHMENT, depth);
        return Gl.status() == Gl.FRAMEBUFFER_COMPLETE;
    }

    boolean complete() {
        Gl.bind(Gl.FRAMEBUFFER, fbo);
        return Gl.status() == Gl.FRAMEBUFFER_COMPLETE;
    }

    private static int tex(boolean linear) {
        int t = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, t);
        int f = linear ? GL11.GL_LINEAR : GL11.GL_NEAREST;
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, f);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, f);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        return t;
    }

    void delete() {
        Gl.deleteFramebuffer(fbo);
        GL11.glDeleteTextures(color);
        if (depth != 0) GL11.glDeleteTextures(depth);
    }
}
