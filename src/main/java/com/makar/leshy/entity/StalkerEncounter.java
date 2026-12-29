package com.makar.leshy.entity;

import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.ai.UtilityBrain;
import com.makar.leshy.ai.CombatPolicy;
import com.makar.leshy.ai.CombatPolicy.Attack;
import com.makar.leshy.ai.PredatorSenses;
import com.makar.leshy.ai.PursuitPolicy;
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
import java.util.UUID;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Random;

/** Server-only, bounded encounter. Physical traversal and permitted supernatural shifts are validated separately. */
public final class StalkerEncounter {
    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private UUID targetId;
    private final PredatorSenses senses;
    private final Set<UUID> pursued=new HashSet<>();
    private int switches;
    private long nextSwitch, lostSince=-1, nextLook, ambushUntil;
    private Vec3 tacticPoint;
    private Vec3 searchAnchor, investigatePoint;
    private boolean investigateExact;
    private long searchUntil, investigateSince, lastHeardAt=-1, nextLeadAt;
    private final Set<BlockPos> searched=new LinkedHashSet<>();
    private boolean ambushArrived;
    private final boolean hunt, debug;
    private final UtilityBrain brain;
    private final boolean adaptive;
    private final long started;
    private long nextDecision, lastDecision, chaseTicks, commitUntil;
    private long pursuitStarted=-1;
    public boolean pursuitActive() {return pursuitStarted>=0 && state!=StalkerState.RETREATING;}
    private boolean chaseBudgetLeft() {return chaseTicks<HorrorConfig.CHASE_SECONDS.get()*20L;}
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
    private final PursuitNavigator pursuit;
    private Attack attack, previousAttack;
    private UUID attackTarget;
    private int strikeIndex, attacks, hits;
    private long burstUntil, nextBurst;
    private boolean runningBurst() {return HorrorConfig.ADVANCED_COMBAT.get() && lastTick<burstUntil && resistance.lightLevel()<.25 && resistance.pressureLevel()<.45;}
    private double chaseSpeed() { return CombatPolicy.speed(HorrorConfig.CHASE_SPEED.get()*HorrorConfig.PURSUIT_BOOST.get(),1,HorrorConfig.BURST_FACTOR.get(),runningBurst()); }
    public String combatStatus() { return "attack="+attack+" previous="+previousAttack+" attempts="+attacks+" hits="+hits+" burst="+runningBurst()+" "+pursuit.status()+" "+traversal.status()+" "+intelligenceStatus(); }
    public boolean phased() { return paranormalAction==Intent.PHASE || paranormalAction==Intent.SHIFT; }
    public String paranormalStatus(long now) { return paranormal.status(now)+" active="+paranormalAction+" phased="+phased(); }

    private StalkerState state = StalkerState.OBSERVING;
    private long entered, nextPath, nextAttack;
    private String ending = "";
    private final com.makar.leshy.resistance.EncounterResistance resistance;

