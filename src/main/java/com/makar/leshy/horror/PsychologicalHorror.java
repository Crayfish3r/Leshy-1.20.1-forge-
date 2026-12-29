package com.makar.leshy.horror;

import com.makar.leshy.ai.PursuitPolicy;
import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.DirectorPolicy;
import com.makar.leshy.director.HorrorDirector;
import com.makar.leshy.entity.StalkerEncounter;
import com.makar.leshy.entity.StalkerEntity;
import com.makar.leshy.entity.StalkerState;
import com.makar.leshy.network.HorrorNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Server-thread only. The client never chooses targets or creates gameplay entities. */
public final class PsychologicalHorror {
    private final MinecraftServer server;
    private final HorrorDirector director;
    private final Random random=new Random();
    private final Map<UUID,Session> sessions=new HashMap<>();
    private final Set<UUID> playing=new HashSet<>();
    private UUID encounterTarget, audibleEncounter;
    private StalkerState audibleState;
    private Vec3 lastStepPosition;
    private CueKind lastMovement;
    private double movementDistance;
    private long nextCreatureStep, nextCreatureBreath, nextHuntRoar, nextManifestRoar;
    private final Set<UUID> creatureListeners=new HashSet<>();
    private static final class Session {
        long activeUntil, nextAmbient;
        CueKind lastParanoia;
        double dread;
        long lastDread;
    }
    public PsychologicalHorror(MinecraftServer server,HorrorDirector director) { this.server=server;this.director=director; }
    private boolean eligible(ServerPlayer p) { return HorrorConfig.PSYCHOLOGICAL_ENABLED.get() && director.validHorrorTarget(p); }
    private Session session(ServerPlayer p) { return sessions.computeIfAbsent(p.getUUID(),id->new Session()); }
    private void emit(ServerPlayer p,Session s,CueKind kind,Vec3 point,float strength,long now) {
        HorrorNetwork.send(p,kind,point,Math.max(0,Math.min(1,strength)));
        s.activeUntil=Math.max(s.activeUntil,now+kind.duration+10);
        playing.add(p.getUUID());
    }
    public void plan(ServerPlayer p,DirectorPolicy.Kind kind,double pressure,long now) {
        if(!eligible(p)) return;
        Session s=session(p);
        if(now<s.nextAmbient) return;
        CueKind cue=kind==DirectorPolicy.Kind.ATMOSPHERE ? CuePolicy.atmosphere(random,pressure,HorrorConfig.SILHOUETTE_CHANCE.get()) : CueKind.BREATH;
        s.dread=ParanoiaPolicy.dread(s.dread,now-s.lastDread,pressure);s.lastDread=now;
        if(kind==DirectorPolicy.Kind.ATMOSPHERE && HorrorConfig.PARANOIA_ENABLED.get()
                && random.nextDouble()<ParanoiaPolicy.probability(HorrorConfig.PARANOIA_CHANCE.get(),s.dread)) {
            var options=new ArrayList<CueKind>();
            for(var k:CueKind.values()) if(k.paranoia() && k!=s.lastParanoia) options.add(k);
            Collections.shuffle(options,random);
            for(var k:options) if(paranoia(p,s,k,now,ParanoiaPolicy.strength(s.dread))) return;
        }
        atmosphere(p,s,cue,pressure,now);
    }
    /** Scripted beats bypass only the ambient timer. Feature and target gates remain mandatory. */
    public Vec3 storySoundPoint(ServerPlayer anchor) { return eligible(anchor)?soundPoint(anchor):null; }
    public boolean storyCue(ServerPlayer p,CueKind kind,double tension,long now,Vec3 shared) {
        if(!eligible(p) || kind.creature() || kind==CueKind.CLEAR) return false;
        Session s=session(p);
        float strength=(float)(.40+.48*Math.max(0,Math.min(1,tension/100)));
        if(kind.paranoia()) return paranoia(p,s,kind,now,strength);
        if(kind==CueKind.DOUBLE) return paranormal(p,kind,now);
        if(kind==CueKind.ECHO && (!HorrorConfig.PARANORMAL_ENABLED.get() || !HorrorConfig.ECHO_ENABLED.get())) return false;
        Vec3 point;
        if(kind==CueKind.SILHOUETTE) {
            if(!HorrorConfig.SILHOUETTES.get()) return false;
            point=apparition(p);
        } else if(shared!=null) {
            ServerLevel level=p.serverLevel(); BlockPos pos=BlockPos.containing(shared);
            if(p.position().distanceToSqr(shared)>36*36 || !level.hasChunkAt(pos)
                    || !level.getWorldBorder().isWithinBounds(pos) || !director.permitsStalkerPosition(level,shared.x,shared.z)) return false;
            point=shared;
        } else point=kind==CueKind.HEARTBEAT?p.position():soundPoint(p);
        if(point==null) return false;
        s.nextAmbient=Math.max(s.nextAmbient,now+HorrorConfig.CUE_COOLDOWN.get()*20L);
        emit(p,s,kind,point,strength,now);return true;
    }
    private boolean paranoia(ServerPlayer p,Session s,CueKind kind,long now,float strength) {
        if(!HorrorConfig.PARANOIA_ENABLED.get() || !eligible(p)) return false;
        Vec3 point=p.position();
        switch(kind) {
            case SILENCE -> { if(!HorrorConfig.SILENCE.get()) return false; }
            case MIRROR -> { if(!HorrorConfig.MIRROR.get()) return false; }
            case FLICKER -> { if(!HorrorConfig.FLICKER.get() || director.flashier().beam(p)==null) return false; }
            case ALLY -> {
                if(!HorrorConfig.ALLY.get() || !HorrorConfig.SILHOUETTES.get()) return false;
                boolean companion=false;
                for(ServerPlayer other:p.serverLevel().players()) if(other!=p && eligible(other) && other.distanceToSqr(p)<24*24) {companion=true;break;}
                if(!companion) return false;
                point=apparition(p);
            }
            case PERIPHERAL -> {
                if(!HorrorConfig.PERIPHERAL.get() || !HorrorConfig.SILHOUETTES.get()) return false;
                point=apparition(p,null,true);
            }
            default -> { return false; }
        }
        if(point==null) return false;
        s.lastParanoia=kind;s.nextAmbient=now+HorrorConfig.CUE_COOLDOWN.get()*20L;
        emit(p,s,kind,point,strength,now);return true;
    }
    private boolean atmosphere(ServerPlayer p,Session s,CueKind kind,double pressure,long now) {
        if(kind==CueKind.SILHOUETTE && !HorrorConfig.SILHOUETTES.get()) kind=CueKind.BREATH;
        Vec3 point=kind==CueKind.SILHOUETTE? apparition(p):null;
        if(kind==CueKind.SILHOUETTE && point==null) kind=CueKind.FOOTSTEPS;
        if(point==null) point=kind==CueKind.HEARTBEAT?p.position():soundPoint(p);
        if(point==null) return false;
        s.nextAmbient=now+HorrorConfig.CUE_COOLDOWN.get()*20L;
        emit(p,s,kind,point,(float)(0.40+0.60*Math.max(0,Math.min(1,pressure/100))),now);
        return true;
    }
    public String debug(ServerPlayer p,CueKind kind,long now) {
        if(!eligible(p)) return "Rejected: night, protected target or psychological horror disabled";
        if(kind.creature() || kind==CueKind.CLEAR) return "Rejected: creature cues are played by an active encounter";
        if(kind==CueKind.SILHOUETTE && !HorrorConfig.SILHOUETTES.get()) return "Rejected: silhouettes disabled";
        Session s=session(p);
        if(kind.paranoia()) return paranoia(p,s,kind,now,.8F)?"Sent "+kind:"Rejected: disabled or no eligible cue context";
        if(kind==CueKind.DOUBLE || kind==CueKind.ECHO) return paranormal(p,kind,now)?"Sent "+kind:"Rejected: disabled or no safe paranormal cue position";
        if(kind==CueKind.SILHOUETTE) {
            Vec3 point=apparition(p);
            if(point==null) return "Rejected: no valid visible dark position";
            s.nextAmbient=now+HorrorConfig.CUE_COOLDOWN.get()*20L;
            emit(p,s,kind,point,0.8F,now); return "Sent SILHOUETTE";
        }
        return atmosphere(p,s,kind,80,now)?"Sent "+kind:"Rejected: no safe sound position";
    }
    /** Personal illusions: both positions are validated before sending either. No entities or damage. */
    public boolean paranormal(ServerPlayer p,CueKind kind,long now) {
        if(!eligible(p) || !HorrorConfig.PARANORMAL_ENABLED.get()) return false;
        Session s=session(p);
        if(kind==CueKind.DOUBLE && HorrorConfig.DOUBLE_ENABLED.get() && HorrorConfig.SILHOUETTES.get()) {
            Vec3 a=apparition(p),b=a==null?null:apparition(p,a);
            if(a==null || b==null) return false;
            emit(p,s,kind,a,.72F,now);emit(p,s,kind,b,.72F,now);return true;
        }
        if(kind==CueKind.ECHO && HorrorConfig.ECHO_ENABLED.get()) {
            Vec3 point=soundPoint(p);
            if(point==null) return false;
            emit(p,s,kind,point,.65F,now);return true;
        }
        return false;
    }
    public void feint(StalkerEntity mob,long now) {
        if(HorrorConfig.PSYCHOLOGICAL_ENABLED.get()) creatureCue(mob,CueKind.CREATURE_RETREAT,now,.72F);
    }
    /** Runs after entity AI, validates current world and target before every new cue. */
    public void tick(long now,StalkerEncounter encounter) {
        UUID target=encounter==null?null:encounter.targetId();
        if(!Objects.equals(encounterTarget,target)) {
            if(encounterTarget!=null) clearActive(encounterTarget);
            encounterTarget=target;
        }
        creatureAudio(now,encounter);
        if(now%5!=0) return;
        for(UUID id:List.copyOf(playing)) {
            ServerPlayer p=server.getPlayerList().getPlayer(id); Session s=sessions.get(id);
            if(p==null || !eligible(p)) clearActive(id);
            else if(s==null || now>=s.activeUntil) clearActive(id);
        }
    }
    /** Actual creature cues are shared only with eligible players nearby, unlike hallucinations.
     * Server state transitions own timing. Clients use the existing bounded sound queue. */
    private void creatureAudio(long now, StalkerEncounter encounter) {
        boolean live=encounter!=null && encounter.mob().isAlive() && !encounter.mob().isRemoved()
                && HorrorConfig.PSYCHOLOGICAL_ENABLED.get();
        UUID id=live?encounter.mob().getUUID():null;
        if(!Objects.equals(id,audibleEncounter)) {
            for(UUID listener:List.copyOf(creatureListeners)) clearActive(listener);
            creatureListeners.clear(); audibleEncounter=id; audibleState=null;
            resetMovement(null);
            nextCreatureStep=now;
            nextCreatureBreath=now+30;
            nextHuntRoar=now;
            nextManifestRoar=now;
        }
        if(!live) return;
        // Remove expired listeners, but retain anyone with a live cue for encounter-end cleanup.
        if(now%5==0) creatureListeners.removeIf(listener->!playing.contains(listener));
        if(encounter.phased()) { resetMovement(encounter.mob().position());return; }
        var mob=encounter.mob(); var state=encounter.state();
        if(state!=audibleState) {
            audibleState=state;
            switch(state) {
                case MANIFESTING -> {
                    if(now>=nextManifestRoar) {
                        creatureCue(mob,CueKind.CREATURE_MANIFEST,now,.78F);
                        nextManifestRoar=now+280;
                        nextCreatureBreath=now+CueKind.CREATURE_MANIFEST.duration+10;
                    }
                }
                case WINDUP -> creatureCue(mob,CueKind.CREATURE_STRIKE,now,.64F);
                case RETREATING -> creatureCue(mob,CueKind.CREATURE_RETREAT,now,.72F);
                default -> { }
            }
        }
        boolean chasing=state==StalkerState.CHASING;
        if(chasing && now>=nextHuntRoar) {
            creatureCue(mob,CueKind.CREATURE_HUNT,now,.94F);
            nextHuntRoar=now+PursuitPolicy.roarDelay(random);
            nextCreatureBreath=now+CueKind.CREATURE_HUNT.duration+14;
        }
        if(now>=nextCreatureBreath && (chasing || state==StalkerState.OBSERVING || state==StalkerState.FOLLOWING || state==StalkerState.SEARCHING)) {
            creatureCue(mob,CueKind.CREATURE_BREATH,now,chasing?.78F:.52F);
            nextCreatureBreath=now+(chasing?67:105)+random.nextInt(39);
        }
        movementAudio(mob,state,now);
    }

