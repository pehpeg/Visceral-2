package com.flinch.common;

import com.flinch.Flinch;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

/** The one message: a hit, from the server to every player who can see the creature. */
public final class Net {

    public static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel(Flinch.MODID);

    /** Set by the client side: what to do with a hit when it arrives. */
    public static java.util.function.Consumer<Hit> clientHandler = h -> { };

    public static void init() {
        CHANNEL.registerMessage(Handler.class, Hit.class, 0, Side.CLIENT);
    }

    /** Sends a hit to everyone tracking the creature, and to the creature itself if it's a player. */
    public static void send(Entity target, Hit hit) {
        if (!(target.world instanceof WorldServer)) return;
        for (net.minecraft.entity.player.EntityPlayer p : ((WorldServer) target.world).getEntityTracker().getTrackingPlayers(target))
            if (p instanceof EntityPlayerMP) CHANNEL.sendTo(hit, (EntityPlayerMP) p);
        if (target instanceof EntityPlayerMP) CHANNEL.sendTo(hit, (EntityPlayerMP) target);
    }

    public static final class Hit implements IMessage {
        public int entity;
        /** where the blow came from and its direction, relative to the creature's position (blocks) */
        public float ox, oy, oz, dx, dy, dz;
        public float force;
        public byte weapon;
        public boolean crit;

        public Hit() {
        }

        @Override
        public void fromBytes(ByteBuf b) {
            entity = b.readInt();
            ox = b.readFloat(); oy = b.readFloat(); oz = b.readFloat();
            dx = b.readFloat(); dy = b.readFloat(); dz = b.readFloat();
            force = b.readFloat();
            weapon = b.readByte();
            crit = b.readBoolean();
        }

        @Override
        public void toBytes(ByteBuf b) {
            b.writeInt(entity);
            b.writeFloat(ox); b.writeFloat(oy); b.writeFloat(oz);
            b.writeFloat(dx); b.writeFloat(dy); b.writeFloat(dz);
            b.writeFloat(force);
            b.writeByte(weapon);
            b.writeBoolean(crit);
        }
    }

    public static final class Handler implements IMessageHandler<Hit, IMessage> {
        @Override
        public IMessage onMessage(Hit m, MessageContext ctx) {
            net.minecraftforge.fml.common.FMLCommonHandler.instance().getWorldThread(ctx.netHandler).addScheduledTask(() -> clientHandler.accept(m));
            return null;
        }
    }
}
