package com.visceral2;

import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** config/visceral2.cfg. "gameplay" is read on the server (in multiplayer, the server's file counts); "visuals" on each player's game. */
@Config(modid = Visceral2.MODID, name = "visceral2")
public final class V2Config {
    private V2Config() {}

    @Config.Name("gameplay")
    @Config.Comment("Read by the server (in single player, your own game). In multiplayer the server's settings count.")
    public static final Gameplay gameplay = new Gameplay();

    @Config.Name("visuals")
    @Config.Comment("Read by each player's own game.")
    public static final Visuals visuals = new Visuals();

    public static final class Gameplay {
        @Config.Comment({"true: a creature's loot stays in its body until you right-click the body to harvest it (Visceral 2 loot).",
                "false: loot drops on the ground when it dies, like vanilla."})
        public boolean harvestBodies = true;

        @Config.Comment("Bodies left by dead creatures (ragdolls). false: creatures die the vanilla way (gore still happens).")
        public boolean bodies = true;

        @Config.Comment("Seconds a body stays before it sinks away.")
        @Config.RangeInt(min = 5, max = 3600)
        public int bodySeconds = 90;

        @Config.Comment("Most bodies in the world at once; the oldest goes first.")
        @Config.RangeInt(min = 1, max = 500)
        public int maxBodies = 40;

        @Config.Comment("When a body with loot still in it goes away: true drops the loot, false loses it.")
        public boolean dropLootWhenBodyGoes = true;

        @Config.Comment("Damage a limb has to take before it comes off, as a share of the creature's max health.")
        @Config.RangeDouble(min = 0.05, max = 5)
        public double limbDamage = 0.4;

        @Config.Comment("Damage the head has to take before it comes off or caves in (killing the creature), as a share of max health.")
        @Config.RangeDouble(min = 0.05, max = 5)
        public double headDamage = 0.6;

        @Config.Comment("A critical hit on a limb takes it off.")
        public boolean critsSever = true;

        @Config.Comment("A critical hit has to do at least this share of the creature's max health to take a limb off (stops big creatures losing limbs to tiny crits).")
        @Config.RangeDouble(min = 0, max = 1)
        public double critMinDamage = 0.08;

        @Config.Comment("A critical hit on the head doing at least this share of max health takes the head off or caves the skull in, killing the creature. 0 turns it off.")
        @Config.RangeDouble(min = 0, max = 5)
        public double critHeadDamage = 0.25;

        @Config.Comment("Losing an arm drops what that hand holds (destroyed, not dropped as an item), and losing a leg slows a creature.")
        public boolean limbLossEffects = true;

        @Config.Comment("Players can lose limbs too.")
        public boolean dismemberPlayers = false;

        @Config.Comment({"Creatures that keep their own body when they die (no ragdoll, no Visceral 2 loot, never lose parts), e.g. Ice and Fire dragons,",
                "which are harvested the Ice and Fire way. Ids with * wildcards."})
        public String[] keepOwnBody = {"iceandfire:*dragon*"};

        @Config.Comment("Creatures that never leave a Visceral 2 body (they still bleed and lose parts). Ids with * wildcards.")
        public String[] noBody = {"minecraft:armor_stand", "minecraft:ender_dragon", "minecraft:wither"};
    }

    public static final class Visuals {
        @Config.Comment("Seconds blood stains and pools stay before they fade.")
        @Config.RangeInt(min = 5, max = 3600)
        public int bloodSeconds = 120;

        @Config.Comment("Seconds a severed part (gib) stays.")
        @Config.RangeInt(min = 5, max = 3600)
        public int gibSeconds = 60;

        @Config.Comment("Most blood stains (stained block faces) at once.")
        @Config.RangeInt(min = 0, max = 10000)
        public int maxStains = 1200;

        @Config.Comment("Most flying blood droplets and bits at once.")
        @Config.RangeInt(min = 0, max = 20000)
        public int maxDroplets = 2500;

        @Config.Comment("Most loose parts (gibs) at once.")
        @Config.RangeInt(min = 0, max = 1000)
        public int maxGibs = 120;

        @Config.Comment("How much blood, 0 to 3.")
        @Config.RangeDouble(min = 0, max = 3)
        public double bloodAmount = 1.0;

        @Config.Comment("How hard creatures react to hits, 0 to 3.")
        @Config.RangeDouble(min = 0, max = 3)
        public double hitReactions = 1.0;

        @Config.Comment("Slash streaks, impact bursts and sparks on hits.")
        public boolean hitEffects = true;

        @Config.Comment("The camera shakes a little on your crits and kills.")
        public boolean screenShake = true;

        @Config.Comment("Gore sounds volume, 0 to 2.")
        @Config.RangeDouble(min = 0, max = 2)
        public double soundVolume = 1.0;

        @Config.Comment({"Debug: F3 shows what Visceral 2 is doing and the world shows its boxes (the part you aim at, ragdoll parts and joints).",
                "\"/visceral2 report\" writes visceral2-report.txt (send it with a bug report); \"/visceral2 debug\" switches this."})
        public boolean debug = false;

        @Config.Comment("Buttons on the pause menu: Visceral 2 settings and Clear gore.")
        public boolean pauseButtons = true;

        @Config.Comment({"Blood of each creature, overriding the built-in guesses: id=type, with * wildcards.",
                "Types: red, dark, green, purple, blue, bone (no blood, bone chips), metal (sparks), ember (embers), ecto (white mist), slime (green goo)."})
        public String[] bloodTypes = {};
    }

    @Mod.EventBusSubscriber(modid = Visceral2.MODID)
    public static final class Sync {
        @SubscribeEvent
        public static void onChanged(ConfigChangedEvent.OnConfigChangedEvent e) {
            if (Visceral2.MODID.equals(e.getModID())) ConfigManager.sync(Visceral2.MODID, Config.Type.INSTANCE);
        }
    }

    /** Ids like "iceandfire:*dragon*". */
    public static boolean matches(String[] patterns, String id) {
        if (id == null) return false;
        for (String p : patterns) {
            if (p == null || p.trim().isEmpty()) continue;
            String rx = "\\Q" + p.trim().toLowerCase(java.util.Locale.ROOT).replace("*", "\\E.*\\Q") + "\\E";
            if (id.toLowerCase(java.util.Locale.ROOT).matches(rx)) return true;
        }
        return false;
    }
}
