package com.sway;

import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

@Config(modid = Sway.MODID, name = "sway")
public class SConfig {

    @Config.Comment("Turn every effect of the mod on or off.")
    public static boolean enabled = true;

    @Config.Comment("Smooth view bobbing with a sway and a soft heel strike on every step, in place of vanilla's (only while the game's View Bobbing option is on). 0 = none, 1 = default.")
    @Config.RangeDouble(min = 0, max = 2)
    public static double bobbing = 1.0;

    @Config.Comment("Lean when strafing sideways. 1 = default (about 1.5 degrees while walking).")
    @Config.RangeDouble(min = 0, max = 3)
    public static double strafeTilt = 1.0;

    @Config.Comment("Mouse sway: the view trails the mouse slightly and leans into fast turns. 1 = default.")
    @Config.RangeDouble(min = 0, max = 3)
    public static double turnSway = 1.0;

    @Config.Comment("Dip when landing from a fall (grows with the fall). 1 = default.")
    @Config.RangeDouble(min = 0, max = 3)
    public static double landing = 1.0;

    @Config.Comment("When you're hit: a punch the way you're knocked (tilt, nod, shake) and an FOV kick. 1 = default.")
    @Config.RangeDouble(min = 0, max = 3)
    public static double damageShake = 1.0;

    public static class Sync {
        @SubscribeEvent
        public static void onChanged(ConfigChangedEvent.OnConfigChangedEvent e) {
            if (e.getModID().equals(Sway.MODID)) ConfigManager.sync(Sway.MODID, Config.Type.INSTANCE);
        }
    }
}
