package com.visceral2.client;

import com.visceral2.V2Config;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.world.World;

import java.util.Random;

/**
 * A loose part (a limb, a head) lying around. It lives only in each player's game, but as a real
 * entity in the world, so it's drawn, lit and culled like any other entity (and render optimizers
 * such as Simplify cull and simplify it too).
 */
public class EntityGib extends Entity {
    private static int nextId = -2_000_000;

    final Ragdoll rd;
    int age, life, bleed;
    boolean landed;

    EntityGib(World w, Ragdoll rd, int bleed) {
        super(w);
        this.rd = rd;
        this.bleed = bleed;
        this.life = V2Config.visuals.gibSeconds * 20;
        setSize(0.4f, 0.4f);
        noClip = true;
        place();
        prevPosX = lastTickPosX = posX; prevPosY = lastTickPosY = posY; prevPosZ = lastTickPosZ = posZ;
    }

    static EntityGib spawn(World w, Ragdoll rd, int bleed) {
        EntityGib g = new EntityGib(w, rd, bleed);
        if (w instanceof WorldClient) ((WorldClient) w).addEntityToWorld(nextId--, g);
        return g;
    }

    private void place() {
        double[] c = rd.centre();
        setPosition(c[0], c[1], c[2]);
        AxisAlignedBB bb = rd.bounds();
        if (bb != null) setEntityBoundingBox(bb);
    }

    @Override
    public void onUpdate() {
        prevPosX = lastTickPosX = posX; prevPosY = lastTickPosY = posY; prevPosZ = lastTickPosZ = posZ;
        age++;
        if (age > life || rd.bodies.isEmpty()) {
            setDead();
            return;
        }
        if (life - age < 40) {
            rd.tick(world, 0);
            rd.shift(0, -0.01, 0);
        } else {
            rd.tick(world, ClientGore.substeps(posX, posY, posZ));
        }
        Ragdoll.Body b = rd.bodies.get(0);
        Random r = rand;
        if (!landed && b.contact) {
            landed = true;
            Snd.land(world, b.x[0], b.x[1], b.x[2], rd.blood, r.nextInt());
            Blood.pool(world, b.x[0], b.x[1], b.x[2], 0.3f, rd.blood, getEntityId() * 7 + age, 10);
        }
        if (bleed > 0 && --bleed % 4 == 0 && b.keep != null) {
            double[] p = ClientGore.worldOf(b, ClientGore.cutPoint(b.part, b.keep));
            Blood.drip(null, p[0], p[1], p[2], rd.blood, r);
        }
        place();
    }

    @Override
    public void setDead() {
        super.setDead();
        rd.dispose();
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean canBePushed() {
        return false;
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        return getEntityBoundingBox();
    }

    @Override
    public boolean isInRangeToRenderDist(double d) {
        return d < 64 * 64;
    }

    @Override
    protected void entityInit() {
    }

    @Override
    protected void readEntityFromNBT(NBTTagCompound t) {
    }

    @Override
    protected void writeEntityToNBT(NBTTagCompound t) {
    }

    @Override
    public boolean writeToNBTOptional(NBTTagCompound t) {
        return false;
    }

    @Override
    public boolean shouldRenderInPass(int pass) {
        return pass == 0;
    }
}
