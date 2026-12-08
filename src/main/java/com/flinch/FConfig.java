package com.flinch;

import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

@Config(modid = Flinch.MODID, name = "flinch")
public class FConfig {

    @Config.Comment("Creatures react to hits (only how they're drawn; movement and knockback stay Minecraft's).")
    public static boolean enabled = true;

    @Config.Comment("How hard the struck part is shoved. 1 = as designed.")
    @Config.RangeDouble(min = 0, max = 3)
    public static double strength = 1.0;

    @Config.Comment("How much the rest of the body follows (a hit to the chest always moves the whole body).")
    @Config.RangeDouble(min = 0, max = 2)
    public static double bodyFollow = 1.0;

    @Config.Comment("How quickly parts spring back (higher is snappier).")
    @Config.RangeDouble(min = 20, max = 250)
    public static double recovery = 90;

    @Config.Comment("Feet stay planted while a hit pushes the creature, and step to catch it.")
    public static boolean plantedFeet = true;

    @Config.Comment("A split-second freeze on heavy hits, for weight.")
    public static boolean hitStop = true;

    @Config.Comment("Other players react too (seen in third person or by others).")
    public static boolean players = true;

    @Config.Comment("Creatures farther away than this (blocks) don't react, to save time.")
    @Config.RangeDouble(min = 8, max = 128)
    public static double maxDistance = 48;

    @Config.Comment("Creatures that never react: 'modid:name', '*' as a wildcard (e.g. 'iceandfire:*dragon*').")
    public static String[] exclude = {};

    @Config.Comment("Show how each creature's model was read (F3) and outline its parts by role.")
    public static boolean debug = false;

    static boolean matches(String pattern, String id) {
        if (pattern.equals(id)) return true;
        if (!pattern.contains("*")) return false;
        String[] parts = pattern.split("\\*", -1);
        StringBuilder re = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) re.append(".*");
            re.append(java.util.regex.Pattern.quote(parts[i]));
        }
        return id.matches(re.toString());
    }

    public static boolean excluded(String id) {
        for (String p : exclude) if (matches(p.trim().toLowerCase(), id.toLowerCase())) return true;
        return false;
    }

    public static class Sync {
        @SubscribeEvent
        public static void onChanged(ConfigChangedEvent.OnConfigChangedEvent e) {
            if (e.getModID().equals(Flinch.MODID)) ConfigManager.sync(Flinch.MODID, Config.Type.INSTANCE);
        }
    }
}
