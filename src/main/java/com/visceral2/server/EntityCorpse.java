package com.visceral2.server;

import com.visceral2.V2Config;
import com.visceral2.Visceral2;
import com.visceral2.common.Gore;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.registry.IEntityAdditionalSpawnData;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * A dead creature's body. The server keeps it: where it lies, what's been cut off it, the loot in it,
 * how long it has left. Each player's game draws it as a ragdoll built from the creature's own model,
 * kept on this spot. Players walk straight through it but can hit it (it gets knocked about and cut
 * up) and right-click it to harvest its loot.
 */
public class EntityCorpse extends Entity implements IEntityAdditionalSpawnData, net.minecraft.entity.IEntityMultiPart {
    private static final DataParameter<Boolean> HARVESTED = EntityDataManager.createKey(EntityCorpse.class, DataSerializers.BOOLEAN);

    public String sourceId = "";
    public NBTTagCompound sourceNbt = new NBTTagCompound();
    public int sourceNet = -1;
    public float bodyYaw, srcW = 0.6f, srcH = 1.8f, maxHealth = 20f;
    public final List<Gore.Sever> severs = new ArrayList<>();
    public final List<ItemStack> loot = new ArrayList<>();
    public int age, maxAge = 1800;
    /** The killing blow, in the body's own frame: where it hit, which way, how hard. */
    public float hitLx, hitLy, hitLz, hitDx, hitDy, hitDz, hitStrength;
    private NBTTagCompound damage = new NBTTagCompound();

    /** One hit box per body part (placed on each ragdoll part by the players' games). */
    public static final int PARTS = 16;
    public final CorpsePart[] parts = new CorpsePart[PARTS];

    public EntityCorpse(World w) {
        super(w);
        setSize(0.8f, 0.4f);
        noClip = false;
        // made right after the body, so their ids follow its id on both sides
        for (int i = 0; i < PARTS; i++) parts[i] = new CorpsePart(this, i);
    }

    @Override
    public Entity[] getParts() {
        return parts;
    }

    @Override
    public World getWorld() {
        return world;
    }

    private long lastHitTick = -1;
    private String lastHitType = "";

    @Override
    public boolean attackEntityFromPart(net.minecraft.entity.MultiPartEntityPart part, DamageSource src, float amount) {
        // an explosion (or a sweep) reaches every part's box: the body takes it once
        long now = world.getTotalWorldTime();
        if (now == lastHitTick && src.getDamageType().equals(lastHitType) && src.getImmediateSource() == null) return false;
        if (now == lastHitTick && src.getDamageType().equals(lastHitType) && src.isExplosion()) return false;
        lastHitTick = now;
        lastHitType = src.getDamageType();
        return attackEntityFrom(src, amount);
    }

    /** The parts' ids follow the body's on both sides (the server's are made that way; the player's game is put right). */
    public void fixPartIds() {
        for (int i = 0; i < PARTS; i++) if (parts[i].getEntityId() != getEntityId() + 1 + i) parts[i].setEntityId(getEntityId() + 1 + i);
    }

    @Override
    protected void entityInit() {
        dataManager.register(HARVESTED, false);
    }

    public boolean harvested() {
        return dataManager.get(HARVESTED);
    }

    public void setHarvested() {
        dataManager.set(HARVESTED, true);
    }

    // ------------------------------------------------------------------ made from a dying creature

    static EntityCorpse of(EntityLivingBase d, ServerGore.LastHit lh, List<Gore.Sever> sev) {
        String id = Gore.id(d);
        if (id == null) return null;
        EntityCorpse c = new EntityCorpse(d.world);
        c.sourceId = id;
        c.sourceNet = d.getEntityId();
        c.bodyYaw = d.renderYawOffset;
        c.srcW = d.width;
        c.srcH = d.height;
        c.maxHealth = d.getMaxHealth();
        c.severs.addAll(sev);
        c.maxAge = V2Config.gameplay.bodySeconds * 20;
        try {
            NBTTagCompound t = new NBTTagCompound();
            d.writeToNBT(t);
            // what a body needs to look like the creature, not everything about it
            for (String k : new String[]{"Attributes", "ActiveEffects", "Brain", "Inventory", "Offers", "Leash", "Passengers", "ForgeCaps", "Pos", "Motion", "UUIDMost", "UUIDLeast"})
                t.removeTag(k);
            if (t.toString().length() < 24000) c.sourceNbt = t;
        } catch (Throwable ignored) {
            // a creature that can't be saved: the body is drawn from a plain one of its kind
        }
        c.sizeFor();
        c.setLocationAndAngles(d.posX, d.posY, d.posZ, d.renderYawOffset, 0f);
        c.motionX = d.motionX;
        c.motionY = Math.max(0, d.motionY);
        c.motionZ = d.motionZ;
        if (lh != null && d.world.getTotalWorldTime() - lh.tick < 10) {
            float[] l = Gore.toLocal(lh.point.x, lh.point.y, lh.point.z, d.posX, d.posY, d.posZ, c.bodyYaw);
            c.hitLx = l[0]; c.hitLy = l[1]; c.hitLz = l[2];
            c.hitDx = (float) lh.dir.x; c.hitDy = (float) lh.dir.y; c.hitDz = (float) lh.dir.z;
            c.hitStrength = lh.strength;
            c.motionX += lh.dir.x * 0.25 * lh.strength;
            c.motionZ += lh.dir.z * 0.25 * lh.strength;
        }
        return c;
    }

