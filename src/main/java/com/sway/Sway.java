package com.sway;

import com.sway.client.Cam;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Sway: better camera movement. Smooth view bobbing, a slight lean when strafing and turning, a dip on landing and
 * a jolt when hurt. Only the first-person camera changes; nothing about movement or the game itself.
 */
@Mod(modid = Sway.MODID, name = "Sway", version = "1.0.0", clientSideOnly = true, acceptableRemoteVersions = "*",
        guiFactory = "com.sway.client.GuiFactory")
public class Sway {

    public static final String MODID = "sway";
    public static final Logger LOG = LogManager.getLogger(MODID);

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent e) {
        MinecraftForge.EVENT_BUS.register(Cam.class);
        MinecraftForge.EVENT_BUS.register(SConfig.Sync.class);
        if (Boolean.getBoolean("sway.autotest")) {
            try {
                MinecraftForge.EVENT_BUS.register(Class.forName("com.sway.client.AutoTest"));
            } catch (ClassNotFoundException ex) {
                LOG.warn("sway.autotest set but the test isn't in this build");
            }
        }
    }
}
