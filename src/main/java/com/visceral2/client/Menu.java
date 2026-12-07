package com.visceral2.client;

import com.visceral2.V2Config;
import com.visceral2.Visceral2;
import com.visceral2.common.Net;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.client.config.GuiConfig;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** Two buttons in the top-left corner of the pause menu: Visceral 2's settings, and Clear gore. */
public final class Menu {
    private Menu() {}

    private static final int SETTINGS = 0x5A1101, CLEAR = 0x5A1102;

    @SubscribeEvent
    public static void onInit(GuiScreenEvent.InitGuiEvent.Post e) {
        if (!(e.getGui() instanceof GuiIngameMenu) || !V2Config.visuals.pauseButtons) return;
        e.getButtonList().add(new GuiButton(SETTINGS, 4, 4, 98, 20, "Visceral 2"));
        e.getButtonList().add(new GuiButton(CLEAR, 4, 28, 98, 20, "Clear gore"));
    }

    @SubscribeEvent
    public static void onAction(GuiScreenEvent.ActionPerformedEvent.Pre e) {
        if (!(e.getGui() instanceof GuiIngameMenu)) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (e.getButton().id == SETTINGS) {
            mc.displayGuiScreen(new GuiConfig(e.getGui(), Visceral2.MODID, Visceral2.NAME));
            e.setCanceled(true);
        } else if (e.getButton().id == CLEAR) {
            ClientGore.clearLocal();
            Net.CH.sendToServer(new Net.Clear());
            e.getButton().displayString = "Gore cleared";
            e.getButton().enabled = false;
            e.setCanceled(true);
        }
    }
}
