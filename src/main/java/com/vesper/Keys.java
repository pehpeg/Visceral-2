package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import org.lwjgl.input.Keyboard;

public class Keys {

    public static final KeyBinding TOGGLE = new KeyBinding("key.vesper.toggle", Keyboard.KEY_F7, "key.categories.vesper");
    public static final KeyBinding SETTINGS = new KeyBinding("key.vesper.settings", Keyboard.KEY_NONE, "key.categories.vesper");

    @SubscribeEvent
    public static void onKey(InputEvent.KeyInputEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (TOGGLE.isPressed()) {
            VConfig.enabled = !VConfig.enabled;
            VConfig.save();
            if (mc.player != null) mc.player.sendStatusMessage(new TextComponentString("Vesper shaders: "
                    + (VConfig.enabled ? TextFormatting.GREEN + "on" : TextFormatting.RED + "off")), true);
        }
        if (SETTINGS.isPressed() && mc.currentScreen == null) mc.displayGuiScreen(GuiFactory.screen(null));
    }
}
