package com.makar.leshy.config;
import net.minecraftforge.common.ForgeConfigSpec;

/** Accessibility only: these switches never change server targets, damage or cooldowns. */
public final class ClientHorrorConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue AUDIO, APPARITIONS, SILENCE, FLICKER, MIRROR;
    public static final ForgeConfigSpec.DoubleValue VOLUME;
    static {
        var b=new ForgeConfigSpec.Builder();
        AUDIO=b.define("horrorAudio",true);
        APPARITIONS=b.define("apparitions",true);
        SILENCE=b.define("deadSilence",true);
        FLICKER=b.define("flashlightInterference",true);
        MIRROR=b.define("mirrorSteps",true);
        VOLUME=b.defineInRange("volume",0.65,0.0,1.0);
        SPEC=b.build();
    }
    private ClientHorrorConfig() {}
}
