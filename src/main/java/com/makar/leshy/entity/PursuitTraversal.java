package com.makar.leshy.entity;

import com.makar.leshy.ai.TraversalGeometry;
import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.HorrorDirector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.ForgeEventFactory;
import java.util.LinkedHashSet;
import java.util.List;

/** Local traversal and passage interaction. All movement uses collision-aware Entity.move. */
final class PursuitTraversal {
    private enum Opening { OPEN, DENIED, OUT_OF_REACH, CHANGED }
    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private List<TraversalGeometry.Point> route=List.of();
    private int index, mode;
    private long nextJump,nextDoor,until;
    private Vec3 expected;
    private boolean routeWater;
    private Direction wall;
    private int jumps,climbs,doors,swims,aborts,probeBudget,probeExhausted;
    PursuitTraversal(HorrorDirector d,StalkerEntity m,ServerLevel l){director=d;mob=m;level=l;}
    private static TraversalGeometry.Point pt(Vec3 p){return new TraversalGeometry.Point(p.x,p.y,p.z);}
    private static Vec3 vec(TraversalGeometry.Point p){return new Vec3(p.x(),p.y(),p.z());}
    private boolean loaded(BlockPos p){return level.hasChunksAt(p.offset(-1,-1,-1),p.offset(1,3,1));}
    static boolean safeAt(HorrorDirector d,StalkerEntity m,ServerLevel l,Vec3 p,boolean water){
        return new PursuitTerrain(d,m,l,false).live(p,p,m.crawling(),water).clear();
    }
    static boolean segmentSafe(HorrorDirector d,StalkerEntity m,ServerLevel l,Vec3 a,Vec3 b,boolean water){
        return com.makar.leshy.ai.StabilityPolicy.segmentSamples(a.distanceTo(b))!=0
                && new PursuitTerrain(d,m,l,false).live(a,b,m.crawling(),water).clear();
    }
    private boolean safe(Vec3 p,boolean water){return safeAt(director,mob,level,p,water);}
    private boolean ground(Vec3 p){return safe(p,false)&&new PursuitTerrain(director,mob,level,false).supported(p);}
    private boolean touchingWall(Vec3 p,Direction dir){
        if(!loaded(BlockPos.containing(p)))return false;
        AABB box=mob.getDimensions(mob.getPose()).makeBoundingBox(p).deflate(.02).move(dir.getStepX()*.40,0,dir.getStepZ()*.40);
        return level.getBlockCollisions(mob,box).iterator().hasNext();
    }
    void cancel(){route=List.of();index=0;mode=0;expected=null;wall=null;mob.clearTraversal();mob.restoreStanding();}
    boolean active(){return !route.isEmpty();}
    int motion(){return mode;}
    String status(){return "jump="+jumps+" climb="+climbs+" doors="+doors+" swimTicks="+swims+" aborts="+aborts+" probeLimit="+probeExhausted+" traversal="+switch(mode){case 2->"jump";case 3->"climb";case 4->"swim";case 5->"crawl";default->"ground";};}
    private boolean queue(Vec3 p,boolean water){
        return plannedStep(p,water,false).clear();
    }
    PursuitTerrain.Trace plannedStep(Vec3 p,boolean water,boolean ground){
        Vec3 from=mob.position();
        boolean low=mob.crawling();
        var result=new PursuitTerrain(director,mob,level,false).live(from,p,low,water);
        if(result.fault()==PursuitTerrain.Fault.PASSAGE) {
            if(!mayOpenPassages()) return new PursuitTerrain.Trace(PursuitTerrain.Fault.PASSAGE_DENIED,result.block());
            var openings=new LinkedHashSet<BlockPos>();
            var projected=new PursuitTerrain(director,mob,level,true).trace(from,p,low,water,openings,true);
            if(!projected.clear()) return projected;
            for(BlockPos passage:openings) {
                var opening=operatePassage(passage);
                if(opening!=Opening.OPEN) return new PursuitTerrain.Trace(switch(opening) {
                    case DENIED -> PursuitTerrain.Fault.PASSAGE_DENIED;
                    case OUT_OF_REACH -> PursuitTerrain.Fault.PASSAGE_REACH;
                    default -> PursuitTerrain.Fault.PASSAGE_CHANGED;
                },passage);
            }
            result=new PursuitTerrain(director,mob,level,false).live(from,p,low,water);
        }
        if(result.clear()) {
            mob.queueTraversal(p,water,ground);
        }
        return result;
    }
    private boolean start(List<TraversalGeometry.Point> path,int visual,long now,Direction support,boolean water){
        Vec3 last=mob.position();
        for(var point:path){
            Vec3 p=vec(point);
            int steps=com.makar.leshy.ai.StabilityPolicy.segmentSamples(last.distanceTo(p));
            if(steps==0)return false;
            if(probeBudget<steps){if(probeBudget>=0)probeExhausted++;probeBudget=-1;return false;}
            probeBudget-=steps;
            if(!segmentSafe(director,mob,level,last,p,water))return false;
            last=p;
        }
        if(path.isEmpty()||!ground(last))return false;
        route=path;index=0;mode=visual;wall=support;routeWater=water;until=now+path.size()+5;expected=null;
        if(!tickJump(now)){cancel();return false;}
        if(visual==2)jumps++;else climbs++;
        return true;
    }
    /** Revalidate every physical step, including changed blocks and sanctuary boundaries. */
    boolean tickJump(long now){
        if(!active())return false;
        if(mob.hasQueuedTraversal())return true;
        if(now>until || expected!=null && mob.position().distanceToSqr(expected)>.04){aborts++;cancel();return false;}
        if(index>=route.size()){cancel();return false;}
        Vec3 next=vec(route.get(index));
        if(mode==5) {
            if(!new PursuitTerrain(director,mob,level,false).supported(next)) {aborts++;cancel();return false;}
        }
        // While ascending a tall wall, require a real adjacent collision surface; the final lip is allowed.
        if(wall!=null && next.y>mob.getY()+.05 && next.y<vec(route.get(route.size()-1)).y-.15 && !touchingWall(mob.position(),wall)){aborts++;cancel();return false;}
        if(!queue(next,routeWater)){aborts++;cancel();return false;}
        expected=next;index++;return true;
    }
    /** Ladder climbing plus local water steering. No flight in air. */
    boolean climb(Vec3 known){
        if(active())return false;
        mob.restoreStanding();
        mode=mob.crawling()?5:0;
        BlockPos b=mob.blockPosition();Vec3 p=mob.position();
        if(HorrorConfig.CLIMB_ENABLED.get() && known.y>p.y+.25 && loaded(b) && mob.onClimbable()) {
            Vec3 step=new Vec3(Math.max(-.09,Math.min(.09,b.getX()+.5-p.x)),.23,Math.max(-.09,Math.min(.09,b.getZ()+.5-p.z)));
            if(queue(p.add(step),false)){mode=3;climbs++;return true;}
        }
        if(!HorrorConfig.SWIM_ENABLED.get())return false;
        if(!mob.isInWater()) {
            // Deliberate shore entry only when the remembered destination is actually in water.
            BlockPos dest=BlockPos.containing(known);
            if(!mob.onGround() || p.distanceToSqr(known)>16 || !loaded(dest) || !level.getFluidState(dest).is(FluidTags.WATER))return false;
            Vec3 toward=new Vec3(known.x-p.x,0,known.z-p.z).normalize().scale(.24);
            Vec3 next=p.add(toward);
            BlockPos at=BlockPos.containing(next);
            if(loaded(at) && (level.getFluidState(at).is(FluidTags.WATER)||level.getFluidState(at.below()).is(FluidTags.WATER)) && queue(next,true)){mode=4;swims++;return true;}
            return false;
        }
        Vec3 delta=known.subtract(p);double dy=Math.max(-.20,Math.min(.20,delta.y));
        Vec3 horizontal=new Vec3(delta.x,0,delta.z);double distance=horizontal.length();
        if(distance>.03) horizontal=horizontal.normalize().scale(Math.min(HorrorConfig.SWIM_SPEED.get(),distance));else horizontal=Vec3.ZERO;
        // Prefer the remembered point; try two lateral escape directions and ascent if blocked.
        for(double angle:new double[]{0,.65,-.65,1.3,-1.3}) {
            Vec3 next=p.add(horizontal.yRot((float)angle)).add(0,dy,0);
            if(next.distanceToSqr(p)>.0001 && loaded(BlockPos.containing(next)) && (level.getFluidState(BlockPos.containing(next)).is(FluidTags.WATER)||ground(next)) && queue(next,true)){mode=4;swims++;return true;}
        }
        Vec3 up=p.add(0,.18,0);
        if(delta.y>0 && loaded(BlockPos.containing(up)) && level.getFluidState(BlockPos.containing(up)).is(FluidTags.WATER)&&queue(up,true)){mode=4;swims++;return true;}
        return false;
    }
    boolean holdWater(){return HorrorConfig.SWIM_ENABLED.get()&&mob.isInWater()&&queue(mob.position(),true);}
    boolean mayOpenPassages(){
        return (HorrorConfig.DOORS_ENABLED.get() || HorrorConfig.TRAPDOORS_ENABLED.get() || HorrorConfig.IRON_PASSAGES_ENABLED.get())
                && (!HorrorConfig.RESPECT_GRIEFING.get() || ForgeEventFactory.getMobGriefingEvent(level,mob));
    }
    static BlockState openedState(BlockState state){
        if(state.getBlock() instanceof DoorBlock && !state.getValue(DoorBlock.OPEN)
                && (HorrorConfig.DOORS_ENABLED.get() && state.is(BlockTags.WOODEN_DOORS)
                    || state.is(Blocks.IRON_DOOR) && HorrorConfig.IRON_PASSAGES_ENABLED.get()))
            return state.setValue(DoorBlock.OPEN,true);
        if(state.getBlock() instanceof TrapDoorBlock && !state.getValue(TrapDoorBlock.OPEN)
                && (HorrorConfig.TRAPDOORS_ENABLED.get() && state.is(BlockTags.WOODEN_TRAPDOORS)
                    || state.is(Blocks.IRON_TRAPDOOR) && HorrorConfig.IRON_PASSAGES_ENABLED.get()))
            return state.setValue(TrapDoorBlock.OPEN,true);
        return state;
    }

