package com.visceral2.client;

import com.visceral2.server.EntityCorpse;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.ResourceLocation;

/** Draws a body: its ragdoll (or, for creatures whose model can't be taken apart, the whole creature as one falling piece). */
public class RenderCorpse extends Render<EntityCorpse> {
    public RenderCorpse(RenderManager rm) {
        super(rm);
        shadowSize = 0f;
    }

    @Override
    public void doRender(EntityCorpse c, double x, double y, double z, float yaw, float pt) {
        ClientGore.BodyState bs = ClientGore.BODIES.get(c.getEntityId());
        if (bs == null || bs.rd == null) return;
        double ex = c.lastTickPosX + (c.posX - c.lastTickPosX) * pt;
        double ey = c.lastTickPosY + (c.posY - c.lastTickPosY) * pt;
        double ez = c.lastTickPosZ + (c.posZ - c.lastTickPosZ) * pt;
        Draw.ragdoll(bs.rd, pt, ex - x, ey - y, ez - z);
    }

    @Override
    protected ResourceLocation getEntityTexture(EntityCorpse e) {
        return null;
    }
}