    /** About the size of the creature lying down. */
    private void sizeFor() {
        float w = MathHelper.clamp(Math.max(srcW, srcH * 0.75f), 0.3f, 5f);
        float h = MathHelper.clamp(Math.min(srcH, Math.max(srcW * 0.6f, 0.3f)), 0.2f, 3f);
        setSize(w, h);
    }

    // ------------------------------------------------------------------ how many there are

    private static final List<WeakReference<EntityCorpse>> ALL = new ArrayList<>();

    static void limit(World w) {
        ALL.removeIf(r -> r.get() == null || r.get().isDead);
        while (ALL.size() >= V2Config.gameplay.maxBodies) {
            EntityCorpse old = ALL.remove(0).get();
            if (old != null) old.goAway();
        }
    }

    static void track(EntityCorpse c) {
        ALL.add(new WeakReference<>(c));
    }

    public void goAway() {
        if (!world.isRemote && V2Config.gameplay.dropLootWhenBodyGoes) {
            for (ItemStack st : loot) world.spawnEntity(new EntityItem(world, posX, posY + 0.3, posZ, st.copy()));
        }
        loot.clear();
        setDead();
    }

    // ------------------------------------------------------------------ cut up

    boolean hasSever(Gore.Target t) {
        for (Gore.Sever s : severs) {
            if (s.key().equals(t.key())) return true;
            if (t.role == Gore.CORE && s.role == Gore.CORE && s.group < 0) return t.group < 0;
        }
        return false;
    }

    void addSever(Gore.Sever s) {
        severs.add(s);
    }

    float addDamage(String key, float amount) {
        float v = damage.getFloat(key) + amount;
        damage.setFloat(key, v);
        return v;
    }

    // ------------------------------------------------------------------ living as a body

    @Override
    public void onUpdate() {
        super.onUpdate();
        prevPosX = posX; prevPosY = posY; prevPosZ = posZ;
        age++;
        if (!world.isRemote && age >= maxAge) {
            goAway();
            return;
        }
        if (!hasNoGravity()) motionY -= 0.06;
        if (isInWater()) {
            motionY += 0.075;
            motionX *= 0.85; motionZ *= 0.85; motionY *= 0.85;
        }
        double m2 = motionX * motionX + motionZ * motionZ;
        if (m2 > 1.0) { double k = 1.0 / Math.sqrt(m2); motionX *= k; motionZ *= k; }
        if (motionY > 0.8) motionY = 0.8;
        move(MoverType.SELF, motionX, motionY, motionZ);
        if (!world.isRemote) {
            for (CorpsePart p : parts) {
                p.onUpdate();
                p.setLocationAndAngles(posX, posY + 0.3, posZ, 0, 0);
            }
        }
        float fr = onGround ? 0.55f : 0.97f;
        motionX *= fr;
        motionZ *= fr;
        motionY *= 0.98;
        if (onGround && motionY < 0) motionY = 0;
        if (Math.abs(motionX) < 0.003) motionX = 0;
        if (Math.abs(motionZ) < 0.003) motionZ = 0;
    }

    // players and creatures pass right through it...
    @Override
    public AxisAlignedBB getCollisionBoundingBox() {
        return null;
    }

    @Override
    public AxisAlignedBB getCollisionBox(Entity e) {
        return null;
    }

    @Override
    public boolean canBePushed() {
        return false;
    }

    @Override
    public void applyEntityCollision(Entity e) {
    }

    // ...but can aim at it, hit it and use it
    @Override
    public boolean canBeCollidedWith() {
        return false;   // its parts are what you aim at
    }

    @Override
    public boolean attackEntityFrom(DamageSource src, float amount) {
        if (isEntityInvulnerable(src) || isDead) return false;
        if (world.isRemote) return true;
        if (src == DamageSource.OUT_OF_WORLD) {
            setDead();
            return true;
        }
        if (src.isFireDamage() && src.getTrueSource() == null) return false;   // lying in fire: no
        try {
            ServerGore.hitBody(this, src, amount);
        } catch (Throwable t) {
            Visceral2.LOG.error("Visceral 2: hitting a body went wrong", t);
        }
        return true;
    }

