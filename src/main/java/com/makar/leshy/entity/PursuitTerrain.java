package com.makar.leshy.entity;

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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Geometry read during one route search. Actual movement checks the live world again. */
final class PursuitTerrain {
    enum Stance { GROUND, LOW, CLIMB, WATER }
    record Spot(BlockPos cell, Vec3 point, Stance stance) {}
    private record Block(BlockState state, List<AABB> collision, List<AABB> openedCollision, boolean water, boolean danger) {}

    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private final boolean allowOpening, allowWater;
    private final boolean allowLow = HorrorConfig.CRAWL_ENABLED.get();
    private final boolean allowClimb = HorrorConfig.CLIMB_ENABLED.get();
    private final Map<Long, Block> blocks = new HashMap<>();
    private final Map<Long, Spot> spots = new HashMap<>();
    private final Map<Long, Boolean> columns = new HashMap<>();
    private final CollisionContext collisionContext;
    private int probes;

    PursuitTerrain(HorrorDirector director, StalkerEntity mob, ServerLevel level, boolean allowOpening) {
        this.director = director;
        this.mob = mob;
        this.level = level;
        this.allowOpening = allowOpening;
        allowWater = HorrorConfig.SWIM_ENABLED.get();
        collisionContext = CollisionContext.of(mob);
    }

    static BlockPos cell(Vec3 point) {
        return BlockPos.containing(point.x, Math.ceil(point.y - 0.01), point.z);
    }

    private boolean loaded(BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.hasChunkAt(pos);
    }

