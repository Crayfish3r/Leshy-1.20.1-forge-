package com.makar.leshy.mixin.client;

import com.makar.leshy.client.HorrorClient;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Optional original Flashier 1.2.0 local beam only. Atmosphere preserves the resulting intensity. */
@Pseudo
@Mixin(targets="com.keerdm.flashlightmod.client.render.FlashlightLightDataManager",remap=false)
public abstract class FlashierFlickerMixin {
    @ModifyArg(method="buildLocalPlayerLight",at=@At(value="INVOKE",target="Lcom/keerdm/flashlightmod/client/render/ActiveFlashlight;<init>(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;FFZF)V",remap=false),index=5,require=0,remap=false)
    private static float leshy$interference(float intensity) { return intensity*HorrorClient.flashlightFactor(); }
}
