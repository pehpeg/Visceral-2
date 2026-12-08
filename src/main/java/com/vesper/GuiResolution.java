package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiSlot;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Pick the monitor mode used in fullscreen from a scrolling list (click to select, double-click to apply). */
public class GuiResolution extends GuiScreen {

    private final GuiScreen parent;
    private final List<String> options = new ArrayList<>();
    private int selected;
    private ModeList list;

    public GuiResolution(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        options.clear();
        options.add("native");
        options.addAll(Resolution.modes().keySet());
        selected = Math.max(0, options.indexOf(String.valueOf(VConfig.fullscreenResolution).toLowerCase()));
        list = new ModeList();
        list.registerScrollButtons(7, 8);
        buttonList.add(new GuiButton(1, width / 2 - 154, height - 38, 150, 20, "Apply"));
        buttonList.add(new GuiButton(2, width / 2 + 4, height - 38, 150, 20, "Done"));
    }

    static String label(String o) {
        if (o.equals("native")) {
            DisplayMode d = Display.getDesktopDisplayMode();
            return "Native (desktop, " + d.getWidth() + "x" + d.getHeight() + (d.getFrequency() > 0 ? " @ " + d.getFrequency() + " Hz)" : ")");
        }
        String size = o.contains("@") ? o.substring(0, o.indexOf('@')) : o;
        String hz = o.contains("@") ? o.substring(o.indexOf('@') + 1) : "0";
        return size.replace("x", " x ") + ("0".equals(hz) ? "" : "   @ " + hz + " Hz");
    }

    private void apply() {
        VConfig.fullscreenResolution = options.get(selected);
        VConfig.save();
        Resolution.reapply();
    }

    @Override
    protected void actionPerformed(GuiButton b) throws IOException {
        if (b.id == 1 || b.id == 2) {
            apply();
            if (b.id == 2) mc.displayGuiScreen(parent);
        } else {
            list.actionPerformed(b);
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        list.handleMouseInput();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float pt) {
        drawDefaultBackground();
        list.drawScreen(mouseX, mouseY, pt);
        drawCenteredString(fontRenderer, "Fullscreen resolution", width / 2, 12, 0xFFFFFF);
        drawCenteredString(fontRenderer, "Used whenever the game is fullscreen (F11). Double-click to apply.", width / 2, 24, 0xA0A0A0);
        DisplayMode now = Display.getDisplayMode();
        drawCenteredString(fontRenderer, "Now: " + now.getWidth() + "x" + now.getHeight() + " @ " + now.getFrequency() + " Hz"
                + (Minecraft.getMinecraft().isFullScreen() ? " (fullscreen)" : " (windowed)"), width / 2, height - 52, 0x808080);
        super.drawScreen(mouseX, mouseY, pt);
    }

    private class ModeList extends GuiSlot {

        ModeList() {
            super(GuiResolution.this.mc, GuiResolution.this.width, GuiResolution.this.height, 36, GuiResolution.this.height - 58, 16);
        }

        @Override
        protected int getSize() {
            return options.size();
        }

        @Override
        protected void elementClicked(int index, boolean doubleClick, int mouseX, int mouseY) {
            selected = index;
            if (doubleClick) apply();
        }

        @Override
        protected boolean isSelected(int index) {
            return index == selected;
        }

        @Override
        protected int getContentHeight() {
            return getSize() * 16;
        }

        @Override
        protected void drawBackground() {
        }

        @Override
        protected void drawSlot(int index, int x, int y, int h, int mouseX, int mouseY, float pt) {
            String o = options.get(index);
            boolean current = o.equalsIgnoreCase(String.valueOf(VConfig.fullscreenResolution));
            drawCenteredString(fontRenderer, label(o) + (current ? "  (in use)" : ""), width / 2, y + 2, current ? 0x9FE09F : 0xFFFFFF);
        }
    }
}
