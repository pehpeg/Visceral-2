package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** "Shaders..." and "Resolution..." at the top right of the pause menu (Simplify's button sits below the menu). */
public class Menu {

    private static final int ID = 0x7E59E, RES = 0x7E59F;

    @SubscribeEvent
    public static void onInit(GuiScreenEvent.InitGuiEvent.Post e) {
        if (!(e.getGui() instanceof GuiIngameMenu) || !VConfig.pauseButton) return;
        e.getButtonList().add(new GuiButton(ID, e.getGui().width - 106, 6, 100, 20, "Shaders..."));
        e.getButtonList().add(new GuiButton(RES, e.getGui().width - 106, 30, 100, 20, "Resolution..."));
    }

    @SubscribeEvent
    public static void onClick(GuiScreenEvent.ActionPerformedEvent.Pre e) {
        if (!(e.getGui() instanceof GuiIngameMenu)) return;
        if (e.getButton().id == ID) Minecraft.getMinecraft().displayGuiScreen(GuiFactory.screen(e.getGui()));
        else if (e.getButton().id == RES) Minecraft.getMinecraft().displayGuiScreen(new GuiResolution(e.getGui()));
        else return;
        e.setCanceled(true);
    }
}