    @Override
    public boolean processInitialInteract(EntityPlayer p, EnumHand hand) {
        if (hand != EnumHand.MAIN_HAND) return false;
        if (!world.isRemote) ServerGore.harvest(this, p);
        return true;
    }

    @Override
    public EnumActionResult applyPlayerInteraction(EntityPlayer p, Vec3d vec, EnumHand hand) {
        return EnumActionResult.PASS;
    }

    @Override
    public boolean isImmuneToExplosions() {
        return false;
    }

    @Override
    public boolean canRenderOnFire() {
        return false;
    }

    @Override
    public boolean isInRangeToRenderDist(double d) {
        return d < 128 * 128;
    }

    /** Set by the player's game: the box around the ragdoll as it lies now (null until it's built). */
    public static java.util.function.Function<EntityCorpse, AxisAlignedBB> renderBox;

    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        AxisAlignedBB b = renderBox == null ? null : renderBox.apply(this);
        return b != null ? b : getEntityBoundingBox().grow(Math.max(srcW, srcH) * 0.5 + 0.5);
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void readEntityFromNBT(NBTTagCompound t) {
        sourceId = t.getString("Source");
        sourceNbt = t.getCompoundTag("SourceData");
        bodyYaw = t.getFloat("BodyYaw");
        srcW = t.getFloat("SrcW"); srcH = t.getFloat("SrcH");
        maxHealth = t.getFloat("MaxHealth");
        age = t.getInteger("Age"); maxAge = t.getInteger("MaxAge");
        if (maxAge <= 0) maxAge = V2Config.gameplay.bodySeconds * 20;
        severs.clear();
        NBTTagList l = t.getTagList("Severs", 10);
        for (int i = 0; i < l.tagCount(); i++) severs.add(Gore.Sever.fromNbt(l.getCompoundTagAt(i)));
        loot.clear();
        NBTTagList li = t.getTagList("Loot", 10);
        for (int i = 0; i < li.tagCount(); i++) {
            ItemStack st = new ItemStack(li.getCompoundTagAt(i));
            if (!st.isEmpty()) loot.add(st);
        }
        damage = t.getCompoundTag("Damage");
        if (t.getBoolean("Harvested")) setHarvested();
        sourceNet = -1;
        sizeFor();
        if (world != null && !world.isRemote) track(this);
    }

    @Override
    protected void writeEntityToNBT(NBTTagCompound t) {
        t.setString("Source", sourceId);
        t.setTag("SourceData", sourceNbt);
        t.setFloat("BodyYaw", bodyYaw);
        t.setFloat("SrcW", srcW); t.setFloat("SrcH", srcH);
        t.setFloat("MaxHealth", maxHealth);
        t.setInteger("Age", age); t.setInteger("MaxAge", maxAge);
        NBTTagList l = new NBTTagList();
        for (Gore.Sever s : severs) l.appendTag(s.toNbt());
        t.setTag("Severs", l);
        NBTTagList li = new NBTTagList();
        for (ItemStack st : loot) li.appendTag(st.writeToNBT(new NBTTagCompound()));
        t.setTag("Loot", li);
        t.setTag("Damage", damage);
        t.setBoolean("Harvested", harvested());
    }

    @Override
    public void writeSpawnData(ByteBuf b) {
        ByteBufUtils.writeUTF8String(b, sourceId);
        ByteBufUtils.writeTag(b, sourceNbt);
        b.writeInt(sourceNet);
        b.writeFloat(bodyYaw); b.writeFloat(srcW); b.writeFloat(srcH); b.writeFloat(maxHealth);
        b.writeInt(age); b.writeInt(maxAge);
        b.writeFloat(hitLx); b.writeFloat(hitLy); b.writeFloat(hitLz);
        b.writeFloat(hitDx); b.writeFloat(hitDy); b.writeFloat(hitDz); b.writeFloat(hitStrength);
        b.writeByte(severs.size());
        for (Gore.Sever s : severs) s.write(b);
    }

    @Override
    public void readSpawnData(ByteBuf b) {
        sourceId = ByteBufUtils.readUTF8String(b);
        NBTTagCompound t = ByteBufUtils.readTag(b);
        sourceNbt = t == null ? new NBTTagCompound() : t;
        sourceNet = b.readInt();
        bodyYaw = b.readFloat(); srcW = b.readFloat(); srcH = b.readFloat(); maxHealth = b.readFloat();
        age = b.readInt(); maxAge = b.readInt();
        hitLx = b.readFloat(); hitLy = b.readFloat(); hitLz = b.readFloat();
        hitDx = b.readFloat(); hitDy = b.readFloat(); hitDz = b.readFloat(); hitStrength = b.readFloat();
        int n = b.readUnsignedByte();
        severs.clear();
        for (int i = 0; i < n; i++) { Gore.Sever s = new Gore.Sever(); s.read(b); severs.add(s); }
        sizeFor();
    }
}
