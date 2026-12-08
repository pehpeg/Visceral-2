package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;
import org.apache.commons.io.IOUtils;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** One fullscreen pass: the shared vertex shader and a fragment shader from assets/vesper/shaders. */
final class Shader {

    final String name;
    final int program;
    private final Map<String, Integer> loc = new HashMap<>();
    private static final FloatBuffer MAT = BufferUtils.createFloatBuffer(16);

    private Shader(String name, int program) {
        this.name = name;
        this.program = program;
    }

    static Shader load(String name, StringBuilder errors) {
        int vs = 0, fs = 0;
        try {
            vs = compile(GL20.GL_VERTEX_SHADER, read("post.vsh"), "post.vsh", errors);
            fs = compile(GL20.GL_FRAGMENT_SHADER, read(name + ".fsh"), name + ".fsh", errors);
            if (vs == 0 || fs == 0) return null;
            int p = GL20.glCreateProgram();
            GL20.glAttachShader(p, vs);
            GL20.glAttachShader(p, fs);
            GL20.glLinkProgram(p);
            if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
                errors.append(name).append(" (link): ").append(GL20.glGetProgramInfoLog(p, 4096)).append('\n');
                GL20.glDeleteProgram(p);
                return null;
            }
            return new Shader(name, p);
        } catch (Exception e) {
            errors.append(name).append(": ").append(e).append('\n');
            return null;
        } finally {
            if (vs != 0) GL20.glDeleteShader(vs);
            if (fs != 0) GL20.glDeleteShader(fs);
        }
    }

    private static String read(String file) throws Exception {
        try (InputStream in = Minecraft.getMinecraft().getResourceManager()
                .getResource(new ResourceLocation(Vesper.MODID, "shaders/" + file)).getInputStream()) {
            return IOUtils.toString(in, StandardCharsets.UTF_8);
        }
    }

    private static int compile(int type, String src, String file, StringBuilder errors) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
            errors.append(file).append(": ").append(GL20.glGetShaderInfoLog(s, 4096)).append('\n');
            GL20.glDeleteShader(s);
            return 0;
        }
        return s;
    }

    void use() { GL20.glUseProgram(program); }

    void delete() { GL20.glDeleteProgram(program); }

    private int u(String n) {
        Integer l = loc.get(n);
        if (l == null) { l = GL20.glGetUniformLocation(program, n); loc.put(n, l); }
        return l;
    }

    void i(String n, int v) { int l = u(n); if (l >= 0) GL20.glUniform1i(l, v); }

    void f(String n, float v) { int l = u(n); if (l >= 0) GL20.glUniform1f(l, v); }

    void f(String n, float a, float b) { int l = u(n); if (l >= 0) GL20.glUniform2f(l, a, b); }

    void f(String n, float a, float b, float c) { int l = u(n); if (l >= 0) GL20.glUniform3f(l, a, b, c); }

    void f(String n, float a, float b, float c, float d) { int l = u(n); if (l >= 0) GL20.glUniform4f(l, a, b, c, d); }

    void arr4(String n, float[] v, int count) {
        int l = u(n);
        if (l < 0 || count <= 0) return;
        FloatBuffer b = BufferUtils.createFloatBuffer(count * 4);
        b.put(v, 0, count * 4);
        b.flip();
        GL20.glUniform4(l, b);
    }

    void mat(String n, float[] m) {
        int l = u(n);
        if (l < 0) return;
        MAT.clear();
        MAT.put(m);
        MAT.flip();
        GL20.glUniformMatrix4(l, false, MAT);
    }
}
