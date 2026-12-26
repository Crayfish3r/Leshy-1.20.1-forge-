package com.makar.leshy.config;
import net.minecraftforge.common.ForgeConfigSpec;

/** Accessibility only: these switches never change server targets, damage or cooldowns. */
public final class ClientHorrorConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue AUDIO, APPARITIONS, VIGNETTE, JUMPSCARE, SILENCE, FLICKER, MIRROR;
    public static final ForgeConfigSpec.DoubleValue VOLUME, VISUAL_STRENGTH;
    static {
        var b=new ForgeConfigSpec.Builder();
        AUDIO=b.define("horrorAudio",true);
        APPARITIONS=b.define("apparitions",true);
        VIGNETTE=b.define("vignette",true);
        JUMPSCARE=b.comment("Disable the sudden sting and screen apparition; real monster remains visible.").define("jumpscare",true);
        SILENCE=b.define("deadSilence",true);
        FLICKER=b.define("flashlightInterference",true);
        MIRROR=b.define("mirrorSteps",true);
        VOLUME=b.defineInRange("volume",0.65,0.0,1.0);
        VISUAL_STRENGTH=b.defineInRange("visualStrength",0.7,0.0,1.0);
        SPEC=b.build();
    }
    private ClientHorrorConfig() {}
}
