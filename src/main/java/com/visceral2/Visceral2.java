package com.visceral2;

import com.visceral2.common.CommonProxy;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Visceral 2: synced gore for every creature. The server decides what happens (which part was hit,
 * what comes off, who dies how, the bodies and their loot) and tells every player nearby, so
 * everyone sees the same thing. Needed on the server and on every player's game.
 */
@Mod(
        modid = Visceral2.MODID,
        name = Visceral2.NAME,
        version = Visceral2.VERSION,
        acceptedMinecraftVersions = "[1.12.2]",
        guiFactory = "com.visceral2.client.GuiFactory"
)
public class Visceral2 {
    public static final String MODID = "visceral2";
    public static final String NAME = "Visceral 2";
    public static final String VERSION = "1.0.0";
    public static final Logger LOG = LogManager.getLogger(MODID);

    @SidedProxy(clientSide = "com.visceral2.client.ClientProxy", serverSide = "com.visceral2.common.CommonProxy")
    public static CommonProxy proxy;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }
}
