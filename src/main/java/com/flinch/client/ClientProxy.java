package com.flinch.client;

import com.flinch.common.CommonProxy;
import com.flinch.common.Net;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;

public class ClientProxy extends CommonProxy {
    @Override
    public void preInit() {
        Net.clientHandler = ClientHits::onHit;
        MinecraftForge.EVENT_BUS.register(ClientHits.class);
        MinecraftForge.EVENT_BUS.register(Debug.class);
        if (Boolean.getBoolean("flinch.autotest")) {
            try {
                MinecraftForge.EVENT_BUS.register(Class.forName("com.flinch.client.AutoTest"));
            } catch (ClassNotFoundException e) {
                com.flinch.Flinch.LOG.warn("flinch.autotest set but the test isn't in this build");
            }
        }
    }

    @Override
    public void init() {
        ClientCommandHandler.instance.registerCommand(new Debug.Command());
    }
}
