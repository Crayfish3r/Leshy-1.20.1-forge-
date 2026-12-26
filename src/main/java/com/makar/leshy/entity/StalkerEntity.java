package com.makar.leshy.entity;

import com.makar.leshy.Leshy;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

/** No autonomous target selector: the server encounter owns every move and attack. */
public final class StalkerEntity extends PathfinderMob {
    private static final int CLOCK_MASK=(1<<29)-1;
    private static final EntityDataAccessor<Integer> VISUAL_PHASE=SynchedEntityData.defineId(StalkerEntity.class,EntityDataSerializers.INT);
    @Override protected void defineSynchedData() {
        super.defineSynchedData(); entityData.define(VISUAL_PHASE,0);
    }
    /** One atomic tracked value: 29-bit game tick + 3-bit state. Never changes server AI. */
    void syncVisualState(StalkerState state) {
        if (!level().isClientSide) entityData.set(VISUAL_PHASE,(((int)level().getGameTime()&CLOCK_MASK)<<3)|state.ordinal());
    }
    public StalkerState visualState() {
        int id=entityData.get(VISUAL_PHASE)&7;
        return id<StalkerState.values().length?StalkerState.values()[id]:StalkerState.OBSERVING;
    }
    public int visualPhaseTicks() {
        int elapsed=(((int)level().getGameTime()&CLOCK_MASK)-(entityData.get(VISUAL_PHASE)>>>3))&CLOCK_MASK;
        return elapsed> CLOCK_MASK/2?0:Math.min(elapsed,1200);
    }
    public StalkerEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        xpReward = 0;
        // Ground navigation; no door breaking or autonomous combat goals.
    }
    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 48.0)
                .add(Attributes.MOVEMENT_SPEED, 0.30).add(Attributes.FOLLOW_RANGE, 64.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.5).add(Attributes.ATTACK_DAMAGE, 6.0);
    }
    @Override protected void registerGoals() { }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public boolean canChangeDimensions() { return false; }
    void setPhased(boolean phased) { setInvisible(phased); }
    // Avoid body pushing while vanished, but leave projectile hits, gravity and block collision intact.
    @Override public boolean isPushable() { return !isInvisible() && super.isPushable(); }
    @Override public void tick() {
        if (level() instanceof ServerLevel serverLevel) {
            var director = Leshy.director(serverLevel.getServer());
            if (director == null || !director.canTickStalker(this)) { discard(); return; }
            // Stop before crossing a forbidden boundary, including knockback from other entities.
            var next = position().add(getDeltaMovement());
            if (!director.permitsStalkerPosition(serverLevel, next.x, next.z)) {
                discard(); return;
            }
        }
        super.tick();
        if (level() instanceof ServerLevel serverLevel) {
            var director = Leshy.director(serverLevel.getServer());
            if (director == null || !director.canTickStalker(this)) discard();
        }
    }
}
