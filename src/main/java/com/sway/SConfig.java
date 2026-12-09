package com.sway;

import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

@Config(modid = Sway.MODID, name = "sway")
public class SConfig {

    @Config.Comment("Turn every effect of the mod on or off.")
    public static boolean enabled = true;

    @Config.Comment("Smooth view bobbing in place of vanilla's (only while the game's View Bobbing option is on). 0 = no bobbing, 1 = as strong as vanilla.")
    @Config.RangeDouble(min = 0, max = 1.5)
    public static double bobbing = 0.8;

    @Config.Comment("Lean when strafing sideways. 1 = default (about 1.5 degrees while walking).")
    @Config.RangeDouble(min = 0, max = 3)
    public static double strafeTilt = 1.0;

    @Config.Comment("Lean into fast turns, like on a bike. 1 = default.")
    @Config.RangeDouble(min = 0, max = 3)
    public static double turnSway = 1.0;

    @Config.Comment("Dip when landing from a fall (grows with the fall). 1 = default.")
    @Config.RangeDouble(min = 0, max = 3)
    public static double landing = 1.0;

    @Config.Comment("Jolt and short shake when you take damage (on top of vanilla's hurt tilt). 1 = default.")
    @Config.RangeDouble(min = 0, max = 3)
    public static double damageShake = 1.0;

    public static class Sync {
        @SubscribeEvent
        public static void onChanged(ConfigChangedEvent.OnConfigChangedEvent e) {
            if (e.getModID().equals(Sway.MODID)) ConfigManager.sync(Sway.MODID, Config.Type.INSTANCE);
        }
    }
}
