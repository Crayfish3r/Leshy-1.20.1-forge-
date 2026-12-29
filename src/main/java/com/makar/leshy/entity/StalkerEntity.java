package com.makar.leshy.entity;

import com.makar.leshy.Leshy;
import com.makar.leshy.ai.CombatPolicy;
import net.minecraft.util.Mth;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import com.makar.leshy.config.HorrorConfig;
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
    public static final int MOTION_BURST=1, MOTION_VAULT=2, MOTION_CLIMB=3, MOTION_SWIM=4, MOTION_CRAWL=5;
    private static final int CLOCK_MASK=(1<<29)-1;
    private static final EntityDataAccessor<Integer> VISUAL_PHASE=SynchedEntityData.defineId(StalkerEntity.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COMBAT_VISUAL=SynchedEntityData.defineId(StalkerEntity.class,EntityDataSerializers.INT);
    @Override protected void defineSynchedData() {
        super.defineSynchedData(); entityData.define(VISUAL_PHASE,0); entityData.define(COMBAT_VISUAL,0);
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
    // Low 3 bits are attack+1; bits 3..5 encode motion, with 0 for ground movement.
    void syncCombat(CombatPolicy.Attack attack,int motion) {
        if(!level().isClientSide) entityData.set(COMBAT_VISUAL,(attack==null?0:attack.ordinal()+1)|(motion<<3));
    }
    public CombatPolicy.Attack visualAttack() {
        int id=(entityData.get(COMBAT_VISUAL)&7)-1;
        return id>=0 && id<CombatPolicy.Attack.values().length?CombatPolicy.Attack.values()[id]:null;
    }
    public int visualMotion() {return (entityData.get(COMBAT_VISUAL)>>>3)&7;}
    private float oldCrawlDistance, crawlDistance, oldClimbDistance, climbDistance, oldClimbWeight, climbWeight;
    public float visualCrawlDistance(float partialTick) {return Mth.lerp(partialTick,oldCrawlDistance,crawlDistance);}
    public float visualClimbDistance(float partialTick) {return Mth.lerp(partialTick,oldClimbDistance,climbDistance);}
    public float visualClimbWeight(float partialTick) {return Mth.lerp(partialTick,oldClimbWeight,climbWeight);}

    private void updateVisualTravel(Vec3 displacement) {
        oldCrawlDistance=crawlDistance;
        oldClimbDistance=climbDistance;
        oldClimbWeight=climbWeight;
        // Interpolated positions reflect the executed movement, including vertical climbing with no walk swing.
        // Ignore large corrections or a spatial shift when starting a new visual stride.
        if(displacement.lengthSqr()<1) {
            double horizontal=displacement.horizontalDistance();
            if(crawling() || visualMotion()==MOTION_CRAWL) crawlDistance+=(float)horizontal;
            if(visualMotion()==MOTION_CLIMB)
                climbDistance+=(float)(Math.abs(displacement.y)>.018?displacement.y:horizontal*.6);
        }
        climbWeight=Mth.clamp(climbWeight+(visualMotion()==MOTION_CLIMB?.34F:-.30F),0,1);
    }
    private static final net.minecraft.world.entity.EntityDimensions CRAWL_SIZE=net.minecraft.world.entity.EntityDimensions.scalable(.65F,.80F);
    @Override public net.minecraft.world.entity.EntityDimensions getDimensions(net.minecraft.world.entity.Pose pose) {
        return pose==net.minecraft.world.entity.Pose.SWIMMING?CRAWL_SIZE:super.getDimensions(pose);
    }
    @Override protected float getStandingEyeHeight(net.minecraft.world.entity.Pose pose,net.minecraft.world.entity.EntityDimensions size) {
        return pose==net.minecraft.world.entity.Pose.SWIMMING?.55F:super.getStandingEyeHeight(pose,size);
    }
    public boolean crawling() {return getPose()==net.minecraft.world.entity.Pose.SWIMMING;}
    void beginCrawl() {setPose(net.minecraft.world.entity.Pose.SWIMMING);}
    void restoreStanding() {
        if(!crawling() || !(level() instanceof ServerLevel l)) return;
        var director=Leshy.director(l.getServer());
        var standing=net.minecraft.world.entity.Pose.STANDING;
        if(director!=null && new PursuitTerrain(director,this,l,false)
                .live(position(),position(),false,HorrorConfig.SWIM_ENABLED.get()).clear()
                && l.getEntityCollisions(this,getDimensions(standing).makeBoundingBox(position())).isEmpty())
            setPose(standing);
    }
    private Vec3 traversalDestination;
    private boolean traversalWater, traversalGround;
    void queueTraversal(Vec3 point,boolean water,boolean ground) {
        traversalDestination=point;traversalWater=water;traversalGround=ground;
    }
    boolean hasQueuedTraversal() {return traversalDestination!=null;}
    void clearTraversal() {traversalDestination=null;}
    @Override public boolean canBreatheUnderwater() {return level().isClientSide || HorrorConfig.SWIM_ENABLED.get() || super.canBreatheUnderwater();}
    /** Validate actual movement, not the previous tick's velocity. Vanilla may change it in travel(). */
    @Override public void move(MoverType type,Vec3 displacement) {
        if(level() instanceof ServerLevel l) {
            var d=Leshy.director(l.getServer());
            if(d!=null && d.ownsStalker(this)) {
                if(!d.canTraverseStalker(this)) {discard();return;}
                int steps=com.makar.leshy.ai.StabilityPolicy.movementSamples(displacement.x,displacement.y,displacement.z);
                if(steps==0) {getNavigation().stop();setDeltaMovement(Vec3.ZERO);return;}
                if(displacement.lengthSqr()<=1.0e-8) {super.move(type,displacement);return;}
                for(int i=1;i<=steps;i++) {
                    Vec3 at=position().add(displacement.scale(i/(double)steps));
                    if(!l.hasChunkAt(BlockPos.containing(at)) || !l.getWorldBorder().isWithinBounds(BlockPos.containing(at))
                            || !d.permitsStalkerPosition(l,at.x,at.z)) {
                        getNavigation().stop();setDeltaMovement(Vec3.ZERO);return;
                    }
                }
            }
        }
        super.move(type,displacement);
    }
    /** One queued displacement, executed by the normal entity movement collision solver. */
    @Override public void travel(Vec3 input) {
        if(level() instanceof ServerLevel l && traversalDestination!=null) {
            Vec3 dest=traversalDestination;traversalDestination=null;
            var d=Leshy.director(l.getServer());
            if(d!=null && d.canTraverseStalker(this) && PursuitTraversal.segmentSafe(d,this,l,position(),dest,traversalWater)) {
                fallDistance=0;
                followDisplacement(d,l,dest);
                Vec3 settle=new Vec3(0,-.015,0);
                if(traversalGround && !isRemoved() && l.getBlockCollisions(this,getBoundingBox().move(settle)).iterator().hasNext())
                    move(MoverType.SELF,settle);
                setDeltaMovement(Vec3.ZERO);fallDistance=0;return;
            }
        }
        super.travel(input);
    }

    private void followDisplacement(com.makar.leshy.director.HorrorDirector director,ServerLevel level,Vec3 destination) {
        Vec3 start=position(), delta=destination.subtract(start);
        int axes=(Math.abs(delta.x)>1e-6?1:0)+(Math.abs(delta.y)>1e-6?1:0)+(Math.abs(delta.z)>1e-6?1:0);
        if(axes<=1 || collideBoundingBox(this,delta,getBoundingBox(),level,java.util.List.of()).distanceToSqr(delta)<1e-8) {
            move(MoverType.SELF,delta);
            return;
        }
        // Vanilla separates axes. Follow a clear diagonal in short, collision-checked increments when that order clips.
        int steps=Math.min(6,(int)Math.ceil(delta.length()/.13));
        for(int i=1;i<=steps && !isRemoved();i++) {
            Vec3 point=start.lerp(destination,(double)i/steps);
            if(!PursuitTraversal.segmentSafe(director,this,level,position(),point,traversalWater)) return;
            move(MoverType.SELF,point.subtract(position()));
            if(position().distanceToSqr(point)>.0009) return;
        }
    }
    public StalkerEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setMaxUpStep(1.0F);
        xpReward = 0;
        // The encounter owns movement and target selection.
    }
    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 48.0)
                .add(Attributes.MOVEMENT_SPEED, 0.34).add(Attributes.FOLLOW_RANGE, 64.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.90).add(Attributes.ATTACK_DAMAGE, 6.0);
    }
    @Override protected void registerGoals() { }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public boolean canChangeDimensions() { return false; }
    void setPhased(boolean phased) { setInvisible(phased); }
    // Avoid body pushing while vanished, but leave projectile hits, gravity and block collision intact.
    @Override public boolean isPushable() { return !isInvisible() && super.isPushable(); }
    @Override public void tick() {
        if (level().isClientSide) {
            Vec3 previous=position();
            super.tick();
            updateVisualTravel(position().subtract(previous));
            return;
        }
        if (level() instanceof ServerLevel serverLevel) {
            var director = Leshy.director(serverLevel.getServer());
            if (director == null || !director.canTraverseStalker(this)) { discard(); return; }
        }
        super.tick();
        if (level() instanceof ServerLevel serverLevel) {
            var director = Leshy.director(serverLevel.getServer());
            if (director == null || !director.canTraverseStalker(this)) discard();
        }
    }
}
