package com.makar.leshy.entity;

import com.makar.leshy.ai.SweptCollision;
import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.HorrorDirector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Collision queries shared by the search, passage interaction and actual entity movement. */
final class PursuitTerrain {
    enum Stance { GROUND, LOW, CLIMB, WATER, LOW_WATER }
    enum Fault {
        NONE, UNLOADED, PROTECTED, BORDER, SOLID, PASSAGE, PASSAGE_DENIED, PASSAGE_REACH, PASSAGE_CHANGED,
        HAZARD, NO_SUPPORT, POSE, ENTITY, CLIPPED, STALLED, NO_ROUTE
    }
    record Spot(BlockPos cell, Vec3 point, Stance stance) {
        boolean low() {return stance==Stance.LOW || stance==Stance.LOW_WATER;}
        boolean swimming() {return stance==Stance.WATER || stance==Stance.LOW_WATER;}
    }
    record Trace(Fault fault, BlockPos block) {
        boolean clear() { return fault==Fault.NONE; }
    }
    static final Trace CLEAR=new Trace(Fault.NONE,null);

    private record Block(BlockState state, List<AABB> collision, List<AABB> openedCollision,
                         BlockPos passage, boolean water, boolean danger) {}
    private record Column(double x,double z) {}
    private static final double[][] LANES={{0,0},{.15,0},{-.15,0},{0,.15},{0,-.15},
            {.13,.13},{.13,-.13},{-.13,.13},{-.13,-.13}};
    private static final Direction[] SIDES={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private final boolean allowOpening, allowWater, allowLow, allowClimb;
    private final Map<Long, Block> blocks=new HashMap<>();
    private final Map<Long, List<Spot>> cells=new HashMap<>();
    private final Map<Column,Boolean> columns=new HashMap<>();
    private final CollisionContext collisionContext;
    private int probes;

    PursuitTerrain(HorrorDirector director, StalkerEntity mob, ServerLevel level, boolean openings) {
        this.director=director;
        this.mob=mob;
        this.level=level;
        allowOpening=openings;
        allowWater=HorrorConfig.SWIM_ENABLED.get();
        allowLow=HorrorConfig.CRAWL_ENABLED.get() || mob.crawling();
        allowClimb=HorrorConfig.CLIMB_ENABLED.get();
        collisionContext=CollisionContext.of(mob);
    }

    static BlockPos cell(Vec3 point) {return BlockPos.containing(point.x,point.y+1e-6,point.z);}
    int probes() {return probes;}

    private boolean loaded(BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.hasChunksAt(pos.offset(-1,0,-1),pos.offset(1,0,1));
    }

    private Block block(BlockPos pos) {
        return blocks.computeIfAbsent(pos.asLong(), key -> {
            BlockState state=level.getBlockState(pos);
            var fluid=state.getFluidState();
            boolean water=fluid.is(FluidTags.WATER);
            boolean danger=!fluid.isEmpty() && !water || state.is(BlockTags.FIRE) || state.is(Blocks.POWDER_SNOW)
                    || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.MAGMA_BLOCK);
            BlockPos passage=PursuitTraversal.passageRoot(level,pos,state);
            BlockState opened=passage!=null && allowOpening?PursuitTraversal.openedState(state):state;
            return new Block(state,shape(state,pos),opened==state?null:shape(opened,pos),passage,water,danger);
        });
    }

    private List<AABB> shape(BlockState state, BlockPos pos) {
        return state.getCollisionShape(level,pos,collisionContext).toAabbs();
    }

    private boolean allowed(Vec3 point) {
        return columns.computeIfAbsent(new Column(point.x,point.z),
                column -> director.permitsStalkerPosition(level,column.x(),column.z()));
    }

    List<Spot> spots(BlockPos pos) {
        return cells.computeIfAbsent(pos.asLong(), key -> readSpots(pos.immutable()));
    }

