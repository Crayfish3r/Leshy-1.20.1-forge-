package com.makar.leshy.entity;

import com.makar.leshy.Leshy;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class StalkerRegistry {
    public static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, Leshy.MOD_ID);
    // Never serialized, never a natural spawn or /summon target. Director owns its entire lifetime.
    public static final RegistryObject<EntityType<StalkerEntity>> LESHY = TYPES.register("stalker", () ->
            EntityType.Builder.of(StalkerEntity::new, MobCategory.MONSTER).sized(0.65F, 1.95F)
                    .clientTrackingRange(10).updateInterval(2).noSave().noSummon().build("leshy:stalker"));
    private StalkerRegistry() {}
}