    private void resetMovement(Vec3 position) {
        lastStepPosition=position;
        lastMovement=null;
        movementDistance=0;
    }

    private void movementAudio(StalkerEntity mob,StalkerState state,long now) {
        Vec3 position=mob.position();
        if(lastStepPosition==null || state==StalkerState.OBSERVING || state==StalkerState.MANIFESTING || state==StalkerState.WINDUP) {
            resetMovement(position);
            return;
        }
        Vec3 delta=position.subtract(lastStepPosition);
        lastStepPosition=position;
        CueKind movement=switch(mob.visualMotion()) {
            case StalkerEntity.MOTION_CLIMB -> CueKind.CREATURE_CLIMB;
            case StalkerEntity.MOTION_CRAWL -> CueKind.CREATURE_CRAWL;
            case StalkerEntity.MOTION_SWIM, StalkerEntity.MOTION_VAULT -> null;
            default -> mob.crawling()?CueKind.CREATURE_CRAWL:mob.onGround()?CueKind.CREATURE_STEP:null;
        };
        if(movement!=lastMovement || delta.lengthSqr()>1.44) {
            lastMovement=movement;
            movementDistance=0;
            return;
        }
        if(movement==null) return;
        double travel=movement==CueKind.CREATURE_CLIMB?delta.length():delta.horizontalDistance();
        if(travel<.025) return;
        boolean chasing=state==StalkerState.CHASING;
        double stepDistance=movement==CueKind.CREATURE_STEP?(chasing?1.10:.72):.65;
        movementDistance=Math.min(stepDistance,movementDistance+travel);
        if(now<nextCreatureStep || movementDistance<stepDistance) return;
        creatureCue(mob,movement,now,movement==CueKind.CREATURE_STEP && chasing?.82F:.66F);
        movementDistance=0;
        nextCreatureStep=now+(movement==CueKind.CREATURE_STEP && chasing?7:10)+random.nextInt(3);
    }

