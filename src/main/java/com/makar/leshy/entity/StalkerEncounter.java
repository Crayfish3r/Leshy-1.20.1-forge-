package com.makar.leshy.entity;

import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.ai.UtilityBrain;
import com.makar.leshy.ai.CombatPolicy;
import com.makar.leshy.ai.CombatPolicy.Attack;
import com.makar.leshy.ai.PredatorSenses;
import com.makar.leshy.ai.ParanormalBudget;
import com.makar.leshy.horror.CueKind;
import java.util.EnumSet;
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
import java.util.HashSet;
import java.util.Set;
import java.util.Random;

/** Server-only, bounded encounter. No forced chunks or block changes. Spatial shifts are bounded and validated. */
public final class StalkerEncounter {
    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private UUID targetId;
    private final PredatorSenses senses;
    private final Set<UUID> pursued=new HashSet<>();
    private int switches, searchStep;
    private long nextSwitch, lostSince=-1, nextLook, ambushUntil;
    private Vec3 tacticPoint;
    private boolean ambushArrived;
    private final boolean hunt, debug;
    private final UtilityBrain brain;
    private final boolean adaptive;
    private final long started;
    private long nextDecision, lastDecision, chaseTicks, commitUntil;
    private boolean revealed, lastVisible=true;
    private double followRadius=14, flankAngle;
    private int routeFailures;
    private final Random random;
    private final ParanormalBudget paranormal=new ParanormalBudget();
    private Intent paranormalAction;
    private long paranormalUntil;
    private Vec3 phaseDestination;
    private boolean everRevealed, discarded;
    private UUID provoker;
    private long retaliationUntil, retaliationLock;
    private final PursuitTraversal traversal;
    private Attack attack, previousAttack;
    private UUID attackTarget;
    private int strikeIndex, attacks, hits, detours;
    private long burstUntil, nextBurst, nextFlank, nextRecovery, nextAlternativePath;
    private BlockPos routeGoal;
    private long routeValidatedAt;
    private int routeSearches, routeReuses;
    private boolean runningBurst() {return HorrorConfig.ADVANCED_COMBAT.get() && lastTick<burstUntil && resistance.lightLevel()<.25 && resistance.pressureLevel()<.45;}
    private double chaseSpeed() { return CombatPolicy.speed(HorrorConfig.CHASE_SPEED.get()*HorrorConfig.PURSUIT_BOOST.get(),1,HorrorConfig.BURST_FACTOR.get(),runningBurst()); }
    public String combatStatus() { return "attack="+attack+" previous="+previousAttack+" attempts="+attacks+" hits="+hits+" burst="+runningBurst()+" detours="+detours+" pathSearches="+routeSearches+" pathReuses="+routeReuses+" "+traversal.status()+" "+intelligenceStatus(); }
    public boolean phased() { return paranormalAction==Intent.PHASE || paranormalAction==Intent.SHIFT; }
    public String paranormalStatus(long now) { return paranormal.status(now)+" active="+paranormalAction+" phased="+phased(); }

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
        brain=new UtilityBrain(profile,random); started=now;
        senses=new PredatorSenses(director,mob,level,random); senses.seed(target,now);
        pursued.add(targetId); nextSwitch=now+HorrorConfig.SWITCH_SECONDS.get()*20L; lastDecision=now; nextDecision=now+decisionDelay();
        this.resistance = new com.makar.leshy.resistance.EncounterResistance(director,mob,level,director.flashier()); entered = now; lastProgress = now; progressPosition = mob.position();
        traversal=new PursuitTraversal(director,mob,level);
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
    public void discard() {
        if(discarded)return;
        discarded=true;cancelParanormal();traversal.cancel();mob.getNavigation().stop();mob.discard();
    }
    public String status() { return state + " target=" + targetId + " pos=" + mob.blockPosition().toShortString() + " | " + resistance.status()+" | "+brain.profile()+"/"+brain.intent(); }
    public boolean debug() { return debug; }
    public String intelligenceStatus() { return brain.status()+" adaptive="+adaptive+" chaseTicks="+chaseTicks+" debug="+debug+" retaliationTicks="+Math.max(0,retaliationUntil-lastTick)+" pathFailures="+routeFailures; }
    public String memoryStatus(long now) { return senses.status(targetId,now)+" switches="+switches+" searchStep="+searchStep+" waypoint="+(tacticPoint==null?"-":BlockPos.containing(tacticPoint).toShortString()); }
    public void noise(ServerPlayer p,Vec3 origin,double radius,long now,String source) {
        if(adaptive && state!=StalkerState.RETREATING) senses.noise(p,origin,radius,now,source);
    }
    public void forget(UUID id) { senses.forget(id); }
    public boolean banished() { return resistance.banished(); }
    public float resistanceDamage(net.minecraft.world.damagesource.DamageSource source,float amount,long now) {
        provoke(source,amount);
        return resistance.damage(source,amount,now,state==StalkerState.RETREATING);
    }
    /** Called even during vanilla hurt immunity; no damage or state transition in the event callback. */
    public void provoke(net.minecraft.world.damagesource.DamageSource source,float amount) {
        if(HorrorConfig.RETALIATION.get() && state!=StalkerState.RETREATING && amount>0
                && source.getEntity() instanceof ServerPlayer p && p.serverLevel()==level
                && source.getDirectEntity()==p && director.validEncounterTarget(p) && p.distanceToSqr(mob)<=36 && sees(p))
            provoker=p.getUUID();
    }
    public String ending() { return ending; }
    private boolean finish(String reason) { ending = reason; discard(); return false; }
    private void enter(StalkerState next, long now) {
        cancelParanormal(); traversal.cancel();
        if(next!=StalkerState.WINDUP) {attack=null;attackTarget=null;strikeIndex=0;}
        if(next!=StalkerState.CHASING && next!=StalkerState.WINDUP) burstUntil=0;
        mob.syncCombat(attack,0);
        if (next==StalkerState.OBSERVING || next==StalkerState.FOLLOWING) revealed=false;
        state = next; tacticPoint=null; ambushArrived=false; mob.syncVisualState(next); entered = now; nextPath = now; failedPaths = 0;
        lastProgress = now; progressPosition = mob.position(); nextRecovery=now+50; routeGoal=null; mob.getNavigation().stop();
    }
    private void retreat(long now, String reason) {
        ending = reason; brain.commit(Intent.WITHDRAW); enter(StalkerState.RETREATING, now);
    }
    private boolean permitsHunt() { return (hunt && (debug || director.huntAllowed())) || retaliationUntil>lastTick; }
    private long lastTick;
    private void respondToHit(long now) {
        UUID attacker=provoker; provoker=null;
        if(attacker==null || state==StalkerState.RETREATING || resistance.repelled() || !HorrorConfig.RETALIATION.get()
                || chaseTicks>=HorrorConfig.CHASE_SECONDS.get()*20L) return;
        ServerPlayer p=level.getServer().getPlayerList().getPlayer(attacker);
        if(p==null || p.serverLevel()!=level || !director.validEncounterTarget(p) || p.distanceToSqr(mob)>64 || !sees(p)) return;
        if(!p.getUUID().equals(targetId)) {
            if(now<retaliationLock) return;
            switchTarget(p,now,true);retaliationLock=now+60;
        }
        senses.confirmHit(p,now); lastVisible=true; lostSince=-1;
        retaliationUntil=Math.max(retaliationUntil,now+HorrorConfig.RETALIATION_SECONDS.get()*20L);
        // Preserve suppression and chase budget; no free hit or restart of an existing windup.
        if(state!=StalkerState.WINDUP && state!=StalkerState.CHASING) {
            revealed=true; everRevealed=true; brain.commit(Intent.CHASE); enter(StalkerState.CHASING,now);
            nextAttack=Math.max(nextAttack,now+12); chaseDeadline=now+HorrorConfig.CHASE_SECONDS.get()*20L;
        }
        commitUntil=Math.max(commitUntil,Math.min(retaliationUntil,now+160));
    }
    private long decisionDelay() {
        int a=HorrorConfig.AI_DECISION_MIN.get(),b=HorrorConfig.AI_DECISION_MAX.get();
        return Math.min(a,b)+random.nextInt(Math.abs(a-b)+1);
    }
    private void decide(ServerPlayer target,long now,double distance,PredatorSenses.Contact contact) {
        // A live chase is a commitment, not an idle lottery. Light/fire may force a tactical change.
        if(state==StalkerState.CHASING && lastVisible && permitsHunt() && distance<32
                && resistance.lightLevel()<.55 && resistance.pressureLevel()<.70) return;
        if(state==StalkerState.CHASING && lastVisible && lastTick<retaliationUntil && !resistance.interruptsAttack()) return;
        if(traversal.active() || now<nextDecision || now<commitUntil || state==StalkerState.RETREATING || state==StalkerState.WINDUP || state==StalkerState.MANIFESTING) return;
        if(brain.intent()==Intent.AMBUSH && ambushArrived && now<ambushUntil && resistance.pressureLevel()<.5) return;
        nextDecision=now+decisionDelay();
        boolean visible=lastVisible;
        boolean watched=visible && target.getLookAngle().dot(mob.getEyePosition().subtract(target.getEyePosition()).normalize())>.68;
        int companions=0;
        double radius=HorrorConfig.GROUP_RADIUS.get();
        // Group composition is inferred only from visible contacts, not through walls.
        for(ServerPlayer p:level.players()) if(p!=target && senses.visible(p.getUUID()) && contact!=null
                && senses.contact(p.getUUID())!=null && senses.contact(p.getUUID()).point().distanceToSqr(contact.point())<=radius*radius) companions++;
        var context=new UtilityBrain.Context(distance,visible,watched,companions,resistance.lightLevel(),resistance.pressureLevel(),
                mob.getHealth()/mob.getMaxHealth(),permitsHunt() && chaseTicks<HorrorConfig.CHASE_SECONDS.get()*20L,
                revealed,(now-started)/(HorrorConfig.AI_ENCOUNTER_LIMIT.get()*20.0),routeFailures>=4,
                contact!=null && contact.fresh(now),contact!=null && contact.velocity().lengthSqr()>.0025);
        brain.update(context,(now-lastDecision)/20.0,state==StalkerState.CHASING); lastDecision=now;
        var abilities=availableAbilities(now,false,contact);
        Intent selected=brain.choose(context,abilities);
        if(isParanormal(selected)) {
            if(!beginParanormal(selected,now,false,contact)) { paranormal.reject(now); nextDecision=now+60; }
            return;
        }
        if(selected==brain.intent() && ((state==StalkerState.CHASING && selected==Intent.CHASE)
                || (state==StalkerState.OBSERVING && (selected==Intent.WATCH || selected==Intent.FREEZE))
                || (state==StalkerState.FOLLOWING && (selected==Intent.SHADOW || selected==Intent.REPOSITION
                    || selected==Intent.SEARCH || selected==Intent.AMBUSH || selected==Intent.INTERCEPT)))) return;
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
            case SEARCH, AMBUSH, INTERCEPT -> {
                enter(StalkerState.FOLLOWING,now);
                searchStep=0; commitUntil=now+40;
                if(selected==Intent.AMBUSH) ambushUntil=now+HorrorConfig.AMBUSH_SECONDS.get()*20L;
            }
            case REVEAL -> enter(StalkerState.MANIFESTING,now);
            case CHASE -> enter(revealed?StalkerState.CHASING:StalkerState.MANIFESTING,now);
            case WITHDRAW -> retreat(now,"utility withdrawal");
            case PHASE, SHIFT, DOUBLE, FEINT, ECHO -> throw new IllegalArgumentException("Paranormal intent must be validated");
        }
    }
    private double targetScore(ServerPlayer p,PredatorSenses.Contact clue,long now) {
        if(clue==null || !clue.fresh(now)) return 0;
        boolean visible=senses.visible(p.getUUID());
        double score=clue.confidence(now)+.25*Math.max(0,1-mob.position().distanceTo(clue.point())/40)
                +(clue.source().equals("gunshot")?.15:0);
        if(visible) {
            int nearby=0;
            double radius=HorrorConfig.GROUP_RADIUS.get();
            for(ServerPlayer other:level.players()) {
                if(other==p || !senses.visible(other.getUUID())) continue;
                var seen=senses.contact(other.getUUID());
                if(seen!=null && seen.point().distanceToSqr(clue.point())<=radius*radius) nearby++;
            }
            // Infer vulnerability only when the player is actually perceived.
            score+=.20+.28*(1-p.getHealth()/Math.max(1,p.getMaxHealth()))+.24/(1+nearby);
        }
        return score;
    }
    private ServerPlayer candidate(ServerPlayer current,long now) {
        if(paranormalAction!=null || !adaptive || now<retaliationUntil || now%5!=0 || now<commitUntil || now<nextSwitch || switches>=HorrorConfig.MAX_SWITCHES.get() || state==StalkerState.WINDUP || state==StalkerState.RETREATING || state==StalkerState.MANIFESTING) return null;
        double baseline=targetScore(current,senses.contact(targetId),now)+.18;
        ServerPlayer best=null;
        for(ServerPlayer p:level.players()) {
            if(p==current || pursued.contains(p.getUUID()) || p.distanceToSqr(mob)>64*64) continue;
            PredatorSenses.Contact clue=senses.contact(p.getUUID());
            if(clue==null || !clue.fresh(now) || !director.canRetarget(p,debug)) continue;
            double score=targetScore(p,clue,now);
            if(score>baseline) { baseline=score;best=p; }
        }
        return best;
    }
    private void switchTarget(ServerPlayer p,long now,boolean manual) {
        UUID old=targetId; targetId=p.getUUID(); pursued.add(targetId); switches++;
        if(manual) senses.seed(p,now);
        lostSince=-1; routeFailures=0; searchStep=0; lastVisible=false;
        nextSwitch=now+HorrorConfig.SWITCH_SECONDS.get()*20L;
        // Keep attack/encounter budgets and resistance; cancel any pending strike.
        nextAttack=Math.max(nextAttack,now+36); applyIntent(Intent.SHADOW,now); commitUntil=now+40;
        director.targetChanged(old,p,debug);
    }
    public String debugRetarget(ServerPlayer p,long now) {
        if(!debug || !adaptive || state==StalkerState.RETREATING || !director.canTickStalker(mob)
                || !director.validEncounterTarget(p) || p.serverLevel()!=level || p.distanceToSqr(mob)>64*64) return "Rejected: requires a live adaptive OP encounter and eligible nearby target";
        if(p.getUUID().equals(targetId)) return "Already targeting player";
        switchTarget(p,now,true); return status();
    }
    /** Explicit OP tactic in a test encounter; safety and hard encounter limits still win. */
    public String debugIntent(Intent intent,long now) {
        if(!debug || !adaptive || state==StalkerState.RETREATING || !director.canTickStalker(mob)) return "Rejected: requires a live adaptive OP encounter";
        if(isParanormal(intent)) {
            var contact=senses.contact(targetId);
            return beginParanormal(intent,now,true,contact)?"OP paranormal: "+intent+" | "+paranormalStatus(now):"Rejected: ability disabled, active, suppressed, unsafe or no valid position";
        }
        ServerPlayer target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target)) return "Rejected: target unavailable/protected";
        if((intent==Intent.CHASE || intent==Intent.REVEAL) && (!permitsHunt() || chaseTicks>=HorrorConfig.CHASE_SECONDS.get()*20L))
            return "Rejected: requires OP hunt with remaining chase budget";
        if((intent==Intent.AMBUSH || intent==Intent.INTERCEPT) && !permitsHunt()) return "Rejected: requires OP hunt";
        if((intent==Intent.SEARCH || intent==Intent.AMBUSH || intent==Intent.INTERCEPT) && senses.contact(targetId)==null) return "Rejected: no remembered evidence";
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
        lastTick=now;
        if (!mob.isAlive() || mob.isRemoved() || level.getEntity(mob.getUUID()) != mob) return finish("entity lost/dead");
        if (!director.canTickStalker(mob)) return finish("night/zone invalid");
        ServerPlayer target = level.getServer().getPlayerList().getPlayer(targetId);
        if (target == null || !director.validEncounterTarget(target)) return finish("target unavailable/protected");
        resistance.sample(now);
        respondToHit(now);
        target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target)) return finish("target unavailable/protected");
        if(adaptive && state!=StalkerState.RETREATING) {
            senses.sample(now,targetId);
            lastVisible=senses.visible(targetId);
            // At melee range do not wait for the next five-tick sensor batch.
            if(!lastVisible && mob.distanceToSqr(target)<=36 && senses.see(target)) {
                senses.confirmSight(target,now,"close sight");lastVisible=true;
            }
            if(state!=StalkerState.RETREATING) {
                ServerPlayer alternative=candidate(target,now);
                if(alternative!=null) { switchTarget(alternative,now,false);target=alternative;lastVisible=senses.visible(targetId); }
            }
        }
        PredatorSenses.Contact contact=adaptive?senses.contact(targetId):null;
        Vec3 known=adaptive?(contact==null?null:contact.point()):target.position();
        double distance=known==null?64:mob.position().distanceTo(known);
        if(!adaptive && distance>72) return finish("target too far");
        if(adaptive && state!=StalkerState.RETREATING) {
            if(lastVisible) lostSince=-1;
            else if(lostSince<0) lostSince=now;
            if(known==null || (!lastVisible && now-lostSince>=HorrorConfig.SEARCH_SECONDS.get()*20L)) retreat(now,"lost trail");
        }
        if (state != StalkerState.RETREATING) {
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
        if(paranormalAction!=null && tickParanormal(now,known)) return true;
        // Give the last seen route time to pass doors/ledges before switching to search.
        if(adaptive && state==StalkerState.CHASING && !lastVisible && now>=commitUntil && now>=retaliationUntil
                && !traversal.active() && lostSince>=0 && now-lostSince>=120) applyIntent(Intent.SEARCH,now);
        if(adaptive && state!=StalkerState.RETREATING && state!=StalkerState.WINDUP && state!=StalkerState.MANIFESTING
                && state!=StalkerState.CHASING && lastVisible && distance<5 && permitsHunt()
                && !resistance.interruptsAttack() && now>=nextAttack && chaseTicks<HorrorConfig.CHASE_SECONDS.get()*20L) {
            applyIntent(revealed?Intent.CHASE:Intent.REVEAL,now); commitUntil=now+100;
        }
        if(adaptive) decide(target,now,distance,contact);
        if(paranormalAction!=null) return true; // new ability owns this tick
        if (state != StalkerState.RETREATING) {
            if(!adaptive) mob.getLookControl().setLookAt(target,30F,30F);
            else if(known!=null && (lastVisible || state==StalkerState.WINDUP || now>=nextLook)) {
                Vec3 look=known.add(0,1.3,0);
                if(!lastVisible && state!=StalkerState.WINDUP) {
                    double angle=random.nextDouble()*Math.PI*2;
                    look=look.add(Math.cos(angle)*3,0,Math.sin(angle)*3);nextLook=now+20;
                }
                mob.getLookControl().setLookAt(look.x,look.y,look.z,30F,30F);
            }
        }
        long elapsed = now - entered;
        switch (state) {
            case OBSERVING -> {
                if (!adaptive && elapsed >= HorrorConfig.OBSERVE_SECONDS.get()*20L) enter(StalkerState.FOLLOWING, now);
            }
            case FOLLOWING -> {
                if(known!=null && !resistance.interruptsAttack() && resistance.lightLevel()<.55) {
                    if(traversal.tickJump(now) || traversal.climb(known)) {lastProgress=now;mob.syncCombat(null,traversal.motion());break;}
                    if(traversal.openDoor(known,now)) nextPath=now;
                    if(failedPaths>=2 && now>=nextRecovery && traversal.jump(known,now)) {nextRecovery=now+25;mob.syncCombat(null,traversal.motion());break;}
                } else traversal.cancel();
                mob.syncCombat(null,0);
                if(adaptive && (brain.intent()==Intent.SEARCH || brain.intent()==Intent.AMBUSH || brain.intent()==Intent.INTERCEPT)) {
                    tacticalMove(contact,now); break;
                }
                if (!adaptive && elapsed >= HorrorConfig.FOLLOW_SECONDS.get()*20L) {
                    if (permitsHunt()) enter(StalkerState.MANIFESTING, now);
                    else retreat(now, "stalk complete");
                } else if ((distance > followRadius+4 || distance < followRadius-4 || (adaptive && (brain.intent()==Intent.REPOSITION || !lastVisible))) && now >= nextPath) {
                    nextPath = now + 20;
                    // Follow behind without walking directly into melee range.
                    Vec3 delta = mob.position().subtract(known);
                    double angle=Math.atan2(delta.z,delta.x)+flankAngle;
                    Vec3 point=known.add(Math.cos(angle)*followRadius,0,Math.sin(angle)*followRadius);
                    if (!move(BlockPos.containing(point), HorrorConfig.WALK_SPEED.get(), false)) { failedPaths++;routeFailures++; }
                    else { failedPaths=0;routeFailures=0; }
                    if (failedPaths >= (adaptive?6:4)) retreat(now, "no follow route");
                    else if(adaptive && routeFailures>=4) nextDecision=now;
                } else if ((!adaptive || (brain.intent()!=Intent.REPOSITION && lastVisible)) && Math.abs(distance-followRadius)<=4) mob.getNavigation().stop();
            }
            case MANIFESTING -> {
                if (!permitsHunt()) retreat(now, "hunt phase ended");
                else if(adaptive && !lastVisible && !debug && elapsed>=HorrorConfig.MANIFEST_SECONDS.get()*20L) applyIntent(Intent.SEARCH,now);
                else if (elapsed >= HorrorConfig.MANIFEST_SECONDS.get()*20L) {
                    revealed=true; everRevealed=true; brain.commit(Intent.CHASE);
                    enter(StalkerState.CHASING, now); chaseDeadline = now + HorrorConfig.CHASE_SECONDS.get()*20L;
                    commitUntil=now+60;
                }
            }
            case CHASING -> {
                if (!permitsHunt()) { retreat(now, "hunt phase ended"); break; }
                boolean clear=sees(target);
                boolean advanced=HorrorConfig.ADVANCED_COMBAT.get();
                double liveDistance=mob.distanceTo(target);
                if(advanced && clear && (!adaptive || lastVisible) && now>=nextBurst && liveDistance>5 && liveDistance<22
                        && resistance.lightLevel()<.20 && resistance.pressureLevel()<.35 && mob.onGround()) {
                    burstUntil=now+HorrorConfig.BURST_TICKS.get();nextBurst=now+HorrorConfig.BURST_COOLDOWN.get();
                }
                if(!clear || resistance.lightLevel()>=.25 || resistance.pressureLevel()>=.45) burstUntil=0;
                if(known!=null && advanced && resistance.lightLevel()<.55 && !resistance.interruptsAttack()) {
                    if(traversal.tickJump(now) || (!(mob.isInWater() && clear && liveDistance<=3.0 && now>=nextAttack) && traversal.climb(known))) {
                        if(mob.position().distanceToSqr(progressPosition)>=.36){progressPosition=mob.position();lastProgress=now;}
                        mob.syncCombat(null,traversal.motion());break;
                    }
                } else traversal.cancel();
                if(known!=null && traversal.openDoor(known,now)) nextPath=now;
                if(now>=nextAttack && clear && !resistance.interruptsAttack() && director.validEncounterTarget(target)) {
                    Attack chosen=advanced?CombatPolicy.choose(liveDistance,mob.onGround() && resistance.lightLevel()<.35,
                            now<retaliationUntil,visibleGroup(target),previousAttack,random):Attack.SLASH;
                    if(CombatPolicy.canStart(chosen,liveDistance,true,false,mob.onGround()) && startAttack(chosen,target,now,false)) break;
                }
                if (now >= nextPath) {
                    nextPath = now + 8;
                    if(clear && liveDistance<2.0) {mob.getNavigation().stop();break;}
                    boolean routed=false;
                    if(known!=null) {
                        // Prefer a short lateral path under strong illumination rather than walking straight down the beam.
                        if(advanced && lastVisible && resistance.lightLevel()>=.35 && now>=nextFlank && liveDistance>4) {
                            nextFlank=now+40;
                            Vec3 delta=known.subtract(mob.position());Vec3 side=new Vec3(-delta.z,0,delta.x).normalize().scale(random.nextBoolean()?4:-4);
                            routed=move(BlockPos.containing(mob.position().add(side).add(delta.normalize().scale(2))),chaseSpeed(),false);
                            if(routed){detours++;nextPath=now+20;}
                        }
                        if(!routed) routed=move(BlockPos.containing(known),chaseSpeed(),true);
                        if(advanced && (!routed || now-lastProgress>24) && failedPaths>=1) {
                            BlockPos ladder=traversal.ladderNear(known);
                            if(ladder!=null && !routed) routed=move(ladder,chaseSpeed(),true);
                            if(!routed && resistance.lightLevel()<.25 && !resistance.interruptsAttack() && traversal.jump(known,now)) {mob.syncCombat(null,traversal.motion());break;}
                        }
                    }
                    if (!routed) { failedPaths++;routeFailures++; }
                    else { failedPaths=0;routeFailures=Math.max(0,routeFailures-1); }
                    if (failedPaths>=12 && !clear) {if(adaptive && contact!=null) applyIntent(Intent.SEARCH,now);else retreat(now,"no chase route");break;}
                }
                if (mob.position().distanceToSqr(progressPosition)>=.36) {progressPosition=mob.position();lastProgress=now;}
                if (distance>3 && now-lastProgress>50 && now>=nextRecovery && known!=null && advanced && resistance.lightLevel()<.25) {
                    nextRecovery=now+25;
                    if(traversal.jump(known,now)) {lastProgress=now;mob.syncCombat(null,traversal.motion());break;}
                    // Do not keep refreshing the same stuck vanilla route forever.
                    mob.getNavigation().stop();nextPath=now;routeFailures++;
                    // Select one intermediate point to escape a dead-end; do not fight the new path every tick.
                    Vec3 delta=known.subtract(mob.position());Vec3 side=new Vec3(-delta.z,0,delta.x).normalize().scale(random.nextBoolean()?3:-3);
                    if(move(BlockPos.containing(mob.position().add(side).add(delta.normalize().scale(1.5))),chaseSpeed(),false)) {detours++;nextPath=now+20;}
                    if(now-lastProgress>180 && !clear) {if(adaptive && contact!=null) applyIntent(Intent.SEARCH,now);else retreat(now,"stuck");}
                    else if(now-lastProgress>180) {lastProgress=now;failedPaths=Math.max(2,failedPaths);}
                }
                mob.syncCombat(null,runningBurst()?1:0);
            }
            case WINDUP -> {
                if(!permitsHunt()) {retreat(now,"hunt phase ended");break;}
                if(attack==null || !target.getUUID().equals(attackTarget) || resistance.interruptsAttack()) {enter(StalkerState.CHASING,now);nextAttack=now+25;break;}
                if(attack!=Attack.LUNGE && mob.isInWater() && traversal.holdWater()) mob.syncCombat(attack,4);
                // Lunge has a visible preparation and then physical movement, never remote damage.
                if(attack==Attack.LUNGE && elapsed>=6 && elapsed<attack.first && !resistance.interruptsAttack()) {
                    if(resistance.lightLevel()>=.35) traversal.cancel();
                    if(traversal.tickJump(now)) mob.syncCombat(attack,traversal.motion());
                    else if(now>=nextPath && sees(target)) {
                        nextPath=now+5;
                        if(target.distanceTo(mob)>3.4 && resistance.lightLevel()<.25 && traversal.jump(target.position(),now)) mob.syncCombat(attack,traversal.motion());
                        else move(target.blockPosition(),chaseSpeed()*1.25,true);
                    }
                }
                int strike=attack.strike(strikeIndex);
                // A short tracking step for claws or between combo swings; the heavy swing is stationary and readable.
                if((attack==Attack.SLASH || attack==Attack.COMBO) && strike>0 && elapsed<strike-2
                        && now>=nextPath && sees(target) && mob.distanceTo(target)>1.8) {
                    nextPath=now+4;move(target.blockPosition(),chaseSpeed()*.85,true);
                }
                if(strike>0 && elapsed==strike-2) mob.getNavigation().stop();
                if(strike>0 && elapsed>=strike) {
                    strikeIndex++;mob.getNavigation().stop();traversal.cancel();mob.syncCombat(attack,0);
                    if(strikeIndex==2) mob.swing(InteractionHand.MAIN_HAND);
                    if(mob.distanceTo(target)<=attack.hitRange && sees(target) && !resistance.interruptsAttack()
                            && director.validEncounterTarget(target) && HorrorConfig.MELEE_DAMAGE.get()>0) {
                        boolean hit=target.hurt(level.damageSources().mobAttack(mob),(float)(HorrorConfig.MELEE_DAMAGE.get()*attack.damage));
                        if(mob.isRemoved() || !target.isAlive()) return finish("target died");
                        if(hit) {hits++;if(attack==Attack.HEAVY) target.knockback(.75,mob.getX()-target.getX(),mob.getZ()-target.getZ());}
                    }
                }
                if(elapsed>=attack.duration) {int recovery=attack.recovery;enter(StalkerState.CHASING,now);nextAttack=now+recovery;}
            }
            case RETREATING -> {
                if (elapsed >= HorrorConfig.RETREAT_SECONDS.get()*20L) return finish(ending);
                if (distance >= 24 && !visibleOrClose(level, mob.position(), 12)) return finish(ending);
                if (now >= nextPath) {
                    nextPath = now+20;
                    Vec3 away = known==null?mob.getLookAngle().scale(-1):mob.position().subtract(known);
                    double angle = Math.atan2(away.z,away.x) + (random.nextDouble()-.5)*1.5;
                    Vec3 dest = mob.position().add(Math.cos(angle)*12,0,Math.sin(angle)*12);
                    move(BlockPos.containing(dest), HorrorConfig.CHASE_SPEED.get(), false);
                }
            }
        }
        if (state==StalkerState.CHASING || state==StalkerState.FOLLOWING) {
            double speed=state==StalkerState.CHASING?chaseSpeed():HorrorConfig.WALK_SPEED.get();
            mob.getNavigation().setSpeedModifier(speed*resistance.speedMultiplier());
        }
        return !mob.isRemoved() && mob.isAlive();
    }
    private boolean visibleGroup(ServerPlayer target) {
        double radius=HorrorConfig.GROUP_RADIUS.get();
        for(ServerPlayer p:level.players()) if(p!=target && director.validEncounterTarget(p)
                && p.distanceToSqr(target)<=radius*radius && senses.visible(p.getUUID())) return true;
        return false;
    }
    private boolean startAttack(Attack chosen,ServerPlayer target,long now,boolean manual) {
        if(!permitsHunt() || state!=StalkerState.CHASING || traversal.active() || phased() || !director.validEncounterTarget(target)
                || (!manual && now<nextAttack) || !CombatPolicy.canStart(chosen,mob.distanceTo(target),sees(target),resistance.interruptsAttack(),mob.onGround())) return false;
        attack=chosen;previousAttack=chosen;attackTarget=targetId;strikeIndex=0;attacks++;
        enter(StalkerState.WINDUP,now);mob.syncCombat(attack,0);mob.swing(InteractionHand.MAIN_HAND);return true;
    }
    public String debugAttack(Attack chosen,long now) {
        if(!debug || !director.canTickStalker(mob) || !HorrorConfig.ADVANCED_COMBAT.get() || !permitsHunt()
                || state==StalkerState.RETREATING || state==StalkerState.WINDUP || resistance.repelled()
                || chaseTicks>=HorrorConfig.CHASE_SECONDS.get()*20L) return "Rejected: requires a live OP hunt with remaining chase budget";
        ServerPlayer target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target) || !CombatPolicy.canStart(chosen,mob.distanceTo(target),sees(target),resistance.interruptsAttack(),mob.onGround())) return "Rejected: target out of reach, obstructed or suppression active";
        if(state!=StalkerState.CHASING) {revealed=true;everRevealed=true;brain.commit(Intent.CHASE);enter(StalkerState.CHASING,now);chaseDeadline=now+HorrorConfig.CHASE_SECONDS.get()*20L;}
        return startAttack(chosen,target,now,true)?"OP attack: "+chosen:"Rejected: attack unavailable";
    }
    public String debugMovement(boolean jump,long now) {
        if(!debug || state!=StalkerState.CHASING || !director.canTickStalker(mob) || !permitsHunt()
                || !HorrorConfig.ADVANCED_COMBAT.get() || resistance.lightLevel()>=.25 || resistance.pressureLevel()>=.45
                || resistance.repelled() || chaseTicks>=HorrorConfig.CHASE_SECONDS.get()*20L)
            return "Rejected: requires a live unsuppressed OP chase";
        ServerPlayer target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target))return "Rejected: target unavailable/protected";
        if(jump) {
            var contact=senses.contact(targetId);
            Vec3 known=sees(target)?target.position():contact==null?null:contact.point();
            if(known==null || !traversal.jump(known,now,true))return "Rejected: no safe jump landing/corridor or not grounded";
            mob.syncCombat(null,traversal.motion());return "OP jump: "+traversal.status();
        }
        if(!sees(target) || !mob.onGround())return "Rejected: no line of sight or not grounded";
        burstUntil=now+HorrorConfig.BURST_TICKS.get();nextBurst=now+HorrorConfig.BURST_COOLDOWN.get();
        mob.syncCombat(null,1);return "OP burst: "+combatStatus();
    }
    public String traversalStatus() {return traversal.status();}
    public String debugTraversal(String action,long now) {
        if(!debug || state!=StalkerState.CHASING || !director.canTickStalker(mob) || !permitsHunt()
                || resistance.interruptsAttack() || resistance.repelled() || resistance.lightLevel()>=.25
                || chaseTicks>=HorrorConfig.CHASE_SECONDS.get()*20L) return "Rejected: requires a live unsuppressed OP chase";
        ServerPlayer target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target))return "Rejected: target unavailable/protected";
        var clue=senses.contact(targetId);
        Vec3 known=sees(target)?target.position():clue==null?null:clue.point();
        if(known==null)return "Rejected: no known target position";
        boolean ok=action.equals("door")?traversal.openDoor(known,now,true):action.equals("swim")?mob.isInWater()&&traversal.climb(known):traversal.tryMove(known,now,true,action);
        if(!ok)return "Rejected: no valid physical obstacle/route, feature disabled or already traversing";
        mob.syncCombat(null,traversal.motion());return "OP traversal: "+action+" | "+traversal.status();
    }
    private static boolean isParanormal(Intent i) {
        return i==Intent.PHASE || i==Intent.SHIFT || i==Intent.DOUBLE || i==Intent.FEINT || i==Intent.ECHO;
    }
    private EnumSet<Intent> availableAbilities(long now,boolean manual,PredatorSenses.Contact contact) {
        var result=EnumSet.noneOf(Intent.class);
        if(!adaptive || !HorrorConfig.PARANORMAL_ENABLED.get() || paranormalAction!=null
                || state==StalkerState.RETREATING || state==StalkerState.WINDUP || state==StalkerState.MANIFESTING
                || resistance.repelled() || resistance.banished() || resistance.lightLevel()>=.20 || resistance.pressureLevel()>=.45
                || (!resistance.enabled() && mob.getMaxHealth()-mob.getHealth()>=HorrorConfig.RETREAT_DAMAGE.get())
                || !paranormal.available(now,HorrorConfig.ABILITY_LIMIT.get(),manual)) return result;
        boolean hidden=!visibleOrClose(level,mob.position(),12) && darkAt(mob.position());
        if(hidden && state!=StalkerState.CHASING) {
            if(HorrorConfig.PHASE_ENABLED.get()) result.add(Intent.PHASE);
            if(HorrorConfig.SHIFT_ENABLED.get() && contact!=null && contact.fresh(now)) result.add(Intent.SHIFT);
        }
        if(HorrorConfig.PSYCHOLOGICAL_ENABLED.get()) {
            if(HorrorConfig.DOUBLE_ENABLED.get() && HorrorConfig.SILHOUETTES.get()) result.add(Intent.DOUBLE);
            if(HorrorConfig.ECHO_ENABLED.get()) result.add(Intent.ECHO);
        }
        if(HorrorConfig.FEINT_ENABLED.get() && permitsHunt() && everRevealed && contact!=null && contact.fresh(now)
                && chaseTicks<HorrorConfig.CHASE_SECONDS.get()*20L) result.add(Intent.FEINT);
        return result;
    }
    private boolean darkAt(Vec3 p) {
        BlockPos feet=BlockPos.containing(p);
        return loaded(level,feet,1) && level.getBrightness(LightLayer.BLOCK,feet.above())<HorrorConfig.DARK_LIGHT.get();
    }
    private boolean shiftSafe(Vec3 dest) {
        if(dest==null || !darkAt(dest) || !validFeet(director,level,mob,BlockPos.containing(dest))
                || visibleOrClose(level,dest,16) || visibleOrClose(level,mob.position(),12)) return false;
        Vec3 from=mob.position(); double distance=from.distanceTo(dest);
        if(distance<6 || distance>HorrorConfig.SHIFT_RANGE.get() || !loadedRay(from,dest)) return false;
        // The entire displacement must remain in permitted territory, even through solid walls.
        int steps=(int)Math.ceil(distance*2);
        for(int i=0;i<=steps;i++) {
            Vec3 p=from.add(dest.subtract(from).scale(i/(double)steps));
            if(!director.permitsStalkerPosition(level,p.x,p.z)) return false;
        }
        return true;
    }
    private Vec3 findShift(PredatorSenses.Contact contact) {
        Vec3 known=contact.point();
        for(int i=0;i<16;i++) {
            double a=random.nextDouble()*Math.PI*2, d=16+random.nextDouble()*10;
            BlockPos center=BlockPos.containing(known.add(Math.cos(a)*d,0,Math.sin(a)*d));
            for(int dy:new int[]{0,1,-1,2,-2}) {
                Vec3 dest=Vec3.atBottomCenterOf(center.offset(0,dy,0));
                if(shiftSafe(dest)) return dest;
            }
        }
        return null;
    }
    private boolean beginParanormal(Intent action,long now,boolean manual,PredatorSenses.Contact contact) {
        if(!availableAbilities(now,manual,contact).contains(action)) return false;
        ServerPlayer target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target)) return false;
        Vec3 dest=action==Intent.SHIFT?findShift(contact):null;
        if(action==Intent.SHIFT && dest==null) return false;
        if(action==Intent.DOUBLE || action==Intent.ECHO) {
            if(!director.paranormalCue(target,action==Intent.DOUBLE?CueKind.DOUBLE:CueKind.ECHO)) return false;
            brain.commit(action); enter(StalkerState.OBSERVING,now); commitUntil=now+40;
        } else {
            brain.commit(action); enter(action==Intent.FEINT?StalkerState.FOLLOWING:StalkerState.OBSERVING,now);
            paranormalAction=action; phaseDestination=dest;
            paranormalUntil=now+(action==Intent.FEINT?HorrorConfig.FEINT_SECONDS.get()*20L:HorrorConfig.PHASE_TICKS.get());
            if(action==Intent.FEINT) {
                mob.syncVisualState(StalkerState.RETREATING);
                director.feintCue(mob);
            } else {
                mob.setPhased(true); mob.setDeltaMovement(Vec3.ZERO);
            }
        }
        paranormal.consume(now,HorrorConfig.ABILITY_COOLDOWN.get()*20); return true;
    }
    private void cancelParanormal() {
        if(phased()) mob.setPhased(false);
        paranormalAction=null; phaseDestination=null;
    }
    /** True retreat, encounter lifetime and resistance are checked before this method every tick. */
    private boolean tickParanormal(long now,Vec3 known) {
        Intent action=paranormalAction;
        boolean interrupted=!HorrorConfig.PARANORMAL_ENABLED.get() || resistance.lightLevel()>=.20 || resistance.pressureLevel()>=.45
                || (action==Intent.PHASE && !HorrorConfig.PHASE_ENABLED.get())
                || (action==Intent.SHIFT && !HorrorConfig.SHIFT_ENABLED.get())
                || (action==Intent.FEINT && !HorrorConfig.FEINT_ENABLED.get());
        if(phased()) {
            mob.getNavigation().stop();
            // No noPhysics, invulnerability or attack while absent; a newly watching player aborts the shift.
            if(!darkAt(mob.position()) || visibleOrClose(level,mob.position(),12)) interrupted=true;
            if(!interrupted && now<paranormalUntil) return true;
            if(!interrupted && action==Intent.SHIFT && shiftSafe(phaseDestination)) {
                Vec3 p=phaseDestination;
                mob.teleportTo(p.x,p.y,p.z); mob.setDeltaMovement(Vec3.ZERO);
            }
            cancelParanormal();
        } else if(action==Intent.FEINT && !interrupted && known!=null && now<paranormalUntil) {
            if(now>=nextPath) {
                nextPath=now+20;
                Vec3 away=mob.position().subtract(known);
                double angle=Math.atan2(away.z,away.x)+(random.nextDouble()-.5)*1.2;
                move(BlockPos.containing(mob.position().add(Math.cos(angle)*9,0,Math.sin(angle)*9)),HorrorConfig.WALK_SPEED.get(),false);
            }
            return true;
        } else cancelParanormal();
        // Never resume an old windup; a subsequent attack requires fresh manifestation.
        revealed=false; nextAttack=Math.max(nextAttack,now+60);
        if(known!=null) applyIntent(lastVisible?Intent.SHADOW:Intent.SEARCH,now);
        else retreat(now,"paranormal trail lost");
        commitUntil=now+60; nextDecision=now+60;
        return true;
    }
    /** Search sampled waypoints around the last clue; no access to the live target position. */
    private void tacticalMove(PredatorSenses.Contact contact,long now) {
        if(contact==null) { retreat(now,"no remembered clue");return; }
        Intent intent=brain.intent();
        if(intent==Intent.SEARCH && lastVisible && now>=commitUntil) { applyIntent(Intent.SHADOW,now);nextDecision=now;return; }
        if(intent==Intent.AMBUSH && ambushArrived) {
            mob.getNavigation().stop();
            if(lastVisible && mob.position().distanceTo(contact.point())<9 && permitsHunt() && chaseTicks<HorrorConfig.CHASE_SECONDS.get()*20L && !resistance.interruptsAttack()) {
                applyIntent(Intent.REVEAL,now);return;
            }
            if(now>=ambushUntil) { applyIntent(Intent.SEARCH,now);nextDecision=now; }
            return;
        }
        if(now<nextPath) return;
        nextPath=now+20;
        if(tacticPoint!=null && mob.position().distanceToSqr(tacticPoint)<4) {
            if(intent==Intent.AMBUSH) { ambushArrived=true;ambushUntil=now+HorrorConfig.AMBUSH_SECONDS.get()*20L;mob.getNavigation().stop();return; }
            tacticPoint=null;
            if(intent==Intent.INTERCEPT && lastVisible) {applyIntent(Intent.SHADOW,now);nextDecision=now;return;}
        }
        if(tacticPoint!=null && !mob.getNavigation().isDone() && now-lastProgress<100) {
            if(mob.position().distanceToSqr(progressPosition)>=1){progressPosition=mob.position();lastProgress=now;}return;
        }
        tacticPoint=null;
        Vec3 center=contact.point();
        if(intent==Intent.INTERCEPT || intent==Intent.AMBUSH) {
            Vec3 v=contact.velocity();
            if(v.lengthSqr()>.0025) center=center.add(v.normalize().scale(6+random.nextDouble()*6));
        }
        // At most one pathfinding attempt per second. Rotate candidates on failure.
        double angle=searchStep*2.399963+flankAngle;
        double radius=intent==Intent.SEARCH?(searchStep==0?0:Math.min(10,2+searchStep*1.6)):4+random.nextDouble()*4;
        Vec3 dest=center.add(Math.cos(angle)*radius,0,Math.sin(angle)*radius);searchStep++;
        BlockPos feet=BlockPos.containing(dest);
        BlockPos candidate=null;
        for(int dy:new int[]{0,1,-1,2,-2}) {
            BlockPos pos=feet.offset(0,dy,0);
            if(!validFeet(director,level,mob,pos)) continue;
            if(intent==Intent.AMBUSH) {
                if(level.getBrightness(LightLayer.BLOCK,pos.above())>=HorrorConfig.DARK_LIGHT.get()) continue;
                Vec3 a=contact.point().add(0,1.5,0),b=Vec3.atBottomCenterOf(pos).add(0,1.5,0);
                if(!loadedRay(a,b) || level.clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mob)).getType()==HitResult.Type.MISS) continue;
            }
            candidate=pos;break;
        }
        if(candidate!=null && move(candidate,HorrorConfig.WALK_SPEED.get(),false)) {
            tacticPoint=Vec3.atBottomCenterOf(candidate);failedPaths=0;routeFailures=0;lastProgress=now;progressPosition=mob.position();
        } else { failedPaths++;routeFailures++; }
        if(failedPaths>=6) {
            if(intent!=Intent.SEARCH) applyIntent(Intent.SEARCH,now);
            else retreat(now,"search routes exhausted");
        }
    }
    private boolean permittedNode(BlockPos pos) {
        return loaded(level,pos,1) && director.permitsStalkerPosition(level,pos.getX()+.5,pos.getZ()+.5);
    }
    private boolean validRoute(Path path) {
        if(path==null || path.getNodeCount()==0 || path.isDone()) return false;
        for(int i=path.getNextNodeIndex();i<path.getNodeCount();i++) {
            var node=path.getNode(i);if(!permittedNode(new BlockPos(node.x,node.y,node.z))) return false;
        }
        return true;
    }
    private boolean progress(Path path,BlockPos from,BlockPos dest) {
        return validRoute(path) && endpointProgress(path,from,dest);
    }
    private boolean endpointProgress(Path path,BlockPos from,BlockPos dest) {
        var end=path.getEndNode();return end!=null && new BlockPos(end.x,end.y,end.z).distSqr(dest)+1<from.distSqr(dest);
    }
    private boolean move(BlockPos dest,double speed,boolean exact) {
        mob.configureTraversalNavigation();
        var nav=mob.getNavigation();BlockPos from=mob.blockPosition();
        if(!permittedNode(dest) || from.distSqr(dest)>64*64) {nav.stop();return false;}
        boolean pursuit=state==StalkerState.CHASING || state==StalkerState.WINDUP;
        Path old=nav.getPath();
        double actualSpeed=state==StalkerState.RETREATING?speed:speed*resistance.speedMultiplier();
        // Reuse a progressing route only for a nearby goal; revalidate after a bounded interval.
        // New paths still receive complete node checks, and actual movement has its own zone guard.
        if(pursuit && routeGoal!=null && old!=null && !old.isDone()
                && com.makar.leshy.ai.StabilityPolicy.reuseRoute(routeGoal.distSqr(dest),lastTick-lastProgress)
                && (old.canReach() || endpointProgress(old,from,dest))) {
            if(lastTick-routeValidatedAt<20 || validRoute(old)) {
                if(lastTick-routeValidatedAt>=20) routeValidatedAt=lastTick;
                routeReuses++;nav.setSpeedModifier(actualSpeed);return true;
            }
            nav.stop();old=null;
        }
        routeSearches++;
        Path path=nav.createPath(dest,exact?0:1);
        boolean good=validRoute(path)&&(path.canReach() || pursuit&&endpointProgress(path,from,dest));
        if(pursuit && !good && HorrorConfig.ADVANCED_COMBAT.get() && lastTick>=nextAlternativePath) {
            nextAlternativePath=lastTick+20;
            // One bounded multi-goal search around the clue: floors, stair access, adjacent cells.
            Set<BlockPos> candidates=new java.util.LinkedHashSet<>();
            for(int dy:new int[]{0,-1,1,-2,2,-3,-4,-5,-6}) for(int[] xz:new int[][]{{0,0},{1,0},{-1,0},{0,1},{0,-1}}) {
                BlockPos p=dest.offset(xz[0],dy,xz[1]);
                if(permittedNode(p) && level.getBlockState(p).getCollisionShape(level,p).isEmpty()) candidates.add(p);
            }
            if(!candidates.isEmpty()) {
                routeSearches++;
                Path alternate=nav.createPath(candidates,0);
                if(progress(alternate,from,dest)) {path=alternate;good=true;detours++;}
            }
        }
        if(!good) {
            if(pursuit && progress(old,from,dest) && nowProgressRecent()) {routeReuses++;nav.setSpeedModifier(actualSpeed);return true;}
            nav.stop();routeGoal=null;return false;
        }
        boolean moved=nav.moveTo(path,actualSpeed);
        routeGoal=moved?dest.immutable():null;routeValidatedAt=lastTick;
        return moved;
    }
    private boolean nowProgressRecent() {return lastTick-lastProgress<35;}
}
