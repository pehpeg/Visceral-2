package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import org.lwjgl.input.Keyboard;

public class Keys {

    public static final KeyBinding TOGGLE = new KeyBinding("key.vesper.toggle", Keyboard.KEY_F10, "key.categories.vesper");
    public static final KeyBinding SETTINGS = new KeyBinding("key.vesper.settings", Keyboard.KEY_NONE, "key.categories.vesper");

    private static boolean migrated;

    /** F7 was the first default; Simplify uses F7 to freeze its culling camera, so move ours off it once. */
    @SubscribeEvent
    public static void onTick(net.minecraftforge.fml.common.gameevent.TickEvent.ClientTickEvent e) {
        if (migrated || e.phase != net.minecraftforge.fml.common.gameevent.TickEvent.Phase.END) return;
        migrated = true;
        if (TOGGLE.getKeyCode() == Keyboard.KEY_F7 && Compat.simplifyLoaded()) {
            TOGGLE.setKeyCode(Keyboard.KEY_F10);
            KeyBinding.resetKeyBindingArrayAndHash();
            Minecraft.getMinecraft().gameSettings.saveOptions();
            Vesper.LOG.info("Vesper: toggle key moved from F7 (Simplify's) to F10");
        }
    }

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
