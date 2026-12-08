package com.vesper;

import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The monitor mode used in fullscreen. Minecraft (and Relictium) always use the desktop's; this switches to the one
 * picked in the Resolution screen whenever the game is fullscreen, and back when it isn't.
 */
public final class Resolution {

    private static String applied;
    private static Method resize;

    /** Every mode the monitor offers, best first: "1920x1080@60" -> mode. */
    static Map<String, DisplayMode> modes() {
        List<DisplayMode> list = new ArrayList<>();
        try {
            int bpp = Display.getDesktopDisplayMode().getBitsPerPixel();
            for (DisplayMode m : Display.getAvailableDisplayModes()) if (m.getBitsPerPixel() >= Math.min(24, bpp)) list.add(m);
        } catch (Exception e) {
            Vesper.LOG.warn("Vesper: couldn't list display modes", e);
        }
        list.sort((a, b) -> a.getWidth() != b.getWidth() ? b.getWidth() - a.getWidth()
                : a.getHeight() != b.getHeight() ? b.getHeight() - a.getHeight() : b.getFrequency() - a.getFrequency());
        Map<String, DisplayMode> out = new LinkedHashMap<>();
        for (DisplayMode m : list) out.putIfAbsent(key(m), m);
        return out;
    }

    static String key(DisplayMode m) {
        return m.getWidth() + "x" + m.getHeight() + "@" + m.getFrequency();
    }

    /** The configured mode, or null for the desktop's. "1600x900" without a rate takes the highest rate. */
    static DisplayMode wanted() {
        String want = VConfig.fullscreenResolution == null ? "native" : VConfig.fullscreenResolution.trim().toLowerCase();
        if (want.isEmpty() || want.equals("native")) return null;
        Map<String, DisplayMode> modes = modes();
        if (modes.containsKey(want)) return modes.get(want);
        String size = want.contains("@") ? want.substring(0, want.indexOf('@')) : want;
        for (Map.Entry<String, DisplayMode> e : modes.entrySet()) if (e.getKey().startsWith(size + "@")) return e.getValue();
        return null;
    }

    /** Apply again on the next tick (after the choice changed). */
    static void reapply() {
        applied = null;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (!mc.isFullScreen()) { applied = null; return; }
        String want = String.valueOf(VConfig.fullscreenResolution);
        if (want.equals(applied)) return;
        applied = want;
        try {
            DisplayMode m = wanted();
            DisplayMode target = m != null ? m : Display.getDesktopDisplayMode();
            DisplayMode now = Display.getDisplayMode();
            if (now.getWidth() == target.getWidth() && now.getHeight() == target.getHeight() && now.getFrequency() == target.getFrequency()) return;
            Display.setDisplayModeAndFullscreen(target);
            resize(mc, target.getWidth(), target.getHeight());
            Vesper.LOG.info("Vesper: fullscreen at {}", key(target));
        } catch (Exception ex) {
            Vesper.LOG.warn("Vesper: couldn't switch the fullscreen resolution", ex);
        }
    }

    private static void resize(Minecraft mc, int w, int h) throws Exception {
        if (resize == null) {
            resize = ObfuscationReflectionHelper.findMethod(Minecraft.class, "func_71370_a", void.class, int.class, int.class);
        }
        resize.invoke(mc, w, h);
    }
}
