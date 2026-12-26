package com.makar.leshy.ai;

import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.HorrorDirector;
import com.makar.leshy.entity.StalkerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Encounter-local evidence only. Raw positions are used by sensors, never by navigation. */
public final class PredatorSenses {
    public record Contact(Vec3 point, Vec3 velocity, long time, double certainty, boolean sight, String source) {
        public double confidence(long now) {
            return certainty*Math.max(0,1-(now-time)/(HorrorConfig.MEMORY_SECONDS.get()*20.0));
        }
        public boolean fresh(long now) { return confidence(now)>.06; }
    }
    private record Motion(Vec3 point, long time, boolean grounded) {}
    private final Map<UUID,Contact> contacts=new HashMap<>();
    private final Map<UUID,Motion> motion=new HashMap<>();
    private final Set<UUID> visible=new HashSet<>();
    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private final Random random;
    private long nextSample;
    public PredatorSenses(HorrorDirector director, StalkerEntity mob, ServerLevel level, Random random) {
        this.director=director;this.mob=mob;this.level=level;this.random=random;
    }
    public Contact contact(UUID id) { return contacts.get(id); }
    public boolean visible(UUID id) { return visible.contains(id); }
    public void forget(UUID id) { contacts.remove(id); motion.remove(id); visible.remove(id); }
    public void seed(ServerPlayer p,long now) {
        // Director supplies only an approximate initial lead, not a live GPS feed.
        visible.remove(p.getUUID());
        contacts.put(p.getUUID(),new Contact(blur(p.position(),3),Vec3.ZERO,now,.65,false,"lead"));
    }
    public void confirmHit(ServerPlayer p,long now) {
        confirmSight(p,now,"close attack");
    }
    public void confirmSight(ServerPlayer p,long now,String source) {
        visible.add(p.getUUID());
        Contact old=contacts.get(p.getUUID());
        Vec3 velocity=old!=null && old.sight() && now-old.time()<=15?old.velocity():Vec3.ZERO;
        contacts.put(p.getUUID(),new Contact(p.position(),velocity,now,1,true,source));
    }
    private Vec3 blur(Vec3 p,double radius) {
        double angle=random.nextDouble()*Math.PI*2, r=Math.sqrt(random.nextDouble())*radius;
        return p.add(Math.cos(angle)*r,0,Math.sin(angle)*r);
    }
    private boolean loadedRay(Vec3 a,Vec3 b) {
        return level.hasChunksAt(BlockPos.containing(Math.min(a.x,b.x),Math.min(a.y,b.y),Math.min(a.z,b.z)),
                BlockPos.containing(Math.max(a.x,b.x),Math.max(a.y,b.y),Math.max(a.z,b.z)));
    }
    private boolean line(ServerPlayer p) { return loadedRay(mob.getEyePosition(),p.getEyePosition()) && mob.hasLineOfSight(p); }
    /** Actual sight: distance, body orientation, block light and physical occlusion. */
    public boolean see(ServerPlayer p) {
        if(p==null || p.serverLevel()!=level || !level.hasChunkAt(p.blockPosition())) return false;
        Vec3 delta=p.getEyePosition().subtract(mob.getEyePosition());
        double distance=delta.length();
        if(distance>HorrorConfig.SIGHT_RANGE.get() || p.isInvisible() && distance>3) return false;
        if(distance>6 && mob.getLookAngle().dot(delta.normalize())<-.20) return false;
        int light=level.getBrightness(LightLayer.BLOCK,BlockPos.containing(p.getEyePosition()));
        double factor=.57+.43*light/15.0;
        if(p.isCrouching()) factor*=.78;
        if(p.isSprinting()) factor=Math.min(1,factor+.16);
        if(distance>Math.max(6,HorrorConfig.SIGHT_RANGE.get()*factor)) return false;
        return line(p);
    }
    /** Source point is captured on the server. Occlusion muffles sound, not perfect hearing. */
    public void noise(ServerPlayer p,Vec3 origin,double radius,long now,String source) {
        if(p.serverLevel()!=level || !Double.isFinite(radius) || radius<=0) return;
        radius=Math.min(radius,HorrorConfig.HEARING_RANGE.get());
        double distance=mob.position().distanceTo(origin);
        if(!Double.isFinite(distance) || distance>radius || !director.validEncounterTarget(p) || !loadedRay(mob.getEyePosition(),origin)) return;
        boolean clear=level.clip(new net.minecraft.world.level.ClipContext(mob.getEyePosition(),origin.add(0,.5,0),
                net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,mob)).getType()==net.minecraft.world.phys.HitResult.Type.MISS;
        double effective=radius*(clear?1:.55);
        if(distance>effective) return;
        UUID id=p.getUUID();
        Contact old=contacts.get(id);
        if(old!=null && old.sight() && now-old.time()<=8) return;
        double certainty=.45+.45*(1-distance/effective);
        contacts.put(id,new Contact(blur(origin,(clear?1.5:3.0)+distance*.07),Vec3.ZERO,now,certainty,false,source));
    }
    public void sample(long now,UUID current) {
        if(now<nextSample) return;
        nextSample=now+5;
        visible.clear();
        contacts.entrySet().removeIf(e->!e.getValue().fresh(now));
        motion.entrySet().removeIf(e->now-e.getValue().time()>20);
        // Current target first, then nearest candidates; cap expensive checks each sample.
        var nearby=new ArrayList<ServerPlayer>();
        double max=Math.max(HorrorConfig.SIGHT_RANGE.get(),HorrorConfig.HEARING_RANGE.get());
        for(ServerPlayer p:level.players()) if(p.distanceToSqr(mob)<=max*max) nearby.add(p);
        nearby.sort(Comparator.comparingDouble(p->p.getUUID().equals(current)?-1:p.distanceToSqr(mob)));
        int checked=0;
        for(ServerPlayer p:nearby) {
            if(checked++>=32) break;
            UUID id=p.getUUID();
            if(!director.validEncounterTarget(p)) { forget(id);continue; }
            Vec3 position=p.position();
            Motion prev=motion.put(id,new Motion(position,now,p.onGround()));
            double moved=prev==null?0:position.distanceTo(prev.point());
            if(see(p)) {
                visible.add(id);
                Contact old=contacts.get(id);
                Vec3 velocity=Vec3.ZERO;
                if(old!=null && old.sight() && now>old.time() && now-old.time()<=15) {
                    Vec3 diff=position.subtract(old.point()).scale(1.0/(now-old.time()));
                    if(diff.lengthSqr()<=.64) velocity=new Vec3(diff.x,0,diff.z);
                }
                contacts.put(id,new Contact(position,velocity,now,1,true,"sight"));
            } else if(prev!=null && moved>.12 && moved<5) {
                boolean landed=p.onGround()&&!prev.grounded();
                double radius=HorrorConfig.HEARING_RANGE.get()*(landed?.65:p.isSprinting()?.72:p.isCrouching()?.13:.37);
                noise(p,position,radius,now,landed?"landing":"steps");
            }
        }
    }
    public String status(UUID id,long now) {
        Contact c=contacts.get(id);
        return c==null?"no evidence":String.format(Locale.ROOT,"%s last=%s age=%.1fs confidence=%.2f visible=%s contacts=%d",c.source(),BlockPos.containing(c.point()).toShortString(),(now-c.time())/20.0,c.confidence(now),visible(id),contacts.size());
    }
}
