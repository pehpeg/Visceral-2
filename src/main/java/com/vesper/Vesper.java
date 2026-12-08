package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Vesper: light post-processing shaders for 1.12.2 that run on top of whatever draws the world
 * (vanilla, Relictium/Vintagium, Simplify). Everything happens on the finished frame, before the hand and the HUD.
 */
@Mod(modid = Vesper.MODID, name = "Vesper", version = "1.0.0", clientSideOnly = true,
        acceptableRemoteVersions = "*", guiFactory = "com.vesper.GuiFactory")
public class Vesper {

    public static final String MODID = "vesper";
    public static final Logger LOG = LogManager.getLogger(MODID);

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent e) {
        MinecraftForge.EVENT_BUS.register(Post.class);
        MinecraftForge.EVENT_BUS.register(Keys.class);
        MinecraftForge.EVENT_BUS.register(VConfig.Sync.class);
        MinecraftForge.EVENT_BUS.register(Menu.class);
        MinecraftForge.EVENT_BUS.register(Resolution.class);
        if (Boolean.getBoolean("vesper.autotest")) {
            try {
                MinecraftForge.EVENT_BUS.register(Class.forName("com.vesper.AutoTest"));
            } catch (ClassNotFoundException ex) {
                LOG.warn("vesper.autotest set but the test isn't in this build");
            }
        }
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        ClientRegistry.registerKeyBinding(Keys.TOGGLE);
        ClientRegistry.registerKeyBinding(Keys.SETTINGS);
        // shaders come from assets/vesper/shaders, so a resource pack can replace them; reload with F3+T
        ((IReloadableResourceManager) Minecraft.getMinecraft().getResourceManager()).registerReloadListener(rm -> Post.reload());
    }
}