    private void creatureCue(StalkerEntity mob,CueKind cue,long now,float strength) {
        double radius=switch(cue) {
            case CREATURE_HUNT -> 36;
            case CREATURE_MANIFEST -> 30;
            case CREATURE_CRAWL -> 14;
            case CREATURE_CLIMB, CREATURE_BREATH -> 18;
            default -> 20;
        };
        Vec3 point=switch(cue) {
            case CREATURE_BREATH, CREATURE_HUNT, CREATURE_MANIFEST -> mob.getEyePosition().add(0,-.17,0);
            case CREATURE_CLIMB -> mob.getEyePosition().add(0,-.6,0);
            case CREATURE_STEP, CREATURE_CRAWL -> mob.position().add(0,.12,0);
            default -> mob.position().add(0,.8,0);
        };
        for(ServerPlayer p:((ServerLevel)mob.level()).players()) {
            if(p.distanceToSqr(point)>radius*radius || !eligible(p)) continue;
            creatureListeners.add(p.getUUID());
            emit(p,session(p),cue,point,strength,now);
        }
    }
    private void clearActive(UUID id) {
        if(!playing.remove(id)) return;
        ServerPlayer p=server.getPlayerList().getPlayer(id);
        if(p!=null) HorrorNetwork.clear(p);
        Session s=sessions.get(id);if(s!=null)s.activeUntil=0;
    }
    public void reset(ServerPlayer p) {
        UUID id=p.getUUID();
        if(playing.contains(id)) clearActive(id);
        else HorrorNetwork.clear(p); // explicit reset also reaches a lagging client
    }
    public void end() {
        for(UUID id:List.copyOf(playing)) clearActive(id);
        playing.clear();sessions.clear();encounterTarget=null;
        creatureListeners.clear();audibleEncounter=null;audibleState=null;resetMovement(null);
    }
    public String describe(ServerPlayer p,long now) {
        Session s=sessions.get(p.getUUID());
        return s==null?"horror: no cues":"horror: active="+playing.contains(p.getUUID())+" cueCooldown="+Math.max(0,(s.nextAmbient-now+19)/20)+"s";
    }
    private Vec3 soundPoint(ServerPlayer p) {
        ServerLevel level=p.serverLevel(); Vec3 look=p.getLookAngle();
        double base=Math.atan2(look.z,look.x)+Math.PI;
        for(int i=0;i<12;i++) {
            double a=base+(random.nextDouble()-0.5)*Math.PI*1.4,d=4+random.nextDouble()*7;
            Vec3 point=p.position().add(Math.cos(a)*d,0.6,Math.sin(a)*d);
            BlockPos pos=BlockPos.containing(point);
            if(level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos) && director.permitsStalkerPosition(level,point.x,point.z)) return point;
        }
        return null;
    }
    private static boolean loadedRay(ServerLevel level,Vec3 a,Vec3 b) {
        return level.hasChunksAt(BlockPos.containing(Math.min(a.x,b.x)-1,Math.min(a.y,b.y),Math.min(a.z,b.z)-1),
                BlockPos.containing(Math.max(a.x,b.x)+1,Math.max(a.y,b.y),Math.max(a.z,b.z)+1));
    }
    private Vec3 apparition(ServerPlayer p) { return apparition(p,null); }
    private Vec3 apparition(ServerPlayer p,Vec3 exclude) { return apparition(p,exclude,false); }
    private Vec3 apparition(ServerPlayer p,Vec3 exclude,boolean peripheral) {
        ServerLevel level=p.serverLevel();Vec3 eye=p.getEyePosition(),look=p.getLookAngle();
        double base=Math.atan2(look.z,look.x);
        for(int i=0;i<24;i++) {
            double a=base+(random.nextBoolean()?1:-1)*(peripheral?.85+random.nextDouble()*.32:.18+random.nextDouble()*.45),d=12+random.nextDouble()*10;
            BlockPos center=BlockPos.containing(p.getX()+Math.cos(a)*d,p.getY(),p.getZ()+Math.sin(a)*d);
            for(int y:new int[]{0,1,-1,2,-2,3,-3}) {
                BlockPos feet=center.offset(0,y,0);Vec3 pos=Vec3.atBottomCenterOf(feet),head=pos.add(0,1.5,0);
                if(exclude!=null && exclude.distanceToSqr(pos)<36) continue;
                if(feet.getY()<=level.getMinBuildHeight() || feet.getY()+3>=level.getMaxBuildHeight()
                        || !level.hasChunksAt(feet.offset(-1,-1,-1),feet.offset(1,3,1))
                        || !level.getWorldBorder().isWithinBounds(feet) || !director.permitsStalkerPosition(level,pos.x,pos.z)
                        || level.getBrightness(LightLayer.BLOCK,feet.above())>=HorrorConfig.DARK_LIGHT.get()
                        || !level.getBlockState(feet.below()).isFaceSturdy(level,feet.below(),Direction.UP)) continue;
                AABB box=new AABB(pos.x-0.31,pos.y,pos.z-0.31,pos.x+0.31,pos.y+1.95,pos.z+0.31);
                if(!level.noCollision(p,box) || level.containsAnyLiquid(box) || look.dot(head.subtract(eye).normalize())<(peripheral?.30:.63)) continue;
                // No raycast across an unloaded chunk: check the whole XZ bounding rectangle first.
                if(!loadedRay(level,eye,head)) continue;
                if(level.clip(new ClipContext(eye,head,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()==HitResult.Type.MISS) return pos;
            }
        }
        return null;
    }
}
