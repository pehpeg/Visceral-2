package com.visceral2.common;

import com.visceral2.Visceral2;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

import java.util.ArrayList;
import java.util.List;

/** What the server tells everyone (hits, parts coming off) and what a player's game tells the server (which part they're aiming at). */
public final class Net {
    private Net() {}

    public static final SimpleNetworkWrapper CH = NetworkRegistry.INSTANCE.newSimpleChannel(Visceral2.MODID);

    public static void register() {
        CH.registerMessage(HitHandler.class, Hit.class, 0, Side.CLIENT);
        CH.registerMessage(SeverHandler.class, SeverMsg.class, 1, Side.CLIENT);
        CH.registerMessage(StateHandler.class, State.class, 2, Side.CLIENT);
        CH.registerMessage(AimHandler.class, Aim.class, 3, Side.SERVER);
        CH.registerMessage(ClearHandler.class, Clear.class, 4, Side.SERVER);
    }

    /** To everyone who can see the entity, and the entity itself if it's a player. */
    public static void toWatchers(IMessage m, Entity e) {
        if (!(e.world instanceof net.minecraft.world.WorldServer)) return;
        for (net.minecraft.entity.player.EntityPlayer p : ((net.minecraft.world.WorldServer) e.world).getEntityTracker().getTrackingPlayers(e)) {
            if (p instanceof EntityPlayerMP) CH.sendTo(m, (EntityPlayerMP) p);
        }
        if (e instanceof EntityPlayerMP) CH.sendTo(m, (EntityPlayerMP) e);
    }

    // ------------------------------------------------------------------ a hit

    public static class Hit implements IMessage {
        public int entity;
        public final Gore.Target at = new Gore.Target();
        public float dx, dy, dz, damage, maxHealth, health;
        public boolean crit, lethal, body;   // body: the target is a dead body
        public int weapon, seed, attacker = -1;

        @Override
        public void toBytes(ByteBuf b) {
            b.writeInt(entity); at.write(b);
            b.writeFloat(dx); b.writeFloat(dy); b.writeFloat(dz);
            b.writeFloat(damage); b.writeFloat(maxHealth); b.writeFloat(health);
            b.writeBoolean(crit); b.writeBoolean(lethal); b.writeBoolean(body);
            b.writeByte(weapon); b.writeInt(seed); b.writeInt(attacker);
        }

        @Override
        public void fromBytes(ByteBuf b) {
            entity = b.readInt(); at.read(b);
            dx = b.readFloat(); dy = b.readFloat(); dz = b.readFloat();
            damage = b.readFloat(); maxHealth = b.readFloat(); health = b.readFloat();
            crit = b.readBoolean(); lethal = b.readBoolean(); body = b.readBoolean();
            weapon = b.readByte(); seed = b.readInt(); attacker = b.readInt();
        }
    }

    public static class HitHandler implements IMessageHandler<Hit, IMessage> {
        @Override
        public IMessage onMessage(Hit m, MessageContext ctx) {
            Visceral2.proxy.schedule(() -> Visceral2.proxy.onHit(m));
            return null;
        }
    }

    // ------------------------------------------------------------------ a part coming off

    public static class SeverMsg implements IMessage {
        public int entity;
        public final Gore.Sever s = new Gore.Sever();
        public float dx, dy, dz, force;
        public int weapon;
        public boolean harvest;

        @Override
        public void toBytes(ByteBuf b) {
            b.writeInt(entity); s.write(b);
            b.writeFloat(dx); b.writeFloat(dy); b.writeFloat(dz); b.writeFloat(force);
            b.writeByte(weapon); b.writeBoolean(harvest);
        }

        @Override
        public void fromBytes(ByteBuf b) {
            entity = b.readInt(); s.read(b);
            dx = b.readFloat(); dy = b.readFloat(); dz = b.readFloat(); force = b.readFloat();
            weapon = b.readByte(); harvest = b.readBoolean();
        }
    }

    public static class SeverHandler implements IMessageHandler<SeverMsg, IMessage> {
        @Override
        public IMessage onMessage(SeverMsg m, MessageContext ctx) {
            Visceral2.proxy.schedule(() -> Visceral2.proxy.onSever(m));
            return null;
        }
    }

    // ------------------------------------------------------------------ parts already gone, for players who just came near

    public static class State implements IMessage {
        public int entity;
        public final List<Gore.Sever> severs = new ArrayList<>();

        @Override
        public void toBytes(ByteBuf b) {
            b.writeInt(entity); b.writeByte(severs.size());
            for (Gore.Sever s : severs) s.write(b);
        }

        @Override
        public void fromBytes(ByteBuf b) {
            entity = b.readInt();
            int n = b.readUnsignedByte();
            for (int i = 0; i < n; i++) { Gore.Sever s = new Gore.Sever(); s.read(b); severs.add(s); }
        }
    }

    public static class StateHandler implements IMessageHandler<State, IMessage> {
        @Override
        public IMessage onMessage(State m, MessageContext ctx) {
            Visceral2.proxy.schedule(() -> Visceral2.proxy.onState(m));
            return null;
        }
    }

    // ------------------------------------------------------------------ the part a player is aiming at

    public static class Aim implements IMessage {
        public int entity;
        public final Gore.Target at = new Gore.Target();

        @Override
        public void toBytes(ByteBuf b) {
            b.writeInt(entity); at.write(b);
        }

        @Override
        public void fromBytes(ByteBuf b) {
            entity = b.readInt(); at.read(b);
        }
    }

    public static class AimHandler implements IMessageHandler<Aim, IMessage> {
        @Override
        public IMessage onMessage(Aim m, MessageContext ctx) {
            EntityPlayerMP p = ctx.getServerHandler().player;
            p.getServerWorld().addScheduledTask(() -> com.visceral2.server.ServerGore.onAim(p, m));
            return null;
        }
    }

    // ------------------------------------------------------------------ "Clear gore" from the pause menu

    public static class Clear implements IMessage {
        @Override
        public void toBytes(ByteBuf b) {
        }

        @Override
        public void fromBytes(ByteBuf b) {
        }
    }

    public static class ClearHandler implements IMessageHandler<Clear, IMessage> {
        @Override
        public IMessage onMessage(Clear m, MessageContext ctx) {
            EntityPlayerMP p = ctx.getServerHandler().player;
            p.getServerWorld().addScheduledTask(() -> com.visceral2.server.ServerGore.clearBodies(p));
            return null;
        }
    }
}
