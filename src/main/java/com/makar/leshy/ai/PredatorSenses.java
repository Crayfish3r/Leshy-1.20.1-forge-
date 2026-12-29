package com.makar.leshy.ai;

import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.HorrorDirector;
import com.makar.leshy.entity.StalkerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Encounter-local observation. Navigation receives evidence, never the tracked player's hidden coordinates. */
public final class PredatorSenses {
    public record Contact(Vec3 point,Vec3 velocity,long time,double certainty,boolean sight,String source) {
        public double confidence(long now) {
            return certainty*Math.max(0,1-(now-time)/(HorrorConfig.MEMORY_SECONDS.get()*20.0));
        }
        public boolean fresh(long now) {return confidence(now)>.06;}
    }

    private record Motion(Vec3 point,long time,boolean grounded,boolean water) {}
    private final Map<UUID,Contact> sightings=new HashMap<>();
    private final Map<UUID,Contact> sounds=new HashMap<>();
    private final Map<UUID,Motion> motion=new HashMap<>();
    private final Set<UUID> visible=new HashSet<>();
    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private final java.util.Random random;
    private long nextTarget, nextOthers;

    public PredatorSenses(HorrorDirector director,StalkerEntity mob,ServerLevel level,java.util.Random random) {
        this.director=director;
        this.mob=mob;
        this.level=level;
        this.random=random;
    }

    public Contact lastSight(UUID id) {return sightings.get(id);}
    public Contact lastSound(UUID id) {return sounds.get(id);}
    public boolean visible(UUID id) {return visible.contains(id);}
    public Contact contact(UUID id,long now) {
        Contact sight=sightings.get(id), sound=sounds.get(id);
        if(visible(id) && sight!=null) return sight;
        if(sound!=null && sound.fresh(now) && (sight==null || !sight.fresh(now) || sound.time()>sight.time()+6)) return sound;
        return sight!=null && sight.fresh(now)?sight:null;
    }

    public void forget(UUID id) {
        sightings.remove(id);
        sounds.remove(id);
        motion.remove(id);
        visible.remove(id);
    }

    public void seed(ServerPlayer p,long now) {
        UUID id=p.getUUID();
        forget(id);
        sounds.put(id,new Contact(blur(p.position(),3),Vec3.ZERO,now,.55,false,"director lead"));
    }

    public void confirmHit(ServerPlayer p,long now) {confirmSight(p,now,"retaliation sight");}

    public void confirmSight(ServerPlayer p,long now,String source) {
        UUID id=p.getUUID();
        visible.add(id);
        Contact old=sightings.get(id);
        Vec3 point=p.position(), velocity=Vec3.ZERO;
        if(old!=null && now>old.time() && now-old.time()<=12) {
            Vec3 delta=point.subtract(old.point()).scale(1.0/(now-old.time()));
            if(delta.lengthSqr()<=.64) velocity=new Vec3(delta.x,0,delta.z);
        }
        sightings.put(id,new Contact(point,velocity,now,1,true,source));
    }

    private Vec3 blur(Vec3 point,double radius) {
        double angle=random.nextDouble()*Math.PI*2, length=Math.sqrt(random.nextDouble())*radius;
        return point.add(Math.cos(angle)*length,0,Math.sin(angle)*length);
    }

    private boolean loadedRay(Vec3 a,Vec3 b) {
        return level.hasChunksAt(BlockPos.containing(Math.min(a.x,b.x),Math.min(a.y,b.y),Math.min(a.z,b.z)),
                BlockPos.containing(Math.max(a.x,b.x),Math.max(a.y,b.y),Math.max(a.z,b.z)));
    }

    public boolean see(ServerPlayer p) {return see(p,false);}

    private boolean see(ServerPlayer p,boolean alert) {
        if(p==null || p.serverLevel()!=level || !level.hasChunkAt(p.blockPosition())) return false;
        Vec3 eye=mob.getEyePosition(), delta=p.getEyePosition().subtract(eye);
        double distance=delta.length();
        if(distance>HorrorConfig.SIGHT_RANGE.get() || p.isInvisible() && distance>3) return false;
        if(distance>(alert?9:6) && mob.getLookAngle().dot(delta.normalize())<(alert?-.43:-.20)) return false;
        BlockPos head=BlockPos.containing(p.getEyePosition());
        if(!level.hasChunkAt(head)) return false;
        double factor=(alert?.67:.57)+(alert?.33:.43)*level.getBrightness(LightLayer.BLOCK,head)/15.0;
        if(p.isCrouching()) factor*=.79;
        if(p.isSprinting()) factor=Math.min(1,factor+.16);
        return distance<=Math.max(6,HorrorConfig.SIGHT_RANGE.get()*factor)
                && loadedRay(eye,p.getEyePosition()) && mob.hasLineOfSight(p);
    }