    private List<Spot> readSpots(BlockPos pos) {
        if(!loaded(pos) || !loaded(pos.below()) || !loaded(pos.above())) return List.of();
        // Full solid cells cannot contain the mob; the surface is represented by the cell above.
        if(full(block(pos).collision())) return List.of();
        var result=new ArrayList<Spot>(8);
        addLane(result,pos,0,0);
        boolean fine=result.isEmpty() || special(pos) || special(pos.above()) || special(pos.below());
        for(Direction side:SIDES) {
            BlockPos near=pos.relative(side);
            if(!fine && loaded(near) && loaded(near.above())) fine=special(near) || special(near.above());
        }
        if(fine) for(int lane=1;lane<LANES.length;lane++) addLane(result,pos,LANES[lane][0],LANES[lane][1]);
        return List.copyOf(result);
    }

    private boolean special(BlockPos pos) {
        Block block=block(pos);
        return block.passage()!=null || !block.collision().isEmpty() && !full(block.collision());
    }

    private static boolean full(List<AABB> boxes) {
        if(boxes.size()!=1) return false;
        AABB box=boxes.get(0);
        return box.minX==0 && box.minY==0 && box.minZ==0 && box.maxX==1 && box.maxY==1 && box.maxZ==1;
    }

    private void addLane(List<Spot> result, BlockPos cell, double dx, double dz) {
        Vec3 center=Vec3.atBottomCenterOf(cell).add(dx,0,dz);
        var heights=new TreeSet<Double>();
        AABB footprint=mob.getDimensions(Pose.STANDING).makeBoundingBox(center);
        BlockPos min=BlockPos.containing(footprint.minX,center.y-1,footprint.minZ);
        BlockPos max=BlockPos.containing(footprint.maxX,center.y,footprint.maxZ);
        for(BlockPos pos:BlockPos.betweenClosed(min,max)) {
            if(!loaded(pos)) return;
            Block block=block(pos);
            if(block.danger()) continue;
            for(AABB surface:block.collision()) {
                double height=pos.getY()+surface.maxY;
                if(height>=center.y-1e-6 && height<center.y+.99999
                        && overlapsFloor(footprint,pos,surface)) heights.add(height);
            }
        }
        for(double height:heights) {
            Vec3 feet=new Vec3(center.x,height,center.z);
            if(fits(feet,false)) result.add(new Spot(cell,feet,Stance.GROUND));
            else if(allowLow && fits(feet,true)) result.add(new Spot(cell,feet,Stance.LOW));
        }
        if(!heights.contains(center.y) && (climbable(cell) || climbable(cell.below())) && fits(center,false))
            result.add(new Spot(cell,center,Stance.CLIMB));
        if(allowWater && block(cell).water()) {
            Vec3 swim=center.add(0,.22,0);
            if(fits(swim,false)) result.add(new Spot(cell,swim,Stance.WATER));
            else if(allowLow && fits(swim,true)) result.add(new Spot(cell,swim,Stance.LOW_WATER));
        }
    }

    private static boolean overlapsFloor(AABB foot, BlockPos pos, AABB surface) {
        return foot.maxX>pos.getX()+surface.minX+1e-6 && foot.minX<pos.getX()+surface.maxX-1e-6
                && foot.maxZ>pos.getZ()+surface.minZ+1e-6 && foot.minZ<pos.getZ()+surface.maxZ-1e-6;
    }

    boolean supported(Vec3 point) {
        AABB foot=mob.getDimensions(Pose.STANDING).makeBoundingBox(point);
        BlockPos min=BlockPos.containing(foot.minX,point.y-.06,foot.minZ);
        BlockPos max=BlockPos.containing(foot.maxX,point.y-.00001,foot.maxZ);
        for(BlockPos pos:BlockPos.betweenClosed(min.below(),max)) {
            if(!loaded(pos)) return false;
            Block block=block(pos);
            if(block.danger()) continue;
            for(AABB surface:block.collision()) {
                double height=pos.getY()+surface.maxY;
                if(height>=point.y-.061 && height<=point.y+1e-5 && overlapsFloor(foot,pos,surface)) return true;
            }
        }
        return false;
    }

    boolean climbable(BlockPos pos) {
        if(!allowClimb || !loaded(pos)) return false;
        Block block=block(pos);
        if(block.state().is(BlockTags.CLIMBABLE) || block.state().isLadder(level,pos,mob)) return true;
        if(!(block.state().getBlock() instanceof TrapDoorBlock)
                || (!block.state().getValue(TrapDoorBlock.OPEN) && block.openedCollision()==null) || !loaded(pos.below())) return false;
        BlockState below=block(pos.below()).state();
        return below.is(BlockTags.CLIMBABLE) || below.isLadder(level,pos.below(),mob);
    }

