package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;

import java.util.ArrayList;
import java.util.List;

/** Pick the monitor mode used in fullscreen. */
public class GuiResolution extends GuiScreen {

    private final GuiScreen parent;
    private final List<String> options = new ArrayList<>();
    private int index;
    private GuiButton pick;

    public GuiResolution(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        options.clear();
        options.add("native");
        options.addAll(Resolution.modes().keySet());
        index = Math.max(0, options.indexOf(String.valueOf(VConfig.fullscreenResolution).toLowerCase()));
        int x = width / 2 - 110;
        buttonList.add(pick = new GuiButton(0, x, height / 2 - 24, 220, 20, label()));
        buttonList.add(new GuiButton(1, x, height / 2 + 2, 106, 20, "Apply"));
        buttonList.add(new GuiButton(2, x + 114, height / 2 + 2, 106, 20, "Done"));
    }

    private String label() {
        String o = options.get(index);
        return "Fullscreen: " + (o.equals("native") ? "Native (desktop)" : o.replace("@", " @ ") + " Hz");
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b.id == 0) {
            index = (index + (isShiftKeyDown() ? options.size() - 1 : 1)) % options.size();
            pick.displayString = label();
        } else {
            VConfig.fullscreenResolution = options.get(index);
            VConfig.save();
            Resolution.reapply();
            if (b.id == 2) mc.displayGuiScreen(parent);
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float pt) {
        drawDefaultBackground();
        drawCenteredString(fontRenderer, "Fullscreen resolution", width / 2, height / 2 - 60, 0xFFFFFF);
        drawCenteredString(fontRenderer, "Used whenever the game is fullscreen (F11). Click to cycle, shift-click to go back.", width / 2, height / 2 - 44, 0xA0A0A0);
        DisplayMode now = Display.getDisplayMode();
        drawCenteredString(fontRenderer, "Now: " + now.getWidth() + "x" + now.getHeight() + " @ " + now.getFrequency() + " Hz"
                + (Minecraft.getMinecraft().isFullScreen() ? " (fullscreen)" : " (windowed)"), width / 2, height / 2 + 34, 0x808080);
        super.drawScreen(mouseX, mouseY, pt);
    }
}
