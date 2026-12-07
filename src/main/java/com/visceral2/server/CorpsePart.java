package com.visceral2.server;

import net.minecraft.entity.Entity;
import net.minecraft.entity.MultiPartEntityPart;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;

/**
 * The hit box of one part of a body (a limb, the head, the torso). You aim at it, hit it and use it;
 * nothing collides with it, so it never pushes you or traps you.
 */
public class CorpsePart extends MultiPartEntityPart {
    public final EntityCorpse body;
    public final int slot;
    /** Set by the player's game when it has a ragdoll part to put this on. */
    public boolean active;

    public CorpsePart(EntityCorpse body, int slot) {
        super(body, "part" + slot, 0.3f, 0.3f);
        this.body = body;
        this.slot = slot;
        this.active = slot == 0;
    }

    @Override
    public boolean canBeCollidedWith() {
        return active && !body.isDead;
    }

    @Override
    public boolean canBePushed() {
        return false;
    }

    @Override
    public AxisAlignedBB getCollisionBoundingBox() {
        return null;
    }

    @Override
    public AxisAlignedBB getCollisionBox(Entity e) {
        return null;
    }

    @Override
    public void applyEntityCollision(Entity e) {
    }

    @Override
    public boolean processInitialInteract(EntityPlayer p, EnumHand hand) {
        return body.processInitialInteract(p, hand);
    }

    @Override
    public boolean isEntityEqual(Entity e) {
        return this == e || body == e;
    }

    /** Placed on a ragdoll part (player's game only). */
    public void place(AxisAlignedBB box) {
        posX = prevPosX = lastTickPosX = (box.minX + box.maxX) / 2;
        posY = prevPosY = lastTickPosY = box.minY;
        posZ = prevPosZ = lastTickPosZ = (box.minZ + box.maxZ) / 2;
        setEntityBoundingBox(box);
        active = true;
    }
}