    boolean wall(BlockPos pos,Direction face) {
        return loaded(pos) && !block(pos).danger() && block(pos).state().isFaceSturdy(level,pos,face);
    }

    boolean fence(BlockPos pos) {
        if(!loaded(pos)) return false;
        BlockState state=block(pos).state();
        return state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)
                || state.getBlock() instanceof FenceGateBlock && !state.getValue(FenceGateBlock.OPEN);
    }

    boolean trapdoor(BlockPos pos) {
        return loaded(pos) && block(pos).state().getBlock() instanceof TrapDoorBlock;
    }

    private boolean fits(Vec3 point,boolean low) {
        return trace(point,point,low,allowWater,new java.util.LinkedHashSet<>(),true).clear();
    }

    Trace live(Vec3 start,Vec3 end,boolean low,boolean water) {
        return trace(start,end,low,water,Set.of(),false);
    }

    /**
     * Resolve collisions continuously, holding one consistent set of virtual open doors for the whole edge.
     * The caller validates the edge again with discovery disabled after all of its segments were examined.
     */
    Trace trace(Vec3 start,Vec3 end,boolean low,boolean water,Set<BlockPos> openings,boolean discover) {
        probes++;
        var size=mob.getDimensions(low?Pose.SWIMMING:Pose.STANDING);
        AABB swept=size.makeBoundingBox(start).minmax(size.makeBoundingBox(end));
        BlockPos min=BlockPos.containing(swept.minX,swept.minY,swept.minZ);
        BlockPos max=BlockPos.containing(swept.maxX,swept.maxY,swept.maxZ);
        if(!level.hasChunksAt(min.offset(-1,0,-1),max.offset(1,0,1))
                || level.isOutsideBuildHeight(min) || level.isOutsideBuildHeight(max)) return new Trace(Fault.UNLOADED,min);
        var border=level.getWorldBorder();
        if(swept.minX<border.getMinX() || swept.maxX>border.getMaxX()
                || swept.minZ<border.getMinZ() || swept.maxZ>border.getMaxZ()) return new Trace(Fault.BORDER,min);
        Vec3 movement=end.subtract(start);
        int checks=Math.max(1,(int)Math.ceil(movement.horizontalDistance()*2));
        if(!allowed(start)) return new Trace(Fault.PROTECTED,cell(start));
        for(int i=1;i<=checks;i++) {
            Vec3 point=start.lerp(end,(double)i/checks);
            if(!allowed(point)) return new Trace(Fault.PROTECTED,cell(point));
        }

        for(BlockPos pos:BlockPos.betweenClosed(min.below(),max)) {
            if(level.isOutsideBuildHeight(pos)) continue;
            Block block=block(pos);
            if((block.danger() || block.water()&&!water) && hits(start,movement,size.width/2,size.height,pos,UNIT))
                return new Trace(Fault.HAZARD,pos.immutable());
            BlockPos passage=block.passage();
            boolean opened=passage!=null && openings.contains(passage) && block.openedCollision()!=null;
            var boxes=opened?block.openedCollision():block.collision();
            if(!hits(start,movement,size.width/2,size.height,pos,boxes)) continue;
            if(discover && !opened && block.openedCollision()!=null
                    && !hits(start,movement,size.width/2,size.height,pos,block.openedCollision())) {
                openings.add(passage);
            } else {
                return new Trace(passage==null?Fault.SOLID:Fault.PASSAGE,pos.immutable());
            }
        }
        return CLEAR;
    }

    private static final List<AABB> UNIT=List.of(new AABB(0,0,0,1,1,1));

    private static boolean hits(Vec3 start,Vec3 delta,double half,double height,BlockPos pos,List<AABB> boxes) {
        for(AABB shape:boxes) {
            if(SweptCollision.hits(start.x,start.y,start.z,delta.x,delta.y,delta.z,
                    shape.minX+pos.getX()-half,shape.minY+pos.getY()-height,shape.minZ+pos.getZ()-half,
                    shape.maxX+pos.getX()+half,shape.maxY+pos.getY(),shape.maxZ+pos.getZ()+half)) return true;
        }
        return false;
    }
}