    private StalkerEncounter(HorrorDirector director, StalkerEntity mob, ServerPlayer target,
                             DirectorPolicy.Kind kind, long now, Random random, UtilityBrain.Archetype profile, boolean debug) {
        this.director = director; this.mob = mob; this.level = target.serverLevel();
        this.targetId = target.getUUID(); this.hunt = kind == DirectorPolicy.Kind.HUNT;
        this.random = random; this.debug=debug; this.adaptive=HorrorConfig.AI_ENABLED.get();
        brain=new UtilityBrain(profile,random); started=now;
        senses=new PredatorSenses(director,mob,level,random); senses.seed(target,now);
        pursued.add(targetId); nextSwitch=now+HorrorConfig.SWITCH_SECONDS.get()*20L; lastDecision=now; nextDecision=now+decisionDelay();
        this.resistance = new com.makar.leshy.resistance.EncounterResistance(director,mob,level,director.flashier()); entered = now;
        traversal=new PursuitTraversal(director,mob,level);
        pursuit=new PursuitNavigator(director,mob,level,traversal);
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
        discarded=true;cancelParanormal();pursuit.reset();traversal.cancel();mob.discard();
    }
    public String status() { return state + " target=" + targetId + " pos=" + mob.blockPosition().toShortString() + " | " + resistance.status()+" | "+brain.profile()+"/"+brain.intent(); }
    public boolean debug() { return debug; }
    public String intelligenceStatus() { return brain.status()+" adaptive="+adaptive+" chaseTicks="+chaseTicks+" debug="+debug+" retaliationTicks="+Math.max(0,retaliationUntil-lastTick)+" pathFailures="+routeFailures+" pursuit="+pursuitActive(); }
    public String memoryStatus(long now) {
        return senses.status(targetId,now)+" switches="+switches+" searched="+searched.size()
                +" searchLeft="+(state==StalkerState.SEARCHING?Math.max(0,searchUntil-now+19)/20:0)
                +" investigate="+(investigatePoint==null?"-":BlockPos.containing(investigatePoint).toShortString());
    }
    public void noise(ServerPlayer p,Vec3 origin,double radius,long now,String source) {
        if(state!=StalkerState.RETREATING && (adaptive || targets(p.getUUID()))) senses.noise(p,origin,radius,now,source);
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
        cancelParanormal(); pursuit.pause(); traversal.cancel();
        if(next!=StalkerState.WINDUP) {attack=null;attackTarget=null;strikeIndex=0;}
        if(next!=StalkerState.CHASING && next!=StalkerState.WINDUP) burstUntil=0;
        mob.syncCombat(attack,0);
        if((next==StalkerState.MANIFESTING || next==StalkerState.CHASING) && pursuitStarted<0) pursuitStarted=now;
        if ((next==StalkerState.OBSERVING || next==StalkerState.FOLLOWING) && pursuitStarted<0) revealed=false;
        state = next; tacticPoint=null; ambushArrived=false; mob.syncVisualState(next); entered = now; nextPath = now;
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
            nextAttack=Math.max(nextAttack,now+12);
        }
        commitUntil=Math.max(commitUntil,Math.min(retaliationUntil,now+160));
    }
    private long decisionDelay() {
        int a=HorrorConfig.AI_DECISION_MIN.get(),b=HorrorConfig.AI_DECISION_MAX.get();
        return Math.min(a,b)+random.nextInt(Math.abs(a-b)+1);
    }
    private void decide(ServerPlayer target,long now,double distance,PredatorSenses.Contact contact) {
        if(pursuitActive()) return;
        if(traversal.active() || now<nextDecision || now<commitUntil || state==StalkerState.RETREATING || state==StalkerState.WINDUP || state==StalkerState.MANIFESTING) return;
        if(brain.intent()==Intent.AMBUSH && ambushArrived && now<ambushUntil && resistance.pressureLevel()<.5) return;
        nextDecision=now+decisionDelay();
        boolean visible=lastVisible;
        boolean watched=visible && target.getLookAngle().dot(mob.getEyePosition().subtract(target.getEyePosition()).normalize())>.68;
        int companions=0;
        double radius=HorrorConfig.GROUP_RADIUS.get();
        // Group composition is inferred only from visible contacts, not through walls.
        if(contact!=null) for(ServerPlayer p:level.players()) {
            if(p==target || !senses.visible(p.getUUID())) continue;
            var other=senses.contact(p.getUUID(),now);
            if(other!=null && other.point().distanceToSqr(contact.point())<=radius*radius) companions++;
        }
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
                searched.clear(); commitUntil=now+40;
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
                var seen=senses.contact(other.getUUID(),now);
                if(seen!=null && seen.point().distanceToSqr(clue.point())<=radius*radius) nearby++;
            }
            // Infer vulnerability only when the player is actually perceived.
            score+=.20+.28*(1-p.getHealth()/Math.max(1,p.getMaxHealth()))+.24/(1+nearby);
        }
        return score;
    }
    private ServerPlayer candidate(ServerPlayer current,long now) {
        if(paranormalAction!=null || !adaptive || now<retaliationUntil || now%5!=0 || now<commitUntil || now<nextSwitch || switches>=HorrorConfig.MAX_SWITCHES.get() || state==StalkerState.WINDUP || state==StalkerState.RETREATING || state==StalkerState.MANIFESTING) return null;
        double baseline=targetScore(current,senses.contact(targetId,now),now)+.18;
        ServerPlayer best=null;
        for(ServerPlayer p:level.players()) {
            if(p==current || pursued.contains(p.getUUID()) || p.distanceToSqr(mob)>64*64) continue;
            PredatorSenses.Contact clue=senses.contact(p.getUUID(),now);
            if(clue==null || !clue.fresh(now) || !director.canRetarget(p,debug)) continue;
            double score=targetScore(p,clue,now);
            if(score>baseline) { baseline=score;best=p; }
        }
        return best;
    }
    private void switchTarget(ServerPlayer p,long now,boolean manual) {
        UUID old=targetId; targetId=p.getUUID(); pursued.add(targetId); switches++;
        if(manual) senses.seed(p,now);
        lostSince=-1; routeFailures=0; lastVisible=false;
        searched.clear(); pursuit.reset();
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
            var contact=senses.contact(targetId,now);
            return beginParanormal(intent,now,true,contact)?"OP paranormal: "+intent+" | "+paranormalStatus(now):"Rejected: ability disabled, active, suppressed, unsafe or no valid position";
        }
        ServerPlayer target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target)) return "Rejected: target unavailable/protected";
        if((intent==Intent.CHASE || intent==Intent.REVEAL) && (!permitsHunt() || chaseTicks>=HorrorConfig.CHASE_SECONDS.get()*20L))
            return "Rejected: requires OP hunt with remaining chase budget";
        if((intent==Intent.AMBUSH || intent==Intent.INTERCEPT) && !permitsHunt()) return "Rejected: requires OP hunt";
        if((intent==Intent.SEARCH || intent==Intent.AMBUSH || intent==Intent.INTERCEPT) && senses.contact(targetId,now)==null) return "Rejected: no remembered evidence";
        if(intent==Intent.SEARCH && pursuitActive()) {
            beginSearch(now);
            return "OP search: "+memoryStatus(now);
        }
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
        if(!mob.isAlive() || mob.isRemoved() || level.getEntity(mob.getUUID())!=mob) return finish("entity lost/dead");
        if(!director.canTickStalker(mob)) return finish("night/zone invalid");
        ServerPlayer target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target)) return finish("target unavailable/protected");
        resistance.sample(now);
        respondToHit(now);
        target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target)) return finish("target unavailable/protected");

        if(state!=StalkerState.RETREATING) {
            senses.sample(now,target,pursuitActive(),adaptive && !pursuitActive());
            lastVisible=senses.visible(targetId);
            if(adaptive && !pursuitActive()) {
                ServerPlayer alternative=candidate(target,now);
                if(alternative!=null) {
                    switchTarget(alternative,now,false);
                    target=alternative;
                    lastVisible=senses.visible(targetId);
                }
            }
        }
        var contact=senses.contact(targetId,now);
        var lastSight=senses.lastSight(targetId);
        Vec3 known=contact!=null?contact.point():lastSight==null?null:lastSight.point();
        double distance=known==null?64:mob.position().distanceTo(known);
        if(lastVisible) lostSince=-1;
        else if(lostSince<0) lostSince=now;
        if(state!=StalkerState.RETREATING && !pursuitActive()
                && PursuitPolicy.lossExpired(lastVisible,lostSince,now,HorrorConfig.SEARCH_SECONDS.get())) {
            if(hunt && permitsHunt() && (contact!=null || senses.lastSound(targetId)!=null)
                    && !resistance.repelled() && !resistance.interruptsAttack()) {
                applyIntent(Intent.REVEAL,now);
            } else retreat(now,"stalking evidence expired");
        }
        // The pursuit range is evaluated from evidence only. A silent player can still be searched for.
        if(state==StalkerState.CHASING && lastVisible && known!=null
                && PursuitPolicy.escaped(mob.position().distanceToSqr(known),HorrorConfig.ESCAPE_DISTANCE.get()))
            return finish("confirmed target out of pursuit range");

        if(state!=StalkerState.RETREATING) {
            if(resistance.enabled()) {
                if(resistance.repelled()) retreat(now,resistance.banished()?"collective banishment":"resistance threshold");
                else if(state==StalkerState.WINDUP && resistance.interruptsAttack()) {
                    enter(StalkerState.CHASING,now);
                    nextAttack=now+36;
                }
            } else if(mob.getMaxHealth()-mob.getHealth()>=HorrorConfig.RETREAT_DAMAGE.get()) retreat(now,"damage threshold");
        }
        if(state==StalkerState.CHASING || state==StalkerState.WINDUP) {
            chaseTicks++;
            if(!chaseBudgetLeft()) retreat(now,"chase timeout");
        }
        if(state!=StalkerState.RETREATING) {
            if(adaptive && !pursuitActive() && now-started>=HorrorConfig.AI_ENCOUNTER_LIMIT.get()*20L)
                retreat(now,"encounter timeout");
            else if(pursuitActive() && (!permitsHunt() || PursuitPolicy.totalExpired(pursuitStarted,now,
                    HorrorConfig.CHASE_SECONDS.get(),HorrorConfig.HIDE_SEARCH_SECONDS.get())))
                retreat(now,"hunt phase/total timeout");
        }
        if(state==StalkerState.CHASING && !lastVisible && now-lostSince>=8 && !traversal.active() && !pursuit.traversing())
            beginSearch(now);
        else if(state==StalkerState.SEARCHING && lastVisible && chaseBudgetLeft()) {
            brain.commit(Intent.CHASE);
            enter(StalkerState.CHASING,now);
        }

        if(paranormalAction!=null && tickParanormal(now,known)) return true;
        if(pursuitActive() && state==StalkerState.OBSERVING && now>=commitUntil && chaseBudgetLeft()) {
            if(lastVisible) applyIntent(Intent.CHASE,now);else beginSearch(now);
        }
        if(adaptive && state!=StalkerState.RETREATING && !pursuitActive() && lastVisible && distance<5 && permitsHunt()
                && !resistance.interruptsAttack() && now>=nextAttack && chaseBudgetLeft()) {
            applyIntent(revealed?Intent.CHASE:Intent.REVEAL,now);
            commitUntil=now+100;
        }
        if(adaptive) decide(target,now,distance,contact);
        if(paranormalAction!=null) return true;
        look(known,now);

        long elapsed=now-entered;
        switch(state) {
            case OBSERVING -> {
                pursuit.pause();
                if(!adaptive && elapsed>=HorrorConfig.OBSERVE_SECONDS.get()*20L) enter(StalkerState.FOLLOWING,now);
            }
            case FOLLOWING -> {
                if(adaptive && (brain.intent()==Intent.SEARCH || brain.intent()==Intent.AMBUSH || brain.intent()==Intent.INTERCEPT)) {
                    tacticalMove(contact,now);
                } else if(permitsHunt() && pursuitActive() && now>=commitUntil) {
                    if(lastVisible) applyIntent(Intent.CHASE,now);else beginSearch(now);
                } else if(!adaptive && elapsed>=HorrorConfig.FOLLOW_SECONDS.get()*20L) {
                    if(permitsHunt()) enter(StalkerState.MANIFESTING,now);
                    else retreat(now,"stalk complete");
                } else if(known!=null && (pursuit.traversing() || !lastVisible || Math.abs(distance-followRadius)>4 || brain.intent()==Intent.REPOSITION)) {
                    if(now>=nextPath || tacticPoint==null) {
                        nextPath=now+16;
                        Vec3 delta=mob.position().subtract(known);
                        double angle=Math.atan2(delta.z,delta.x)+flankAngle;
                        tacticPoint=distance>followRadius+5 || !lastVisible?known
                                :known.add(Math.cos(angle)*followRadius,0,Math.sin(angle)*followRadius);
                    }
                    navigate(tacticPoint,HorrorConfig.WALK_SPEED.get(),now,true);
                } else pursuit.pause();
            }
            case MANIFESTING -> {
                pursuit.pause();
                if(!permitsHunt()) retreat(now,"hunt phase ended");
                else if(elapsed>=HorrorConfig.MANIFEST_SECONDS.get()*20L) {
                    revealed=true;
                    everRevealed=true;
                    if(lastVisible) {
                        brain.commit(Intent.CHASE);
                        enter(StalkerState.CHASING,now);
                        commitUntil=now+60;
                    } else beginSearch(now);
                }
            }
            case CHASING -> chase(target,known,now);
            case SEARCHING -> searchLostTarget(now);
            case WINDUP -> {
                if(!permitsHunt()) { retreat(now,"hunt phase ended");break; }
                if(attack==null || !target.getUUID().equals(attackTarget) || resistance.interruptsAttack()) {
                    enter(StalkerState.CHASING,now);nextAttack=now+25;break;
                }
                boolean moving=false;
                if(attack!=Attack.LUNGE && mob.isInWater() && traversal.holdWater()) mob.syncCombat(attack,4);
                if(attack==Attack.LUNGE && elapsed>=6 && elapsed<attack.first && !resistance.interruptsAttack()) {
                    if(resistance.lightLevel()>=.35) traversal.cancel();
                    if(traversal.tickJump(now)) {
                        mob.syncCombat(attack,traversal.motion());
                        moving=true;
                    } else if(known!=null && lastVisible && sees(target)) {
                        if(now>=nextPath && target.distanceTo(mob)>3.4 && resistance.lightLevel()<.25 && traversal.jump(known,now)) {
                            nextPath=now+5;
                            mob.syncCombat(attack,traversal.motion());
                        } else navigate(known,chaseSpeed()*1.25,now,false);
                        moving=true;
                    }
                }
                int strike=attack.strike(strikeIndex);
                if((attack==Attack.SLASH || attack==Attack.COMBO) && strike>0 && elapsed<strike-2
                        && known!=null && lastVisible && sees(target) && mob.distanceTo(target)>1.8) {
                    navigate(known,chaseSpeed()*.85,now,false);
                    moving=true;
                }
                if(!moving && !mob.hasQueuedTraversal() || strike>0 && elapsed==strike-2) pursuit.pause();
                if(strike>0 && elapsed>=strike) {
                    strikeIndex++;pursuit.pause();traversal.cancel();mob.syncCombat(attack,0);
                    if(strikeIndex==2) mob.swing(InteractionHand.MAIN_HAND);
                    if(mob.distanceTo(target)<=attack.hitRange && sees(target) && !resistance.interruptsAttack()
                            && director.validEncounterTarget(target) && HorrorConfig.MELEE_DAMAGE.get()>0) {
                        boolean hit=target.hurt(level.damageSources().mobAttack(mob),(float)(HorrorConfig.MELEE_DAMAGE.get()*attack.damage));
                        if(mob.isRemoved() || !target.isAlive()) return finish("target died");
                        if(hit) {hits++;if(attack==Attack.HEAVY) target.knockback(.75,mob.getX()-target.getX(),mob.getZ()-target.getZ());}
                    }
                }
                if(elapsed>=attack.duration) {
                    int recovery=attack.recovery;
                    enter(StalkerState.CHASING,now);
                    nextAttack=now+recovery;
                }
            }
            case RETREATING -> {
                if(elapsed>=HorrorConfig.RETREAT_SECONDS.get()*20L) return finish(ending);
                if(distance>=24 && !visibleOrClose(level,mob.position(),12)) return finish(ending);
                away(known,HorrorConfig.CHASE_SPEED.get(),now,12);
            }
        }
        return !mob.isRemoved() && mob.isAlive();
    }

    private void look(Vec3 known,long now) {
        if(state==StalkerState.RETREATING) return;
        if(lastVisible && known!=null && state!=StalkerState.SEARCHING) {
            mob.getLookControl().setLookAt(known.x,known.y+1.35,known.z,30F,30F);
            return;
        }
        if(now<nextLook) return;
        Vec3 look=pursuit.waypoint();
        if(look==null) look=known;
        if(state==StalkerState.SEARCHING) {
            Vec3 base=look==null?mob.getLookAngle():look.subtract(mob.position());
            double bearing=Math.atan2(base.z,base.x)+(random.nextDouble()-.5)*Math.PI*1.25;
            look=mob.position().add(5*Math.cos(bearing),1.2,5*Math.sin(bearing));
        } else if(look!=null) look=look.add(0,1.3,0);
        if(look!=null) mob.getLookControl().setLookAt(look.x,look.y,look.z,34F,30F);
        nextLook=now+(state==StalkerState.SEARCHING?9:15);
    }

    private void chase(ServerPlayer target,Vec3 known,long now) {
        if(!permitsHunt()) {retreat(now,"hunt phase ended");return;}
        if(traversal.tickJump(now)) {mob.syncCombat(null,traversal.motion());return;}
        boolean advanced=HorrorConfig.ADVANCED_COMBAT.get();
        double liveDistance=lastVisible?mob.distanceTo(target):Double.POSITIVE_INFINITY;
        boolean near=liveDistance<=(advanced?Attack.LUNGE.startRange:Attack.SLASH.startRange);
        boolean canBurst=advanced && now>=nextBurst && liveDistance>5 && liveDistance<22
                && resistance.lightLevel()<.20 && resistance.pressureLevel()<.35 && mob.onGround();
        boolean clear=(near || canBurst) && sees(target);
        if(canBurst && clear) {
            burstUntil=now+HorrorConfig.BURST_TICKS.get();
            nextBurst=now+HorrorConfig.BURST_COOLDOWN.get();
        }
        if(!lastVisible || resistance.lightLevel()>=.25 || resistance.pressureLevel()>=.45) burstUntil=0;
        if(now>=nextAttack && near && clear && !resistance.interruptsAttack() && !pursuit.traversing()
                && director.validEncounterTarget(target)) {
            Attack chosen=advanced?CombatPolicy.choose(liveDistance,mob.onGround() && resistance.lightLevel()<.35,
                    now<retaliationUntil,visibleGroup(target),previousAttack,random):Attack.SLASH;
            if(CombatPolicy.canStart(chosen,liveDistance,true,false,mob.onGround()) && startAttack(chosen,target,now,false)) return;
        }
        if(known!=null && (!clear || liveDistance>=1.8 || pursuit.traversing()))
            navigate(known,chaseSpeed(),now,!lastVisible);
        else pursuit.pause();
    }

    private void beginSearch(long now) {
        if(state==StalkerState.SEARCHING) return;
        var seen=senses.lastSight(targetId);
        var heard=senses.lastSound(targetId);
        searchAnchor=seen!=null?seen.point():heard!=null?heard.point():mob.position();
        investigatePoint=seen!=null || heard!=null?searchAnchor:null;
        investigateExact=seen!=null;
        searchUntil=now+HorrorConfig.HIDE_SEARCH_SECONDS.get()*20L;
        investigateSince=nextLeadAt=now;
        lastHeardAt=heard==null?-1:heard.time();
        searched.clear();
        brain.commit(Intent.SEARCH);
        enter(StalkerState.SEARCHING,now);
    }

    private void searchLostTarget(long now) {
        if(now>=searchUntil || !chaseBudgetLeft()) {retreat(now,"search time exhausted");return;}
        if(traversal.tickJump(now)) {mob.syncCombat(null,traversal.motion());return;}
        markSearched();
        var heard=senses.lastSound(targetId);
        if(heard!=null && heard.time()>lastHeardAt && now-heard.time()<60 && now>=nextLeadAt
                && heard.certainty()>=.34) {
            lastHeardAt=heard.time();
            if(investigatePoint==null || heard.point().distanceToSqr(investigatePoint)>2.25) {
                investigatePoint=searchAnchor=heard.point();
                investigateExact=false;
                investigateSince=now;
                nextLeadAt=now+18;
            }
        }
        double speed=HorrorConfig.WALK_SPEED.get()*1.18*resistance.speedMultiplier();
        if(investigatePoint!=null) {
            if(investigateExact) pursuit.tick(investigatePoint,speed,now);
            else pursuit.investigate(investigatePoint,speed,now);
            var outcome=pursuit.statusValue();
            if(outcome==PursuitNavigator.Status.ARRIVED || now-investigateSince>=180
                    || outcome==PursuitNavigator.Status.NO_ROUTE && now-investigateSince>=42)
                investigatePoint=null;
        } else pursuit.explore(searchAnchor,searched,speed,now);
        syncTravel(null);
    }

    private void markSearched() {
        if(searched.size()<384 && (mob.onGround() || mob.crawling() || mob.isInWater() || pursuit.traversing()))
            searched.add(PursuitNavigator.sector(mob.position()));
    }

    private void navigate(Vec3 goal,double speed,long now,boolean approximate) {
        if(approximate) pursuit.investigate(goal,speed*resistance.speedMultiplier(),now);
        else pursuit.tick(goal,speed*resistance.speedMultiplier(),now);
        routeFailures=pursuit.statusValue()==PursuitNavigator.Status.NO_ROUTE?Math.min(16,routeFailures+1):Math.max(0,routeFailures-1);
        syncTravel(attack);
    }

    private void syncTravel(Attack visualAttack) {
        int motion=pursuit.motion();
        if(motion==0 && mob.crawling()) motion=StalkerEntity.MOTION_CRAWL;
        if(motion==0 && state==StalkerState.CHASING && runningBurst()) motion=StalkerEntity.MOTION_BURST;
        mob.syncCombat(visualAttack,motion);
    }

    private void away(Vec3 known,double speed,long now,int range) {
        if(now>=nextPath || tacticPoint==null) {
            nextPath=now+24;
            Vec3 delta=known==null?mob.getLookAngle().scale(-1):mob.position().subtract(known);
            double angle=Math.atan2(delta.z,delta.x)+(random.nextDouble()-.5)*1.3;
            tacticPoint=mob.position().add(Math.cos(angle)*range,0,Math.sin(angle)*range);
        }
        navigate(tacticPoint,speed,now,true);
    }
    private boolean visibleGroup(ServerPlayer target) {
        double radius=HorrorConfig.GROUP_RADIUS.get();
        for(ServerPlayer p:level.players()) if(p!=target && director.validEncounterTarget(p)
                && p.distanceToSqr(target)<=radius*radius && senses.see(p)) return true;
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
        senses.confirmSight(target,now,"OP confirmed sight");
        if(state!=StalkerState.CHASING) {revealed=true;everRevealed=true;brain.commit(Intent.CHASE);enter(StalkerState.CHASING,now);}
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
            Vec3 known=debugGoal(target,now);
            if(known==null) return "Rejected: no observed target or remembered lead";
            pursuit.pause();
            if(!traversal.jump(known,now,true))return "Rejected: no safe jump landing/corridor or not grounded";
            pursuit.replan();
            mob.syncCombat(null,traversal.motion());return "OP jump: "+traversal.status();
        }
        if(!sees(target) || !mob.onGround())return "Rejected: no line of sight or not grounded";
        burstUntil=now+HorrorConfig.BURST_TICKS.get();nextBurst=now+HorrorConfig.BURST_COOLDOWN.get();
        mob.syncCombat(null,1);return "OP burst: "+combatStatus();
    }
    public String traversalStatus() {return traversal.status()+" "+pursuit.status();}
    public String navigationStatus(long now) {return pursuit.history()+"\n"+memoryStatus(now);}
    public String debugReplan() {
        if(!director.canTraverseStalker(mob)) return "Rejected: encounter no longer eligible";
        pursuit.replan();
        return "Route replan queued | "+pursuit.status();
    }
    public String debugParticles(ServerPlayer viewer) {
        if(!director.canTraverseStalker(mob) || viewer.serverLevel()!=level || viewer.distanceToSqr(mob)>64*64)
            return "Rejected: requires a nearby observer in the encounter dimension";
        return "Route particles: "+pursuit.particles(viewer)+" | "+pursuit.status();
    }
    public String debugTraversal(String action,long now) {
        if(!debug || (state!=StalkerState.CHASING && state!=StalkerState.SEARCHING) || !director.canTickStalker(mob) || !permitsHunt()
                || resistance.interruptsAttack() || resistance.repelled() || resistance.lightLevel()>=.25
                || chaseTicks>=HorrorConfig.CHASE_SECONDS.get()*20L) return "Rejected: requires a live unsuppressed OP chase";
        ServerPlayer target=level.getServer().getPlayerList().getPlayer(targetId);
        if(target==null || !director.validEncounterTarget(target))return "Rejected: target unavailable/protected";
        Vec3 known=debugGoal(target,now);
        if(known==null) return "Rejected: no observed target or remembered lead";
        pursuit.pause();
        boolean ok=action.equals("door")?traversal.openDoor(known,now,true):action.equals("swim")?mob.isInWater()&&traversal.climb(known):traversal.tryMove(known,now,true,action);
        if(!ok)return "Rejected: no valid physical obstacle/route, feature disabled or already traversing";
        pursuit.replan();
        mob.syncCombat(null,traversal.motion());return "OP traversal: "+action+" | "+traversal.status();
    }
    private Vec3 debugGoal(ServerPlayer target,long now) {
        if(sees(target)) {
            senses.confirmSight(target,now,"OP confirmed sight");
            return target.position();
        }
        var lead=senses.contact(targetId,now);
        return lead==null?null:lead.point();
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
            pursuit.pause();
            // No noPhysics, invulnerability or attack while absent; a newly watching player aborts the shift.
            if(!darkAt(mob.position()) || visibleOrClose(level,mob.position(),12)) interrupted=true;
            if(!interrupted && now<paranormalUntil) return true;
            if(!interrupted && action==Intent.SHIFT && shiftSafe(phaseDestination)) {
                Vec3 p=phaseDestination;
                mob.teleportTo(p.x,p.y,p.z); mob.setDeltaMovement(Vec3.ZERO);pursuit.reset();
            }
            cancelParanormal();
        } else if(action==Intent.FEINT && !interrupted && known!=null && now<paranormalUntil) {
            away(known,HorrorConfig.WALK_SPEED.get(),now,9);
            return true;
        } else cancelParanormal();
        // Never resume an old windup; a subsequent attack requires fresh manifestation.
        revealed=false; nextAttack=Math.max(nextAttack,now+60);
        if(known!=null) applyIntent(lastVisible?Intent.SHADOW:Intent.SEARCH,now);
        else retreat(now,"paranormal trail lost");
        commitUntil=now+60; nextDecision=now+60;
        return true;
    }
    /** Stalking tactics use the same graph as pursuit. Ambush keeps its cover requirement. */
    private void tacticalMove(PredatorSenses.Contact contact,long now) {
        Intent intent=brain.intent();
        if(contact==null) {pursuit.pause();return;}
        if(intent==Intent.SEARCH) {
            if(lastVisible && now>=commitUntil) {
                applyIntent(Intent.SHADOW,now);
                nextDecision=now;
            } else {
                markSearched();
                pursuit.explore(contact.point(),searched,HorrorConfig.WALK_SPEED.get()*resistance.speedMultiplier(),now);
                syncTravel(null);
            }
            return;
        }
        if(intent==Intent.AMBUSH && ambushArrived) {
            pursuit.pause();
            if(lastVisible && mob.position().distanceTo(contact.point())<9 && permitsHunt() && chaseBudgetLeft()
                    && !resistance.interruptsAttack()) applyIntent(Intent.REVEAL,now);
            else if(now>=ambushUntil) applyIntent(Intent.SEARCH,now);
            return;
        }
        if(tacticPoint==null || pursuit.statusValue()==PursuitNavigator.Status.NO_ROUTE && now>=nextPath) {
            nextPath=now+28;
            Vec3 velocity=contact.velocity();
            Vec3 center=velocity.lengthSqr()>.0025?contact.point().add(velocity.normalize().scale(6)):contact.point();
            tacticPoint=intent==Intent.INTERCEPT?center:ambushPoint(contact.point(),center);
            if(tacticPoint==null) {applyIntent(Intent.SEARCH,now);return;}
        }
        navigate(tacticPoint,HorrorConfig.WALK_SPEED.get(),now,intent==Intent.INTERCEPT);
        if(pursuit.statusValue()==PursuitNavigator.Status.ARRIVED) {
            if(intent==Intent.AMBUSH) {
                ambushArrived=true;
                ambushUntil=now+HorrorConfig.AMBUSH_SECONDS.get()*20L;
                pursuit.pause();
            } else applyIntent(lastVisible?Intent.SHADOW:Intent.SEARCH,now);
        } else if(routeFailures>=12) applyIntent(Intent.SEARCH,now);
    }

    private Vec3 ambushPoint(Vec3 clue,Vec3 center) {
        var terrain=new PursuitTerrain(director,mob,level,false);
        for(int i=0;i<5;i++) {
            double angle=random.nextDouble()*Math.PI*2;
            BlockPos cell=PursuitTerrain.cell(center.add(Math.cos(angle)*5,0,Math.sin(angle)*5));
            for(var spot:terrain.spots(cell)) {
                if(spot.low() || !darkAt(spot.point())) continue;
                Vec3 a=clue.add(0,1.4,0),b=spot.point().add(0,1.4,0);
                if(loadedRay(a,b) && level.clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mob))
                        .getType()!=HitResult.Type.MISS) return spot.point();
            }
        }
        return null;
    }
}
