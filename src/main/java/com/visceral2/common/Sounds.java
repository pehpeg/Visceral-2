package com.visceral2.common;

import com.visceral2.Visceral2;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundEvent;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.HashMap;
import java.util.Map;

/** Gore sounds (assets/visceral2/sounds.json), registered on both sides so servers know them too. */
@Mod.EventBusSubscriber(modid = Visceral2.MODID)
public final class Sounds {
    private Sounds() {}

    private static final String[] NAMES = {"body.fall", "bone.clatter", "bone.crack", "bone.shatter", "ecto.burst", "ecto.hit",
            "ember.burst", "ember.hit", "flesh.burst", "flesh.crit", "flesh.drip", "flesh.gush", "flesh.heavy", "flesh.hit",
            "flesh.slice", "flesh.splat", "flesh.tear", "flesh.thud", "metal.burst", "metal.hit", "metal.land", "slime.burst",
            "slime.hit", "slime.land"};

    private static final Map<String, SoundEvent> ALL = new HashMap<>();

    @SubscribeEvent
    public static void register(RegistryEvent.Register<SoundEvent> e) {
        for (String n : NAMES) {
            ResourceLocation rl = new ResourceLocation(Visceral2.MODID, n);
            SoundEvent s = new SoundEvent(rl).setRegistryName(rl);
            e.getRegistry().register(s);
            ALL.put(n, s);
        }
    }

    public static SoundEvent get(String name) {
        return ALL.get(name);
    }
}