    /** The source coordinates are sensor input only. Occluded hearing reports an uncertain bearing and floor. */
    public void noise(ServerPlayer p,Vec3 origin,double radius,long now,String source) {
        if(p.serverLevel()!=level || !Double.isFinite(radius) || radius<=0) return;
        Vec3 listener=mob.getEyePosition(), sound=origin.add(0,.35,0);
        double distance=mob.position().distanceTo(origin);
        radius=Math.min(radius,HorrorConfig.HEARING_RANGE.get());
        if(!Double.isFinite(distance) || distance>radius || !director.validEncounterTarget(p) || !loadedRay(listener,sound)) return;
        UUID id=p.getUUID();
        Contact last=sounds.get(id);
        if(last!=null && now-last.time()<4 && last.certainty()>.42 && (source.equals("steps") || source.equals("swim"))) return;
        boolean clear=level.clip(new ClipContext(listener,sound,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mob))
                .getType()==HitResult.Type.MISS;
        double effective=radius*(clear?1:.53);
        if(distance>effective) return;
        Contact seen=sightings.get(id);
        if(seen!=null && now-seen.time()<5 && visible(id)) return;
        double certainty=(clear?.55:.33)+.36*(1-distance/effective);
        Vec3 estimate;
        if(clear) {
            estimate=blur(origin,.62+distance*.035);
        } else {
            Vec3 relative=origin.subtract(mob.position());
            double bearing=Math.atan2(relative.z,relative.x);
            bearing=Math.rint(bearing/.23)*.23+(random.nextDouble()-.5)*.24;
            double range=Math.max(1,Math.rint(relative.horizontalDistance()/2.0)*2+(random.nextDouble()-.5)*1.5);
            double floor=mob.getY()+Math.rint(relative.y/1.5)*1.5;
            estimate=new Vec3(mob.getX()+Math.cos(bearing)*range,floor,mob.getZ()+Math.sin(bearing)*range);
            if(last!=null && now-last.time()<=18 && last.point().distanceToSqr(estimate)<12)
                estimate=last.point().lerp(estimate,.4);
        }
        sounds.put(id,new Contact(estimate,Vec3.ZERO,now,certainty,false,clear?source:"muffled "+source));
    }

    public void sample(long now,ServerPlayer target,boolean alert,boolean otherPlayers) {
        UUID current=target.getUUID();
        if(now>=nextTarget) {
            nextTarget=now+(alert && target.distanceToSqr(mob)<=36?1:alert?2:4);
            observe(target,now,alert);
        }
        if(now<nextOthers) return;
        nextOthers=now+10;
        visible.removeIf(id->!id.equals(current));
        // Retain the last genuine sight and sound for the separate bounded lost-target phase.
        sightings.entrySet().removeIf(e->!e.getKey().equals(current) && !e.getValue().fresh(now));
        sounds.entrySet().removeIf(e->!e.getKey().equals(current) && !e.getValue().fresh(now));
        motion.entrySet().removeIf(e->now-e.getValue().time()>24);
        if(!otherPlayers) return;
        var nearby=new ArrayList<ServerPlayer>();
        double range=Math.max(HorrorConfig.SIGHT_RANGE.get(),HorrorConfig.HEARING_RANGE.get());
        for(ServerPlayer p:level.players()) if(p!=target && p.distanceToSqr(mob)<=range*range) nearby.add(p);
        nearby.sort(Comparator.comparingDouble(p->p.distanceToSqr(mob)));
        for(int i=0;i<Math.min(8,nearby.size());i++) {
            ServerPlayer p=nearby.get(i);
            if(director.validEncounterTarget(p)) observe(p,now,false);
        }
    }

    private void observe(ServerPlayer p,long now,boolean alert) {
        UUID id=p.getUUID();
        Vec3 point=p.position();
        Motion previous=motion.put(id,new Motion(point,now,p.onGround(),p.isInWater()));
        if(see(p,alert)) {
            confirmSight(p,now,"sight");
            return;
        }
        visible.remove(id);
        if(previous==null || now<=previous.time() || now-previous.time()>12
                || point.distanceToSqr(previous.point())>25) return;
        boolean landing=p.onGround()&&!previous.grounded();
        boolean splash=p.isInWater()&&!previous.water();
        double horizontal=point.subtract(previous.point()).horizontalDistance();
        if(!landing && !splash && (horizontal<.065 || !p.onGround()&&!p.isInWater())) return;
        double amount=splash?.64:landing?.60:p.isInWater()?.31:p.isSprinting()?.68:p.isCrouching()?.09:.33;
        noise(p,point,HorrorConfig.HEARING_RANGE.get()*amount,now,splash?"splash":landing?"landing":p.isInWater()?"swim":"steps");
    }

    public String status(UUID id,long now) {
        return "visible="+visible(id)+" sight="+describe(lastSight(id),now)+" hearing="+describe(lastSound(id),now);
    }

    private static String describe(Contact c,long now) {
        return c==null?"-":String.format(Locale.ROOT,"%s@%s %.1fs conf=%.2f",c.source(),
                BlockPos.containing(c.point()).toShortString(),(now-c.time())/20.0,c.confidence(now));
    }
}
