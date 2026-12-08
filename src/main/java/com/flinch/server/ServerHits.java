package com.flinch.server;

import com.flinch.FConfig;
import com.flinch.common.Net;
import com.flinch.common.Weapon;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.item.ItemTool;
import net.minecraft.util.DamageSource;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.CriticalHitEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * On the server: every hit that does damage becomes a message to the players who can see the creature, with
 * where the blow came from, its direction, its force and what made it. Which part was struck is worked out by each
 * player's game on the creature's own model (the server doesn't know the models).
 */
public final class ServerHits {

    private ServerHits() {
    }

    /** players whose next hit this tick is a critical one */
    private static final Map<Entity, Long> CRITS = new WeakHashMap<>();
    /** for the test: damage events seen, and hits sent */
    public static int seen, sent;
    public static String lastSkip = "";

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCrit(CriticalHitEvent e) {
        boolean crit = e.getResult() == Event.Result.ALLOW || (e.getResult() == Event.Result.DEFAULT && e.isVanillaCritical());
        if (crit) CRITS.put(e.getEntityPlayer(), e.getEntityPlayer().world.getTotalWorldTime());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent e) {
        EntityLivingBase target = e.getEntityLiving();
        if (target.world.isRemote) return;
        seen++;
        if (e.getAmount() <= 0 || !FConfig.enabled) { lastSkip = "amount " + e.getAmount(); return; }
        DamageSource src = e.getSource();
        Entity direct = src.getImmediateSource(), attacker = src.getTrueSource();
        Vec3d centre = new Vec3d(target.posX, target.posY + target.height * 0.5, target.posZ);
        Vec3d origin, dir;
        Weapon weapon;
        if (direct != null && (direct != attacker || !(direct instanceof EntityLivingBase))) {
            // a projectile: along its flight
            Vec3d motion = new Vec3d(direct.motionX, direct.motionY, direct.motionZ);
            Vec3d at = new Vec3d(direct.posX, direct.posY + direct.height * 0.5, direct.posZ);
            if (motion.lengthSquared() < 1e-4) motion = centre.subtract(at);
            dir = motion.normalize();
            origin = at.subtract(dir.scale(2.0));
            weapon = direct instanceof EntityArrow ? Weapon.ARROW : direct instanceof EntityFireball ? Weapon.BLUNT : Weapon.OTHER;
        } else if (attacker instanceof EntityLivingBase) {
            // a blow: from the attacker's eyes along its look, or straight at the creature if the look misses it
            EntityLivingBase a = (EntityLivingBase) attacker;
            origin = a.getPositionEyes(1f);
            dir = a.getLook(1f);
            Vec3d to = centre.subtract(origin);
            double along = to.dotProduct(dir);
            double off = to.subtract(dir.scale(along)).length();
            if (along <= 0 || off > Math.max(target.width, target.height) * 0.75 + 0.3) dir = to.normalize();
            weapon = weaponOf(a.getHeldItemMainhand());
        } else if (src.getDamageLocation() != null) {
            origin = src.getDamageLocation();
            Vec3d to = centre.subtract(origin);
            if (to.lengthSquared() < 1e-4) return;
            dir = to.normalize();
            weapon = src.isExplosion() ? Weapon.BLAST : Weapon.OTHER;
        } else {
            lastSkip = "no direction (" + src.getDamageType() + ")";
            return;   // falling, burning, drowning...: no blow to react to
        }
        float force = 2f + e.getAmount() * 0.9f;
        if (attacker instanceof EntityLivingBase) force += EnchantmentHelper.getKnockbackModifier((EntityLivingBase) attacker) * 2f;
        Long crit = attacker instanceof EntityPlayer ? CRITS.remove(attacker) : null;
        boolean isCrit = crit != null && crit >= target.world.getTotalWorldTime() - 1;
        if (isCrit) force *= 1.4f;
        Net.Hit h = new Net.Hit();
        h.entity = target.getEntityId();
        h.ox = (float) (origin.x - target.posX);
        h.oy = (float) (origin.y - target.posY);
        h.oz = (float) (origin.z - target.posZ);
        h.dx = (float) dir.x;
        h.dy = (float) dir.y;
        h.dz = (float) dir.z;
        h.force = Math.min(20f, Math.max(1.5f, force));
        h.weapon = (byte) weapon.ordinal();
        h.crit = isCrit;
        Net.send(target, h);
        sent++;
    }

    static Weapon weaponOf(ItemStack s) {
        if (s == null || s.isEmpty()) return Weapon.FIST;
        String n = s.getItem().getRegistryName() == null ? "" : s.getItem().getRegistryName().getPath().toLowerCase();
        if (n.contains("hammer") || n.contains("mace") || n.contains("maul") || n.contains("club") || n.contains("greatsword")
                || n.contains("great_sword") || n.contains("halberd") || n.contains("flail")) return Weapon.HEAVY;
        if (n.contains("dagger") || n.contains("knife") || n.contains("sai") || n.contains("claw")) return Weapon.LIGHT;
        if (s.getItem() instanceof ItemAxe || (n.contains("axe") && !n.contains("pickaxe"))) return Weapon.HEAVY;
        if (s.getItem() instanceof ItemSword || n.contains("sword") || n.contains("katana") || n.contains("rapier") || n.contains("saber")
                || n.contains("scythe") || n.contains("spear") || n.contains("glaive")) return Weapon.SWORD;
        if (s.getItem() instanceof ItemTool) return Weapon.BLUNT;
        return Weapon.BLUNT;
    }
}
