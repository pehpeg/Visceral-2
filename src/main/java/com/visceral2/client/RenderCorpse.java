package com.visceral2.client;

import com.visceral2.server.EntityCorpse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.ResourceLocation;

/** Draws a body: its ragdoll, or for creatures whose model can't be taken apart, the creature lying on its side. */
public class RenderCorpse extends Render<EntityCorpse> {
    public RenderCorpse(RenderManager rm) {
        super(rm);
        shadowSize = 0f;
    }

    @Override
    public void doRender(EntityCorpse c, double x, double y, double z, float yaw, float pt) {
        ClientGore.BodyState bs = ClientGore.BODIES.get(c.getEntityId());
        if (bs == null) return;
        double ex = c.lastTickPosX + (c.posX - c.lastTickPosX) * pt;
        double ey = c.lastTickPosY + (c.posY - c.lastTickPosY) * pt;
        double ez = c.lastTickPosZ + (c.posZ - c.lastTickPosZ) * pt;
        try {
            if (bs.rd != null) {
                Draw.ragdoll(bs.rd, pt, ex - x, ey - y, ez - z);
            } else if (bs.fallback != null) {
                int left = c.maxAge - c.age;
                double sink = left < 40 ? (40 - left - pt) * 0.015 : 0;
                GlStateManager.pushMatrix();
                GlStateManager.translate(x, y - sink, z);
                GlStateManager.rotate(-c.bodyYaw, 0, 1, 0);
                GlStateManager.translate(bs.fallback.height * 0.3, 0, 0);
                GlStateManager.rotate(90f, 0, 0, 1);
                GlStateManager.rotate(c.bodyYaw, 0, 1, 0);
                bs.fallback.setPosition(ex, ey, ez);
                Minecraft.getMinecraft().getRenderManager().renderEntity(bs.fallback, 0, 0, 0, c.bodyYaw, pt, false);
                GlStateManager.popMatrix();
            }
        } catch (Throwable t) {
            // a body that can't be drawn this frame
        }
    }

    @Override
    protected ResourceLocation getEntityTexture(EntityCorpse e) {
        return null;
    }
}
