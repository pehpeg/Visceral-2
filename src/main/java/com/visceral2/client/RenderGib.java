package com.visceral2.client;

import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.ResourceLocation;

/** Draws a loose part where its physics put it. */
public class RenderGib extends Render<EntityGib> {
    public RenderGib(RenderManager rm) {
        super(rm);
        shadowSize = 0f;
    }

    @Override
    public void doRender(EntityGib g, double x, double y, double z, float yaw, float pt) {
        double ex = g.lastTickPosX + (g.posX - g.lastTickPosX) * pt;
        double ey = g.lastTickPosY + (g.posY - g.lastTickPosY) * pt;
        double ez = g.lastTickPosZ + (g.posZ - g.lastTickPosZ) * pt;
        Draw.ragdoll(g.rd, pt, ex - x, ey - y, ez - z);
    }

    @Override
    protected ResourceLocation getEntityTexture(EntityGib e) {
        return null;
    }
}
