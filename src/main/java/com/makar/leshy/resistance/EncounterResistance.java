package com.makar.leshy.resistance;

import com.makar.leshy.compat.FlashierBridge;
import com.makar.leshy.compat.TaczBridge;
import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.HorrorDirector;
import com.makar.leshy.entity.StalkerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Server-only, owned by one encounter. No persistent rewards, chunk tickets or packets from clients. */
public final class EncounterResistance {
    private static final int STEP = 5, HIT_WINDOW = 40;
    private static final double MAX_RANGE = 64;
    private final ResistanceMeter meter = new ResistanceMeter();
    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private final FlashierBridge lights;
    private final Map<UUID,Hit> hits = new HashMap<>();
    private final Map<UUID,Double> beams = new HashMap<>();
    private long nextSample, lastSample = Long.MIN_VALUE;
    private boolean coordinated, banished;
    private int shooters;
    private double beamTotal;
    private static final class Hit { double pending; long last; long gunLast=-1; }
    public EncounterResistance(HorrorDirector director, StalkerEntity mob, ServerLevel level, FlashierBridge lights) {
        this.director=director; this.mob=mob; this.level=level; this.lights=lights;
    }
    public boolean enabled() { return HorrorConfig.RESISTANCE_ENABLED.get(); }
    public boolean banished() { return banished; }
    public double speedMultiplier() { return beamTotal > 0 ? Math.max(.25, 1 - HorrorConfig.LIGHT_SLOW.get() * Math.min(1,beamTotal)) : 1; }
    public boolean interruptsAttack() { return beamTotal >= .65 && meter.pressure() >= HorrorConfig.INTERRUPT_PRESSURE.get(); }
    public double lightLevel() { return enabled()?Math.min(1,beamTotal):0; }
    public double pressureLevel() { return enabled()?meter.pressure()/100.0:0; }
    public boolean repelled() { return meter.repelled(); }
    public String status() {
        return String.format(Locale.ROOT,"resistance=%.1f/100 light=%.2f sources=%d shooters=%d coordinated=%s banished=%s",meter.pressure(),beamTotal,beams.size(),shooters,coordinated,banished);
    }
    private boolean eligible(ServerPlayer p) {
        return p != null && p.serverLevel()==level && p.distanceToSqr(mob)<=MAX_RANGE*MAX_RANGE && director.validEncounterTarget(p);
    }
    /** Final Forge damage before health application; a valid hit builds suppression, not a farmable kill. */
    public float damage(DamageSource source, float amount, long now, boolean retreating) {
        if (!enabled() || source.is(DamageTypes.GENERIC_KILL)) return amount;
        if (!Float.isFinite(amount) || amount <= 0) return 0;
        if (!(source.getEntity() instanceof ServerPlayer p)) return amount; // environmental / NPC damage remains ordinary
        if (!eligible(p) || retreating) return 0;
        if (hits.size() < 128 || hits.containsKey(p.getUUID())) {
            Hit hit = hits.computeIfAbsent(p.getUUID(),id->new Hit());
            // TaCZ can split one hit into two damage sources. A bounded sample prevents a shotgun or burst from instant banishment.
            if (now-hit.last > HIT_WINDOW) hit.pending=0;
            boolean gun=TaczBridge.bullet(source);
            hit.pending=Math.min(8,hit.pending + Math.min(8,amount)*(gun?1:HorrorConfig.MELEE_SUPPRESSION.get()));
            hit.last=now; if (gun) hit.gunLast=now;
        }
        double multiplier = beamTotal > 0 ? HorrorConfig.LIT_DAMAGE_MULTIPLIER.get() : HorrorConfig.UNLIT_DAMAGE_MULTIPLIER.get();
        return (float)Math.min(amount*multiplier,Math.max(0,mob.getHealth()-1));
    }
    public void sample(long now) {
        if (!enabled()) { meter.clear(); hits.clear(); beams.clear(); beamTotal=0; shooters=0; coordinated=false; lastSample=Long.MIN_VALUE; nextSample=now; return; }
        if (now < nextSample) return;
        double dt=lastSample==Long.MIN_VALUE ? STEP/20.0 : Math.min(STEP,Math.max(0,now-lastSample))/20.0;
        lastSample=now; nextSample=now+STEP;
        beams.clear(); beamTotal=0; shooters=0; coordinated=false;
        Vec3 center=mob.position().add(0,mob.getBbHeight()*.6,0);
        Set<UUID> eligibleIds=new HashSet<>();
        for (ServerPlayer p:level.players()) {
            if (!eligible(p)) continue;
            UUID id=p.getUUID(); eligibleIds.add(id);
            var beam=lights.beam(p);
            if (beam==null) continue;
            Vec3 eye=p.getEyePosition(); Vec3 delta=center.subtract(eye);
            double distance=delta.length();
            double strength=BeamGeometry.strength(distance,p.getLookAngle().dot(delta.normalize()),beam.range(),beam.halfAngle(),beam.brightness());
            if (strength<=.05 || !clearRay(eye,center,p)) continue;
            beams.put(id,strength); beamTotal=Math.min(1.75,beamTotal+strength);
        }
        double fire=0;
        for (var it=hits.entrySet().iterator();it.hasNext();) {
            var entry=it.next(); var hit=entry.getValue();
            if (!eligibleIds.contains(entry.getKey()) || now-hit.last>HIT_WINDOW) { it.remove(); continue; }
            boolean recentGun=hit.gunLast>=0 && now-hit.gunLast<=HIT_WINDOW;
            if (recentGun) shooters++;
            fire=Math.min(2,fire+Math.min(1,hit.pending/4));
            hit.pending=0;
            if (recentGun && !beams.isEmpty() && (beams.size()>1 || !beams.containsKey(entry.getKey()))) coordinated=true;
        }
        meter.advance(dt,beamTotal,fire,coordinated,HorrorConfig.LIGHT_RATE.get(),HorrorConfig.FIRE_RATE.get(),
                HorrorConfig.RESISTANCE_DECAY.get(),HorrorConfig.TEAM_MULTIPLIER.get());
        if (meter.repelled() && coordinated) banished=true;
    }
    private boolean clearRay(Vec3 start, Vec3 end, ServerPlayer player) {
        BlockPos a=BlockPos.containing(Math.min(start.x,end.x),Math.min(start.y,end.y),Math.min(start.z,end.z));
        BlockPos b=BlockPos.containing(Math.max(start.x,end.x),Math.max(start.y,end.y),Math.max(start.z,end.z));
        if (!level.hasChunksAt(a,b)) return false;
        return level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player)).getType()==HitResult.Type.MISS;
    }
}
