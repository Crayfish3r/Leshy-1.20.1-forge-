package com.makar.leshy.entity;

import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.ai.UtilityBrain;
import com.makar.leshy.ai.UtilityBrain.Intent;
import com.makar.leshy.director.DirectorPolicy;
import com.makar.leshy.director.HorrorDirector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.pathfinder.Path;
import java.util.UUID;
import java.util.Random;

/** Server-only, bounded encounter. No forced chunks, block changes or teleportation. */
public final class StalkerEncounter {
    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private final UUID targetId;
    private final boolean hunt, debug;
    private final UtilityBrain brain;
    private final boolean adaptive;
    private final long started;
    private long nextDecision, lastDecision, chaseTicks, commitUntil;
    private boolean revealed, lastVisible=true;
    private double followRadius=14, flankAngle;
    private int routeFailures;
    private final Random random;
    private StalkerState state = StalkerState.OBSERVING;
    private long entered, chaseDeadline, nextPath, nextAttack, lastProgress;
    private Vec3 progressPosition;
    private String ending = "";
    private int failedPaths;
    private final com.makar.leshy.resistance.EncounterResistance resistance;

    private StalkerEncounter(HorrorDirector director, StalkerEntity mob, ServerPlayer target,
                             DirectorPolicy.Kind kind, long now, Random random, UtilityBrain.Archetype profile, boolean debug) {
        this.director = director; this.mob = mob; this.level = target.serverLevel();
        this.targetId = target.getUUID(); this.hunt = kind == DirectorPolicy.Kind.HUNT;
        this.random = random; this.debug=debug; this.adaptive=HorrorConfig.AI_ENABLED.get();
        brain=new UtilityBrain(profile,random); started=now; lastDecision=now; nextDecision=now+decisionDelay();
        this.resistance = new com.makar.leshy.resistance.EncounterResistance(director,mob,level,director.flashier()); entered = now; lastProgress = now; progressPosition = mob.position();
        mob.syncVisualState(state);
        if(debug && hunt) { brain.commit(Intent.REVEAL); enter(StalkerState.MANIFESTING,now); }
    }
    public static StalkerEncounter prepare(HorrorDirector director, ServerPlayer target,
                                          DirectorPolicy.Kind kind, long now, Random random, UtilityBrain.Archetype profile, boolean debug) {
        ServerLevel level = target.serverLevel();
        StalkerEntity mob = StalkerRegistry.LESHY.get().create(level);
        if (mob == null) return null;
        int min = Math.min(HorrorConfig.SPAWN_MIN.get(), HorrorConfig.SPAWN_MAX.get());
        int max = Math.max(HorrorConfig.SPAWN_MIN.get(), HorrorConfig.SPAWN_MAX.get());
        for (int attempt = 0; attempt < HorrorConfig.SPAWN_ATTEMPTS.get(); attempt++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = min + random.nextDouble() * (max - min);
            BlockPos center = BlockPos.containing(target.getX() + Math.cos(angle)*distance,
                    target.getY(), target.getZ() + Math.sin(angle)*distance);
            for (int offset : new int[]{0,1,-1,2,-2,3,-3,4,-4,5,-5,6,-6}) {
                BlockPos feet = center.offset(0, offset, 0);
                if (!validFeet(director, level, mob, feet)) continue;
                if (level.getBrightness(LightLayer.BLOCK, feet.above()) >= HorrorConfig.DARK_LIGHT.get()) continue;
                Vec3 pos = Vec3.atBottomCenterOf(feet);
                if (visibleOrClose(level, pos, 16)) continue;
                mob.moveTo(pos.x, pos.y, pos.z, target.getYRot(), 0);
                return new StalkerEncounter(director, mob, target, kind, now, random, profile, debug);
            }
        }
        mob.discard(); return null;
    }
    private static boolean validFeet(HorrorDirector director, ServerLevel level, StalkerEntity mob, BlockPos feet) {
        if (feet.getY() <= level.getMinBuildHeight() || feet.getY()+3 >= level.getMaxBuildHeight()) return false;
        if (!loaded(level, feet, 1) || !director.permitsStalkerPosition(level, feet.getX()+0.5, feet.getZ()+0.5)) return false;
        if (!level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)) return false;
        Vec3 pos = Vec3.atBottomCenterOf(feet);
        AABB box = mob.getDimensions(mob.getPose()).makeBoundingBox(pos);
        return level.getWorldBorder().isWithinBounds(box) && level.noCollision(mob, box) && !level.containsAnyLiquid(box);
    }
    private static boolean loaded(ServerLevel level, BlockPos center, int margin) {
        return level.hasChunksAt(center.offset(-margin, -1, -margin), center.offset(margin, 3, margin));
    }
    /** Conservative cone test: don't spawn in front of another nearby player, even behind a wall.
     * No line-of-sight ray or chunk load required at spawn. */
    private static boolean visibleOrClose(ServerLevel level, Vec3 point, double minDistance) {
        for (ServerPlayer p : level.players()) {
            if (!p.isAlive() || p.isSpectator()) continue;
            Vec3 delta = point.add(0, 1.5, 0).subtract(p.getEyePosition());
            double sq = delta.lengthSqr();
            if (sq < minDistance*minDistance) return true;
            if (sq <= 64*64 && p.getLookAngle().dot(delta.normalize()) > 0.25) return true;
        }
        return false;
    }
    public StalkerState state() { return state; }
    public UUID targetId() { return targetId; }
    public StalkerEntity mob() { return mob; }
    public boolean targets(UUID id) { return targetId.equals(id); }
    public boolean spawn() { return level.addFreshEntity(mob); }
    public void discard() { mob.getNavigation().stop(); mob.discard(); }
    public String status() { return state + " target=" + targetId + " pos=" + mob.blockPosition().toShortString() + " | " + resistance.status()+" | "+brain.profile()+"/"+brain.intent(); }
    public boolean debug() { return debug; }
    public String intelligenceStatus() { return brain.status()+" adaptive="+adaptive+" chaseTicks="+chaseTicks+" debug="+debug; }
    public boolean banished() { return resistance.banished(); }
    public float resistanceDamage(net.minecraft.world.damagesource.DamageSource source,float amount,long now) {
        return resistance.damage(source,amount,now,state==StalkerState.RETREATING);
    }
    public String ending() { return ending; }
    private boolean finish(String reason) { ending = reason; discard(); return false; }
    private void enter(StalkerState next, long now) {
        if (next==StalkerState.OBSERVING || next==StalkerState.FOLLOWING) revealed=false;
        state = next; mob.syncVisualState(next); entered = now; nextPath = now; failedPaths = 0;
        lastProgress = now; progressPosition = mob.position(); mob.getNavigation().stop();
    }
    private void retreat(long now, String reason) {
        ending = reason; brain.commit(Intent.WITHDRAW); enter(StalkerState.RETREATING, now);
    }
    private boolean permitsHunt() { return hunt && (debug || director.huntAllowed()); }
    private long decisionDelay() {
        int a=HorrorConfig.AI_DECISION_MIN.get(),b=HorrorConfig.AI_DECISION_MAX.get();
        return Math.min(a,b)+random.nextInt(Math.abs(a-b)+1);
    }
    private void decide(ServerPlayer target,long now,double distance) {
        if(now<nextDecision || now<commitUntil || state==StalkerState.RETREATING || state==StalkerState.WINDUP || state==StalkerState.MANIFESTING) return;
        nextDecision=now+decisionDelay();
        Vec3 delta=mob.getEyePosition().subtract(target.getEyePosition());
        boolean visible=loadedRay(target.getEyePosition(),mob.getEyePosition()) && mob.hasLineOfSight(target);
        lastVisible=visible;
        boolean watched=visible && target.getLookAngle().dot(delta.normalize())>.68;
        int companions=0;
        double radius=HorrorConfig.GROUP_RADIUS.get();
        for(ServerPlayer p:level.players()) if(p!=target && p.distanceToSqr(target)<=radius*radius && director.validEncounterTarget(p)) companions++;
        var context=new UtilityBrain.Context(distance,visible,watched,companions,resistance.lightLevel(),resistance.pressureLevel(),
                mob.getHealth()/mob.getMaxHealth(),permitsHunt() && chaseTicks<HorrorConfig.CHASE_SECONDS.get()*20L,
                revealed,(now-started)/(HorrorConfig.AI_ENCOUNTER_LIMIT.get()*20.0),routeFailures>=4);
        brain.update(context,(now-lastDecision)/20.0,state==StalkerState.CHASING); lastDecision=now;
        Intent selected=brain.choose(context);
        if(selected==brain.intent() && ((state==StalkerState.CHASING && selected==Intent.CHASE)
                || (state==StalkerState.OBSERVING && (selected==Intent.WATCH || selected==Intent.FREEZE))
                || (state==StalkerState.FOLLOWING && (selected==Intent.SHADOW || selected==Intent.REPOSITION)))) return;
        applyIntent(selected,now);
    }
    private void applyIntent(Intent selected,long now) {
        brain.commit(selected);
        switch(selected) {
            case WATCH, FREEZE -> enter(StalkerState.OBSERVING,now);
            case SHADOW, REPOSITION -> {
                followRadius=selected==Intent.SHADOW?10+random.nextDouble()*8:16+random.nextDouble()*8;
                flankAngle=selected==Intent.SHADOW?0:(random.nextBoolean()?1:-1)*(.65+random.nextDouble()*.8);
                enter(StalkerState.FOLLOWING,now);
            }
            case REVEAL -> enter(StalkerState.MANIFESTING,now);
            case CHASE -> enter(revealed?StalkerState.CHASING:StalkerState.MANIFESTING,now);
            case WITHDRAW -> retreat(now,"utility withdrawal");
        }
    }
    /** Explicit OP tactic in a test encounter; safety and hard encounter limits still win. */
    public String debugIntent(Intent intent,long now) {
        if(!debug || !adaptive || state==StalkerState.RETREATING || !director.canTickStalker(mob)) return "Rejected: requires a live adaptive OP encounter";
        ServerPlayer target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target)) return "Rejected: target unavailable/protected";
        if((intent==Intent.CHASE || intent==Intent.REVEAL) && (!permitsHunt() || chaseTicks>=HorrorConfig.CHASE_SECONDS.get()*20L))
            return "Rejected: requires OP hunt with remaining chase budget";
        if(intent==Intent.CHASE && !revealed) intent=Intent.REVEAL;
        applyIntent(intent,now); commitUntil=now+100;
        return "OP tactic: "+intent+" | "+status();
    }
    private boolean loadedRay(Vec3 a,Vec3 b) {
        return level.hasChunksAt(BlockPos.containing(Math.min(a.x,b.x),Math.min(a.y,b.y),Math.min(a.z,b.z)),
                BlockPos.containing(Math.max(a.x,b.x),Math.max(a.y,b.y),Math.max(a.z,b.z)));
    }
    private boolean sees(ServerPlayer target) { return loadedRay(mob.getEyePosition(),target.getEyePosition()) && mob.hasLineOfSight(target); }
    public boolean tick(long now) {
        if (!mob.isAlive() || mob.isRemoved() || level.getEntity(mob.getUUID()) != mob) return finish("entity lost/dead");
        ServerPlayer target = level.getServer().getPlayerList().getPlayer(targetId);
        if (target == null || !director.validEncounterTarget(target)) return finish("target unavailable/protected");
        if (!director.canTickStalker(mob)) return finish("night/zone invalid");
        double distance = mob.distanceTo(target);
        if (distance > 72) return finish("target too far");
        if (state != StalkerState.RETREATING) {
            resistance.sample(now);
            if (resistance.enabled()) {
                if (resistance.repelled()) retreat(now,resistance.banished()?"collective banishment":"resistance threshold");
                else if (state==StalkerState.WINDUP && resistance.interruptsAttack()) {
                    enter(StalkerState.CHASING,now); nextAttack=now+36;
                }
            } else if (mob.getMaxHealth() - mob.getHealth() >= HorrorConfig.RETREAT_DAMAGE.get()) retreat(now,"damage threshold");
        }
        if (state == StalkerState.CHASING || state == StalkerState.WINDUP) {
            chaseTicks++;
            if (chaseTicks>=HorrorConfig.CHASE_SECONDS.get()*20L || (!adaptive && now>=chaseDeadline)) retreat(now,"chase timeout");
        }
        if(adaptive && state!=StalkerState.RETREATING && now-started>=HorrorConfig.AI_ENCOUNTER_LIMIT.get()*20L) retreat(now,"encounter timeout");
        if(adaptive) decide(target,now,distance);
        if (state != StalkerState.RETREATING) mob.getLookControl().setLookAt(target, 30F, 30F);
        long elapsed = now - entered;
        switch (state) {
            case OBSERVING -> {
                if (!adaptive && elapsed >= HorrorConfig.OBSERVE_SECONDS.get()*20L) enter(StalkerState.FOLLOWING, now);
            }
            case FOLLOWING -> {
                if (!adaptive && elapsed >= HorrorConfig.FOLLOW_SECONDS.get()*20L) {
                    if (permitsHunt()) enter(StalkerState.MANIFESTING, now);
                    else retreat(now, "stalk complete");
                } else if ((distance > followRadius+4 || distance < followRadius-4 || (adaptive && (brain.intent()==Intent.REPOSITION || !lastVisible))) && now >= nextPath) {
                    nextPath = now + 20;
                    // Follow behind without walking directly into melee range.
                    Vec3 delta = mob.position().subtract(target.position());
                    double angle=Math.atan2(delta.z,delta.x)+flankAngle;
                    Vec3 point=target.position().add(Math.cos(angle)*followRadius,0,Math.sin(angle)*followRadius);
                    if (!move(BlockPos.containing(point), HorrorConfig.WALK_SPEED.get(), false)) { failedPaths++;routeFailures++; }
                    else { failedPaths=0;routeFailures=0; }
                    if (failedPaths >= (adaptive?6:4)) retreat(now, "no follow route");
                    else if(adaptive && routeFailures>=4) nextDecision=now;
                } else if ((!adaptive || (brain.intent()!=Intent.REPOSITION && lastVisible)) && Math.abs(distance-followRadius)<=4) mob.getNavigation().stop();
            }
            case MANIFESTING -> {
                if (!permitsHunt()) retreat(now, "hunt phase ended");
                else if (elapsed >= HorrorConfig.MANIFEST_SECONDS.get()*20L) {
                    revealed=true; brain.commit(Intent.CHASE);
                    enter(StalkerState.CHASING, now); chaseDeadline = now + HorrorConfig.CHASE_SECONDS.get()*20L;
                    commitUntil=now+60;
                }
            }
            case CHASING -> {
                if (!permitsHunt()) { retreat(now, "hunt phase ended"); break; }
                if (distance <= 2.6 && now >= nextAttack && sees(target) && !resistance.interruptsAttack()) {
                    enter(StalkerState.WINDUP, now); mob.swing(InteractionHand.MAIN_HAND); break;
                }
                if (now >= nextPath) {
                    nextPath = now + 10;
                    if (!move(target.blockPosition(), HorrorConfig.CHASE_SPEED.get(), true)) { failedPaths++;routeFailures++; }
                    else { failedPaths=0;routeFailures=0; }
                    if (failedPaths >= 6) { retreat(now, "no chase route"); break; }
                }
                if (mob.position().distanceToSqr(progressPosition) >= 1) { progressPosition = mob.position(); lastProgress = now; }
                if (distance > 3 && now-lastProgress > 100) retreat(now, "stuck");
            }
            case WINDUP -> {
                if (!permitsHunt()) { retreat(now, "hunt phase ended"); break; }
                if (elapsed >= 12) {
                    if (distance <= 2.6 && sees(target) && !resistance.interruptsAttack() && director.validEncounterTarget(target)
                            && HorrorConfig.MELEE_DAMAGE.get() > 0)
                        target.hurt(level.damageSources().mobAttack(mob), HorrorConfig.MELEE_DAMAGE.get().floatValue());
                    // Death callbacks may have discarded this encounter synchronously.
                    if (mob.isRemoved() || !target.isAlive()) return finish("target died");
                    enter(StalkerState.CHASING, now); nextAttack = now+36;
                }
            }
            case RETREATING -> {
                if (elapsed >= HorrorConfig.RETREAT_SECONDS.get()*20L) return finish(ending);
                if (distance >= 24 && !visibleOrClose(level, mob.position(), 12)) return finish(ending);
                if (now >= nextPath) {
                    nextPath = now+20;
                    Vec3 away = mob.position().subtract(target.position());
                    double angle = Math.atan2(away.z,away.x) + (random.nextDouble()-.5)*1.5;
                    Vec3 dest = mob.position().add(Math.cos(angle)*12,0,Math.sin(angle)*12);
                    move(BlockPos.containing(dest), HorrorConfig.CHASE_SPEED.get(), false);
                }
            }
        }
        if (state==StalkerState.CHASING || state==StalkerState.FOLLOWING) {
            double speed=state==StalkerState.CHASING?HorrorConfig.CHASE_SPEED.get():HorrorConfig.WALK_SPEED.get();
            mob.getNavigation().setSpeedModifier(speed*resistance.speedMultiplier());
        }
        return true;
    }
    private boolean move(BlockPos dest, double speed, boolean exact) {
        if (!loaded(level, dest, 1) || !director.permitsStalkerPosition(level,dest.getX()+.5,dest.getZ()+.5)) {
            mob.getNavigation().stop(); return false;
        }
        // Bound search area to already loaded chunks. No ticket, getChunk or teleport.
        BlockPos from = mob.blockPosition();
        // Vanilla PathNavigation builds a search region around the mob, not merely the segment.
        // Its region reads non-loading chunks; the resulting nodes must all be loaded and permitted.
        if (from.distSqr(dest) > 64*64) { mob.getNavigation().stop(); return false; }
        Path path = mob.getNavigation().createPath(dest, exact ? 0 : 1);
        if (path == null || path.getNodeCount() == 0 || !path.canReach()) { mob.getNavigation().stop(); return false; }
        for (int i=0;i<path.getNodeCount();i++) {
            var node = path.getNode(i);
            BlockPos pos = new BlockPos(node.x,node.y,node.z);
            if (!loaded(level,pos,1) || !director.permitsStalkerPosition(level,node.x+.5,node.z+.5)) {
                mob.getNavigation().stop(); return false;
            }
        }
        return mob.getNavigation().moveTo(path,state==StalkerState.RETREATING?speed:speed*resistance.speedMultiplier());
    }
}
