package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** A "Shaders" button at the top right of the pause menu. */
public class Menu {

    private static final int ID = 0x7E59E;

    @SubscribeEvent
    public static void onInit(GuiScreenEvent.InitGuiEvent.Post e) {
        if (!(e.getGui() instanceof GuiIngameMenu) || !VConfig.pauseButton) return;
        e.getButtonList().add(new GuiButton(ID, e.getGui().width - 106, 6, 100, 20, "Shaders..."));
    }

    @SubscribeEvent
    public static void onClick(GuiScreenEvent.ActionPerformedEvent.Pre e) {
        if (!(e.getGui() instanceof GuiIngameMenu) || e.getButton().id != ID) return;
        Minecraft.getMinecraft().displayGuiScreen(GuiFactory.screen(e.getGui()));
        e.setCanceled(true);
    }
}
