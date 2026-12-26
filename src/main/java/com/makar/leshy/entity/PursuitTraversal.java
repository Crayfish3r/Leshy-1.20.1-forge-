package com.makar.leshy.entity;

import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.HorrorDirector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Bounded physical traversal; no teleport, block edits, noPhysics or chunk tickets. */
final class PursuitTraversal {
    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private Vec3 landing;
    private long until, nextJump;
    private boolean climbed;
    private int jumps, climbs;
    PursuitTraversal(HorrorDirector d,StalkerEntity m,ServerLevel l) {director=d;mob=m;level=l;}
    private boolean loaded(BlockPos p) {return level.hasChunksAt(p.offset(-1,-1,-1),p.offset(1,3,1));}
    private boolean safe(Vec3 p) {
        BlockPos at=BlockPos.containing(p);
        if(!loaded(at) || at.getY()<=level.getMinBuildHeight() || at.getY()+3>=level.getMaxBuildHeight()) return false;
        if(!director.permitsStalkerPosition(level,p.x,p.z)) return false;
        AABB box=mob.getDimensions(mob.getPose()).makeBoundingBox(p).deflate(.015);
        return level.getWorldBorder().isWithinBounds(box) && level.noCollision(mob,box) && !level.containsAnyLiquid(box);
    }
    private boolean ground(Vec3 p) {
        BlockPos b=BlockPos.containing(p);
        return safe(p)&&level.getBlockState(b.below()).isFaceSturdy(level,b.below(),Direction.UP);
    }
    void cancel() {
        if(landing!=null || climbed) {Vec3 v=mob.getDeltaMovement();mob.setDeltaMovement(0,v.y,0);}
        landing=null;climbed=false;
    }
    int motion() {return landing!=null?2:climbed?3:0;}
    String status(){return "jump="+jumps+" climbTicks="+climbs+" traversal="+(landing!=null?"jump":climbed?"climb":"ground");}
    /** A ladder is a real climbable block, not a free vertical flight. */
    boolean climb(Vec3 known) {
        if(!HorrorConfig.CLIMB_ENABLED.get() || known.y<mob.getY()+.25) {climbed=false;return false;}
        BlockPos b=mob.blockPosition();
        if(!loaded(b) || !mob.onClimbable() || !level.getBlockState(b).is(BlockTags.CLIMBABLE)) {climbed=false;return false;}
        Vec3 p=mob.position(); double dx=b.getX()+.5-p.x,dz=b.getZ()+.5-p.z;
        Vec3 step=new Vec3(Math.max(-.1,Math.min(.1,dx)),.23,Math.max(-.1,Math.min(.1,dz)));
        if(!safe(p.add(step))) {climbed=false;return false;}
        mob.getNavigation().stop();mob.setDeltaMovement(step);climbed=true;climbs++;return true;
    }
    BlockPos ladderNear(Vec3 known) {
        if(!HorrorConfig.CLIMB_ENABLED.get() || known.y<mob.getY()+1.5) return null;
        BlockPos base=mob.blockPosition(); BlockPos best=null;double score=Double.MAX_VALUE;
        for(int x=-4;x<=4;x++) for(int z=-4;z<=4;z++) {
            BlockPos p=base.offset(x,0,z);
            if(!loaded(p)||!level.getBlockState(p).is(BlockTags.CLIMBABLE)||!level.getBlockState(p.above()).is(BlockTags.CLIMBABLE)||!safe(Vec3.atBottomCenterOf(p))) continue;
            double s=Vec3.atBottomCenterOf(p).distanceToSqr(known)+.5*base.distSqr(p);
            if(s<score){score=s;best=p;}
        }
        return best;
    }
    /** Short jump only after validating landing and an elevated collision-free corridor. */
    boolean jump(Vec3 known,long now) {return jump(known,now,false);}
    boolean jump(Vec3 known,long now,boolean manual) {
        if(!HorrorConfig.JUMP_ENABLED.get() || (!manual && now<nextJump) || !mob.onGround() || landing!=null) return false;
        nextJump=now+35;
        Vec3 p=mob.position(), diff=known.subtract(p);
        Vec3 dir=new Vec3(diff.x,0,diff.z).normalize();if(dir.lengthSqr()<.5)return false;
        for(double dist:new double[]{3,2}) for(int dy:new int[]{1,0,-1}) {
            BlockPos b=BlockPos.containing(p.add(dir.scale(dist))).offset(0,dy,0);
            Vec3 end=Vec3.atBottomCenterOf(b);
            if(!ground(end) || end.distanceToSqr(known)+1>=p.distanceToSqr(known)) continue;
            Vec3 delta=end.subtract(p);boolean valid=true;
            for(int i=1;i<=12;i++) {
                double t=i/12.0;
                if(!safe(p.add(delta.scale(t)).add(0,1.6*4*t*(1-t),0))) {valid=false;break;}
            }
            if(!valid)continue;
            landing=end;until=now+22;jumps++;mob.getNavigation().stop();
            Vec3 horizontal=new Vec3(delta.x,0,delta.z).normalize().scale(.33);
            mob.setDeltaMovement(horizontal.x,.54,horizontal.z);return true;
        }
        return false;
    }
    boolean tickJump(long now) {
        if(landing==null)return false;
        if(now>=until || mob.onGround()) {cancel();return false;}
        Vec3 p=mob.position(),v=mob.getDeltaMovement(),diff=landing.subtract(p);
        double d=Math.sqrt(diff.x*diff.x+diff.z*diff.z);
        Vec3 horiz=d<.15?Vec3.ZERO:new Vec3(diff.x,0,diff.z).normalize().scale(Math.min(.35,d));
        if(!safe(p.add(horiz.x,Math.max(0,v.y),horiz.z))) {cancel();return false;}
        mob.getNavigation().stop();mob.setDeltaMovement(horiz.x,v.y,horiz.z);return true;
    }
}
