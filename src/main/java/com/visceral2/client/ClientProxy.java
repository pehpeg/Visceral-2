package com.visceral2.client;

import com.visceral2.Visceral2;
import com.visceral2.common.CommonProxy;
import com.visceral2.common.Net;
import com.visceral2.server.EntityCorpse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

/** The player's game: drawing, ragdolls, blood, and acting on what the server says. */
public class ClientProxy extends CommonProxy {
    @Override
    public void preInit(FMLPreInitializationEvent e) {
        super.preInit(e);
        MinecraftForge.EVENT_BUS.register(ClientGore.class);
        MinecraftForge.EVENT_BUS.register(Debug.class);
        MinecraftForge.EVENT_BUS.register(Menu.class);
        ClientGore.init();
        RenderingRegistry.registerEntityRenderingHandler(EntityCorpse.class, RenderCorpse::new);
        RenderingRegistry.registerEntityRenderingHandler(EntityGib.class, RenderGib::new);
        if (Boolean.getBoolean("visceral2.autotest")) {
            try {
                Class.forName("com.visceral2.client.AutoTest").getMethod("start").invoke(null);
            } catch (ReflectiveOperationException ex) {
                Visceral2.LOG.error("Visceral 2 test requested but not in this build", ex);
            }
        }
    }

    @Override
    public void init(FMLInitializationEvent e) {
        super.init(e);
        net.minecraftforge.client.ClientCommandHandler.instance.registerCommand(new Debug.Command());
        ((IReloadableResourceManager) Minecraft.getMinecraft().getResourceManager())
                .registerReloadListener((IResourceManagerReloadListener) rm -> Rig.forget());
    }

    @Override
    public void schedule(Runnable r) {
        Minecraft.getMinecraft().addScheduledTask(r);
    }

    @Override
    public void onHit(Net.Hit m) {
        ClientGore.onHit(m);
    }

    @Override
    public void onSever(Net.SeverMsg m) {
        ClientGore.onSever(m);
    }

    @Override
    public void onState(Net.State m) {
        ClientGore.onState(m);
    }
}
