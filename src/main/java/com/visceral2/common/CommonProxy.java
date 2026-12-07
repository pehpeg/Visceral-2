package com.visceral2.common;

import com.visceral2.Visceral2;
import com.visceral2.server.EntityCorpse;
import com.visceral2.server.ServerGore;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.registry.EntityRegistry;

/** The parts both sides run; the client's proxy adds the drawing. On a dedicated server the client handlers do nothing. */
public class CommonProxy {
    public void preInit(FMLPreInitializationEvent e) {
        Net.register();
        EntityRegistry.registerModEntity(new ResourceLocation(Visceral2.MODID, "body"), EntityCorpse.class, "visceral2.body",
                0, Visceral2.MODID, 96, 1, true);
        MinecraftForge.EVENT_BUS.register(ServerGore.class);
        if (Boolean.getBoolean("visceral2.servertest")) com.visceral2.server.ServerTest.arm();
    }

    public void init(FMLInitializationEvent e) {}

    public void schedule(Runnable r) {}

    public void onHit(Net.Hit m) {}

    public void onSever(Net.SeverMsg m) {}

    public void onState(Net.State m) {}
}