    private Block block(BlockPos pos) {
        return blocks.computeIfAbsent(pos.asLong(), key -> {
            BlockState state = level.getBlockState(pos);
            var fluid = state.getFluidState();
            boolean water = fluid.is(FluidTags.WATER);
            boolean danger = !fluid.isEmpty() && (!water || !allowWater)
                    || state.is(BlockTags.FIRE) || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.CACTUS)
                    || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.MAGMA_BLOCK);
            BlockState opened = allowOpening ? PursuitTraversal.openedState(state) : state;
            return new Block(state, shape(state, pos), opened == state ? null : shape(opened, pos), water, danger);
        });
    }

    private List<AABB> shape(BlockState state, BlockPos pos) {
        return state.getCollisionShape(level, pos, collisionContext).toAabbs();
    }

    private boolean allowed(Vec3 point) {
        BlockPos at = BlockPos.containing(point);
        long column = BlockPos.asLong(at.getX(), 0, at.getZ());
        return columns.computeIfAbsent(column, key -> {
            BlockPos pos = BlockPos.of(key);
            return level.hasChunkAt(pos) && director.permitsStalkerPosition(level, pos.getX()+.5, pos.getZ()+.5);
        });
    }

    Spot spot(BlockPos pos) {
        long key = pos.asLong();
        if (!spots.containsKey(key)) spots.put(key, readSpot(pos));
        return spots.get(key);
    }

    private Spot readSpot(BlockPos pos) {
        if (!loaded(pos) || !loaded(pos.below()) || !allowed(Vec3.atBottomCenterOf(pos))) return null;
        Block floor = block(pos.below());
        if (floor.danger()) return null;
        double height = 0;
        for (AABB surface : floor.collision()) {
            if (surface.maxY <= 1 && surface.minX < .66 && surface.maxX > .34
                    && surface.minZ < .66 && surface.maxZ > .34) height = Math.max(height, surface.maxY);
        }
        Vec3 center = Vec3.atBottomCenterOf(pos);
        if (height > 0) {
            Vec3 feet = center.add(0, height-1, 0);
            Spot walking = place(pos, feet, Stance.GROUND);
            if (walking != null) return walking;
            if (allowLow) {
                Spot low = place(pos, feet, Stance.LOW);
                if (low != null) return low;
            }
        }
        if (climbable(pos) || climbable(pos.below())) return place(pos, center, Stance.CLIMB);
        return allowWater && block(pos).water() ? place(pos, center, Stance.WATER) : null;
    }

    private Spot place(BlockPos cell, Vec3 center, Stance stance) {
        // The 0.65-wide body fits beside a 3/16-block leaf, but overlaps it at the exact cell center.
        Vec3 offset = passageOffset(cell);
        if (offset == Vec3.ZERO) offset = passageOffset(cell.above());
        if (offset == Vec3.ZERO && trapdoor(cell.below())) offset = passageOffset(cell.below());
        boolean low = stance == Stance.LOW;
        if (offset != Vec3.ZERO && fits(center.add(offset), low, null)) return new Spot(cell, center.add(offset), stance);
        return fits(center, low, null) ? new Spot(cell, center, stance) : null;
    }

    private Vec3 passageOffset(BlockPos pos) {
        if (!loaded(pos)) return Vec3.ZERO;
        Block block = block(pos);
        if (!(block.state().getBlock() instanceof DoorBlock) && !(block.state().getBlock() instanceof TrapDoorBlock))
            return Vec3.ZERO;
        var collision = block.openedCollision() != null ? block.openedCollision() : block.collision();
        for (AABB plane : collision) {
            if (plane.getYsize() < .5) continue;
            if (plane.getXsize()<.3 && plane.getZsize()>.7) return new Vec3(plane.maxX<.5?.10:-.10, 0, 0);
            if (plane.getZsize()<.3 && plane.getXsize()>.7) return new Vec3(0, 0, plane.maxZ<.5?.10:-.10);
        }
        return Vec3.ZERO;
    }

    boolean climbable(BlockPos pos) {
        if (!allowClimb || !loaded(pos)) return false;
        BlockState state = block(pos).state();
        if (state.is(BlockTags.CLIMBABLE) || state.isLadder(level, pos, mob)) return true;
        if (!(state.getBlock() instanceof TrapDoorBlock) || !loaded(pos.below())
                || !state.getValue(TrapDoorBlock.OPEN) && block(pos).openedCollision() == null) return false;
        BlockPos below = pos.below();
        BlockState support = block(below).state();
        return support.is(BlockTags.CLIMBABLE) || support.isLadder(level, below, mob);
    }

    boolean wall(BlockPos pos, Direction facing) {
        if (!loaded(pos)) return false;
        Block block = block(pos);
        return !block.danger() && block.state().isFaceSturdy(level, pos, facing);
    }

    boolean fence(BlockPos pos) {
        if (!loaded(pos)) return false;
        BlockState state = block(pos).state();
        return state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)
                || state.getBlock() instanceof FenceGateBlock && !state.getValue(FenceGateBlock.OPEN);
    }

    boolean trapdoor(BlockPos pos) {
        return loaded(pos) && block(pos).state().getBlock() instanceof TrapDoorBlock;
    }

    boolean clear(Vec3 start, Vec3 end, boolean low, Set<BlockPos> openings) {
        int samples = Math.max(1, (int)Math.ceil(start.distanceTo(end)*4));
        for (int i=1; i<=samples; i++) {
            if (!fits(start.lerp(end, i/(double)samples), low, openings)) return false;
        }
        return true;
    }

    private boolean fits(Vec3 point, boolean low, Set<BlockPos> openings) {
        probes++;
        AABB body = mob.getDimensions(low ? Pose.SWIMMING : Pose.STANDING).makeBoundingBox(point).deflate(.005);
        BlockPos min = BlockPos.containing(body.minX, body.minY, body.minZ);
        BlockPos max = BlockPos.containing(body.maxX, body.maxY, body.maxZ);
        if (!level.hasChunksAt(min, max) || level.isOutsideBuildHeight(min) || level.isOutsideBuildHeight(max)
                || !level.getWorldBorder().isWithinBounds(body) || !allowed(point)) return false;
        for (BlockPos pos : BlockPos.betweenClosed(min.below(), max)) {
            if (!loaded(pos)) return false;
            Block block = block(pos);
            if (block.danger() && pos.getY() >= min.getY()) return false;
            if (!intersects(body, pos, block.collision())) continue;
            if (block.openedCollision() == null || intersects(body, pos, block.openedCollision())) return false;
            if (openings != null) openings.add(pos.immutable());
        }
        return true;
    }

    int probes() { return probes; }

    private static boolean intersects(AABB box, BlockPos pos, List<AABB> collision) {
        for (AABB shape : collision) {
            if (box.intersects(shape.minX+pos.getX(), shape.minY+pos.getY(), shape.minZ+pos.getZ(),
                    shape.maxX+pos.getX(), shape.maxY+pos.getY(), shape.maxZ+pos.getZ())) return true;
        }
        return false;
    }
}
