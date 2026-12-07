package com.visceral2.server;

import com.visceral2.Visceral2;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumHand;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;

/**
 * A smoke test on a dedicated server (GitHub only, -Dvisceral2.servertest=true): a zombie is hit, loses
 * an arm, is killed, its body is hit and harvested, then the server stops. Proves the server side
 * runs with no player's game attached.
 */
public final class ServerTest {
    private ServerTest() {}

    private static int tick;
    private static int zombie = -1;

    public static void arm() {
        MinecraftForge.EVENT_BUS.register(ServerTest.class);
        Visceral2.LOG.info("[servertest] armed");
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer s = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (s == null) return;
        WorldServer w = s.getWorld(0);
        tick++;
        try {
            if (tick == 40) {
                EntityZombie z = new EntityZombie(w);
                z.setLocationAndAngles(w.getSpawnPoint().getX() + 0.5, w.getTopSolidOrLiquidBlock(w.getSpawnPoint()).getY(), w.getSpawnPoint().getZ() + 0.5, 0, 0);
                z.setNoAI(true);
                w.spawnEntity(z);
                zombie = z.getEntityId();
                Visceral2.LOG.info("[servertest] zombie spawned");
            } else if (tick == 45) {
                FakePlayer p = FakePlayerFactory.getMinecraft(w);
                Entity z = w.getEntityByID(zombie);
                p.setHeldItem(EnumHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
                p.setLocationAndAngles(z.posX, z.posY, z.posZ - 2, 0, 10);
                ((EntityZombie) z).hurtResistantTime = 0;
                z.attackEntityFrom(DamageSource.causePlayerDamage(p), 9f);
                Visceral2.LOG.info("[servertest] hit: severs {}", ServerGore.severs(z).size());
            } else if (tick == 50) {
                FakePlayer p = FakePlayerFactory.getMinecraft(w);
                Entity z = w.getEntityByID(zombie);
                ((EntityZombie) z).hurtResistantTime = 0;
                z.attackEntityFrom(DamageSource.causePlayerDamage(p), 1000f);
                int bodies = 0;
                for (Entity en : w.loadedEntityList) if (en instanceof EntityCorpse) bodies++;
                Visceral2.LOG.info("[servertest] killed: bodies {}", bodies);
            } else if (tick == 60) {
                FakePlayer p = FakePlayerFactory.getMinecraft(w);
                for (Entity en : new ArrayList<>(w.loadedEntityList)) {
                    if (!(en instanceof EntityCorpse)) continue;
                    EntityCorpse c = (EntityCorpse) en;
                    Visceral2.LOG.info("[servertest] body of {} with {} loot, {} severs", c.sourceId, c.loot.size(), c.severs.size());
                    c.attackEntityFrom(DamageSource.causePlayerDamage(p), 5f);
                    c.processInitialInteract(p, EnumHand.MAIN_HAND);
                    Visceral2.LOG.info("[servertest] harvested: {}, loot left {}", c.harvested(), c.loot.size());
                }
                int items = 0;
                for (Entity en : w.loadedEntityList) if (en instanceof EntityItem) items++;
                Visceral2.LOG.info("[servertest] items on the ground {}", items);
            } else if (tick == 80) {
                Visceral2.LOG.info("[servertest] done");
                s.initiateShutdown();
            }
        } catch (Throwable t) {
            Visceral2.LOG.error("[servertest] FAILED", t);
            s.initiateShutdown();
        }
    }
}
