package com.flinch;

import com.flinch.common.Net;
import com.flinch.server.ServerHits;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Flinch: creatures react to being hit where they were hit, from the direction of the blow and with its force,
 * driven by springs instead of fixed animations. The server tells every nearby player about each hit; each player's
 * game works out the part that was struck on the creature's own model and plays the same reaction.
 * Movement, knockback and hitboxes stay Minecraft's: only how the model is drawn changes.
 */
@Mod(modid = Flinch.MODID, name = "Flinch", version = "1.0.0", acceptableRemoteVersions = "*",
        guiFactory = "com.flinch.client.GuiFactory")
public class Flinch {

    public static final String MODID = "flinch";
    public static final Logger LOG = LogManager.getLogger(MODID);

    @SidedProxy(clientSide = "com.flinch.client.ClientProxy", serverSide = "com.flinch.common.CommonProxy")
    public static com.flinch.common.CommonProxy proxy;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent e) {
        Net.init();
        MinecraftForge.EVENT_BUS.register(ServerHits.class);
        MinecraftForge.EVENT_BUS.register(FConfig.Sync.class);
        proxy.preInit();
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        proxy.init();
    }
}