    static BlockPos passageRoot(ServerLevel level,BlockPos pos,BlockState state) {
        if(state.getBlock() instanceof TrapDoorBlock) return pos.immutable();
        if(!(state.getBlock() instanceof DoorBlock)) return null;
        BlockPos lower=state.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER?pos.immutable():pos.below();
        if(level.isOutsideBuildHeight(lower) || level.isOutsideBuildHeight(lower.above()) || !level.hasChunkAt(lower)) return null;
        BlockState bottom=level.getBlockState(lower);
        BlockState top=level.getBlockState(lower.above());
        return bottom.getBlock()==state.getBlock() && top.getBlock()==state.getBlock()
                && bottom.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER && top.getValue(DoorBlock.HALF)==DoubleBlockHalf.UPPER
                && bottom.getValue(DoorBlock.FACING)==top.getValue(DoorBlock.FACING)
                && bottom.getValue(DoorBlock.HINGE)==top.getValue(DoorBlock.HINGE)
                && bottom.getValue(DoorBlock.OPEN).equals(top.getValue(DoorBlock.OPEN))?lower:null;
    }
    /** Open only a passage within reach and on this side of intervening collision. */
    private Opening operatePassage(BlockPos p){
        if(!loaded(p) || !director.canTraverseStalker(mob) || !mayOpenPassages()) return Opening.DENIED;
        BlockPos root=passageRoot(level,p,level.getBlockState(p));
        if(root==null) return Opening.CHANGED;
        if(!loaded(root) || !level.getWorldBorder().isWithinBounds(root)
                || !director.permitsStalkerPosition(level,root.getX()+.5,root.getZ()+.5)) return Opening.DENIED;
        BlockState state=level.getBlockState(root), opened=openedState(state);
        BlockPos upper=state.getBlock() instanceof DoorBlock?root.above():root;
        if(!level.getWorldBorder().isWithinBounds(upper)) return Opening.DENIED;
        if(state==opened) {
            boolean alreadyOpen=state.getBlock() instanceof DoorBlock?state.getValue(DoorBlock.OPEN):state.getValue(TrapDoorBlock.OPEN);
            return alreadyOpen?Opening.OPEN:Opening.DENIED;
        }
        if(!canReachPassage(root,upper)) return Opening.OUT_OF_REACH;
        if(state.getBlock() instanceof DoorBlock door) {
            door.setOpen(mob,level,state,root,true);
            BlockState bottom=level.getBlockState(root), top=level.getBlockState(upper);
            if(bottom.getBlock()!=door || top.getBlock()!=door || !bottom.getValue(DoorBlock.OPEN) || !top.getValue(DoorBlock.OPEN)) return Opening.CHANGED;
        } else if(level.setBlock(root,opened,3)) {
            level.playSound(null,root,state.is(Blocks.IRON_TRAPDOOR)?SoundEvents.IRON_TRAPDOOR_OPEN:SoundEvents.WOODEN_TRAPDOOR_OPEN,SoundSource.BLOCKS,1F,1F);
            level.gameEvent(mob,GameEvent.BLOCK_OPEN,root);
        } else return Opening.CHANGED;
        doors++;
        return Opening.OPEN;
    }
    private boolean canReachPassage(BlockPos lower,BlockPos upper) {
        Vec3 chest=mob.position().add(0,mob.crawling()?.36:.83,0);
        for(Vec3 source:List.of(chest,mob.getEyePosition())) for(BlockPos half:List.of(lower,upper)) {
            Vec3 center=Vec3.atCenterOf(half);
            if(source.distanceToSqr(center)>3.61 || !level.hasChunksAt(
                    BlockPos.containing(Math.min(source.x,center.x),Math.min(source.y,center.y),Math.min(source.z,center.z)),
                    BlockPos.containing(Math.max(source.x,center.x),Math.max(source.y,center.y),Math.max(source.z,center.z)))) continue;
            var ray=level.clip(new ClipContext(source,center,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mob));
            if(ray.getType()==HitResult.Type.MISS || ray.getBlockPos().equals(lower) || ray.getBlockPos().equals(upper)) return true;
        }
        return false;
    }
    boolean openDoor(Vec3 known,long now){return openDoor(known,now,false);}
    boolean openDoor(Vec3 known,long now,boolean manual){
        if(!manual&&now<nextDoor)return false;
        nextDoor=now+5;
        if(!mayOpenPassages())return false;
        java.util.LinkedHashSet<BlockPos> candidates=new java.util.LinkedHashSet<>();
        Vec3 dir=new Vec3(known.x-mob.getX(),0,known.z-mob.getZ()).normalize();
        for(double distance:new double[]{.6,1.2,1.7})candidates.add(BlockPos.containing(mob.position().add(dir.scale(distance))));
        candidates.add(mob.blockPosition());
        for(BlockPos at:candidates)for(int dy:new int[]{0,1,-1,2,-2}){
            BlockPos p=at.offset(0,dy,0);
            if(!loaded(p)) continue;
            BlockState state=level.getBlockState(p);
            if(openedState(state)!=state && operatePassage(p)==Opening.OPEN)return true;
        }
        return false;
    }
    boolean jump(Vec3 known,long now){return jump(known,now,false);}
    boolean jump(Vec3 known,long now,boolean manual){return tryMove(known,now,manual,"auto");}
    boolean tryMove(Vec3 known,long now,boolean manual,String type){
        if((!manual&&now<nextJump)||active()||(!mob.onGround()&&!mob.isInWater()&&!mob.crawling()))return false;
        nextJump=now+HorrorConfig.TRAVERSAL_COOLDOWN.get();
        probeBudget=com.makar.leshy.ai.StabilityPolicy.TRAVERSAL_PROBES;
        Vec3 p=mob.position(), diff=known.subtract(p),dir=new Vec3(diff.x,0,diff.z).normalize();
        if(dir.lengthSqr()<.5)dir=new Vec3(mob.getLookAngle().x,0,mob.getLookAngle().z).normalize();
        if(dir.lengthSqr()<.5)return false;
        boolean water=mob.isInWater();
        if(!water && (type.equals("auto") || type.equals("crawl")) && HorrorConfig.CRAWL_ENABLED.get() && tryCrawl(known,now))return true;
        if(mob.crawling() || type.equals("crawl"))return false;
        int checks=0;
        // First try a local mantle from a real wall/fence or shore. Taller climbs require continuous support.
        if((type.equals("auto")||type.equals("mantle")||type.equals("wall"))&&HorrorConfig.MANTLE_ENABLED.get()) {
            for(Direction face:new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST}){
                if(dir.x*face.getStepX()+dir.z*face.getStepZ()<-.1||!touchingWall(p,face))continue;
                int max=HorrorConfig.WALL_ENABLED.get()?HorrorConfig.WALL_HEIGHT.get():HorrorConfig.MANTLE_HEIGHT.get();
                for(int dy=1;dy<=max;dy++){
                    if(type.equals("mantle")&&dy>HorrorConfig.MANTLE_HEIGHT.get()||type.equals("wall")&&dy<=HorrorConfig.MANTLE_HEIGHT.get())continue;
                    if(dy>HorrorConfig.MANTLE_HEIGHT.get() && (known.y<p.y+dy-1||water))continue;
                    boolean support=true;
                    for(double h=.35;h<dy-.25;h+=.4)if(!touchingWall(p.add(0,h,0),face)){support=false;break;}
                    if(!support)continue;
                    for(double reach:new double[]{1.1,1.8}){
                        Vec3 end=Vec3.atBottomCenterOf(BlockPos.containing(p.add(face.getStepX()*reach,dy+.01,face.getStepZ()*reach)));
                        if(!ground(end)||!better(p,end,known,manual))continue;
                        if(++checks>14)return false;
                        if(start(TraversalGeometry.mantle(pt(p),pt(end),.24,.26),3,now,face,water))return true;
                    }
                }
            }
        }
        if(!HorrorConfig.JUMP_ENABLED.get()||type.equals("wall")||type.equals("mantle"))return false;
        // Fences have 1.5-block collision height. From point-blank range a normal arc
        // hits their side, so explicitly rise before crossing and land on the other side.
        if(!type.equals("drop") && !water)for(Direction face:new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST}) {
            if(dir.x*face.getStepX()+dir.z*face.getStepZ()<.25 || !touchingWall(p,face))continue;
            BlockPos fence=BlockPos.containing(p.add(face.getStepX()*.8,0,face.getStepZ()*.8));
            if(!loaded(fence))continue;
            var block=level.getBlockState(fence);
            if(!block.is(BlockTags.FENCES) && !block.is(BlockTags.WALLS) && !(block.getBlock() instanceof FenceGateBlock))continue;
            for(int dist=2;dist<=3;dist++) {
                Vec3 end=Vec3.atBottomCenterOf(BlockPos.containing(p.add(face.getStepX()*dist,0,face.getStepZ()*dist)));
                if(!ground(end)||!better(p,end,known,manual))continue;
                if(++checks>14)return false;
                if(start(TraversalGeometry.vault(pt(p),pt(end),p.y+1.85,.29,.32),2,now,null,false))return true;
            }
        }
        // Jump into full-size openings, over gaps or down to a verified floor.
        int max=HorrorConfig.GAP_RANGE.get();
        for(int dist=2;dist<=max;dist++)for(int dy:new int[]{0,1,2,-1,-2,-3,-4}){
            if(dy>HorrorConfig.MANTLE_HEIGHT.get()||-dy>HorrorConfig.DROP_HEIGHT.get())continue;
            if(type.equals("drop")&&dy>=0)continue;
            if(water&&(dy<0||dist>2))continue;
            Vec3 end=Vec3.atBottomCenterOf(BlockPos.containing(p.add(dir.scale(dist)).add(0,dy+.01,0)));
            if(!ground(end)||!better(p,end,known,manual)||p.distanceTo(end)>max+2)continue;
            for(double apex:new double[]{1.1,1.8,2.5}){if(++checks>14)return false;if(start(TraversalGeometry.arc(pt(p),pt(end),apex,.39),2,now,null,water))return true;}
        }
        return false;
    }
    /** Local crawl routes may finish inside a low tunnel; standing is restored only if it fits.
     * Each candidate stays on solid floors. Curved tunnels are followed in bounded segments. */
    private boolean tryCrawl(Vec3 known,long now) {
        Vec3 start=mob.position();
        var terrain=new PursuitTerrain(director,mob,level,false);
        boolean wasLow=mob.crawling();
        Vec3 delta=known.subtract(start);
        Vec3 direction=new Vec3(delta.x,0,delta.z).normalize();
        if(direction.lengthSqr()<.5 || !wasLow && Math.abs(delta.y)>2.0)return false;
        int checks=0;
        for(double angle:new double[]{0,.65,-.65,1.3,-1.3}) {
            Vec3 dir=direction.yRot((float)angle);
            for(int distance:new int[]{3,2,1}) {
                Vec3 cell=Vec3.atBottomCenterOf(BlockPos.containing(start.add(dir.scale(distance))));
                Vec3 end=new Vec3(cell.x,start.y,cell.z);
                if(!better(start,end,known,false))continue;
                int n=Math.max(2,(int)Math.ceil(start.distanceTo(end)/.18));
                java.util.ArrayList<TraversalGeometry.Point> points=new java.util.ArrayList<>();
                boolean low=wasLow,valid=true;
                for(int i=1;i<=n;i++) {
                    if(++checks>120)return false;
                    Vec3 at=start.lerp(end,i/(double)n);
                    if(!terrain.supported(at) || !terrain.live(at,at,true,false).clear()) {valid=false;break;}
                    if(!terrain.live(at,at,false,false).clear())low=true;
                    points.add(pt(at));
                }
                if(!valid || !low)continue;
                mob.beginCrawl();
                if(start(points,5,now,null,false))return true;
                mob.restoreStanding();
                if(probeBudget<0)return false;
            }
        }
        return false;
    }
    private boolean better(Vec3 start,Vec3 end,Vec3 known,boolean manual){return manual||end.distanceToSqr(known)+.4<start.distanceToSqr(known);}
}
