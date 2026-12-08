package com.vesper;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;

/**
 * The world's own light levels around the camera, as a texture the shader can read: block light, sky light and
 * whether the block is solid, for a 32-block cube. With it a held torch is lit exactly like a placed one: the
 * shader works out the level the torch would give each surface (one less per block, less again through walls)
 * and looks both levels up in Minecraft's own lightmap.
 *
 * The cube wraps around (world position modulo 32), so it never has to be moved: a few slices are refreshed
 * every frame and the whole cube every eight frames.
 */
final class LightVolume {

    static final int N = 32;
    private static final int SLICES_PER_FRAME = 4;

    static int tex;
    private static int next, filled;
    private static final ByteBuffer BUF = BufferUtils.createByteBuffer(N * N * 4);
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();

    static boolean ready() {
        return tex != 0 && filled >= N;
    }

    /** Called with the texture unit already chosen; leaves the volume bound there. */
    static void update(World w, double fx, double fy, double fz) {
        if (tex == 0) {
            tex = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, N, N * N, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            filled = 0;
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        int bx = (int) Math.floor(fx) - N / 2, by = (int) Math.floor(fy) - N / 2, bz = (int) Math.floor(fz) - N / 2;
        for (int k = 0; k < SLICES_PER_FRAME; k++) {
            int zm = next;
            next = (next + 1) % N;
            int z = bz + Math.floorMod(zm - bz, N);
            BUF.clear();
            for (int ym = 0; ym < N; ym++) {
                int y = by + Math.floorMod(ym - by, N);
                for (int xm = 0; xm < N; xm++) {
                    int x = bx + Math.floorMod(xm - bx, N);
                    int block, sky, solid;
                    if (y < 0) { block = 0; sky = 0; solid = 1; }
                    else if (y > 255) { block = 0; sky = 15; solid = 0; }
                    else {
                        POS.setPos(x, y, z);
                        IBlockState st = w.getBlockState(POS);
                        block = w.getLightFor(EnumSkyBlock.BLOCK, POS);
                        sky = w.provider.hasSkyLight() ? w.getLightFor(EnumSkyBlock.SKY, POS) : 0;
                        solid = st.isOpaqueCube() ? 1 : 0;
                    }
                    BUF.put((byte) (block * 17)).put((byte) (sky * 17)).put((byte) (solid * 255)).put((byte) 255);
                }
            }
            BUF.flip();
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, zm * N, N, N, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, BUF);
            if (filled < N) filled++;
        }
    }

    static void reset() {
        if (tex != 0) GL11.glDeleteTextures(tex);
        tex = 0;
        filled = 0;
        next = 0;
    }
}
