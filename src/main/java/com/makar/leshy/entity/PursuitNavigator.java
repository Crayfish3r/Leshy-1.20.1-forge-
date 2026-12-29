package com.makar.leshy.entity;

import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.HorrorDirector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

import static com.makar.leshy.entity.PursuitTerrain.Stance.*;

/** Incremental A* over loaded terrain, including moves that vanilla ground navigation cannot plan. */
final class PursuitNavigator {
    private static final int EXPANSIONS_PER_TICK = 24;
    private static final int COLLISION_PROBES_PER_TICK = 480;
    private static final int MAX_EXPANSIONS = 3_072;
    private static final double ARRIVAL_SQUARED = .0001;
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private static final int[] STEP_HEIGHTS = {0, 1, -1};
    private static final int[] GOAL_HEIGHTS = {0, -1, 1, -2, -3, -4};

    private enum Move {
        WALK(0, 1), DROP(StalkerEntity.MOTION_VAULT, .85), VAULT(StalkerEntity.MOTION_VAULT, .81),
        CLIMB(StalkerEntity.MOTION_CLIMB, .65), SWIM(StalkerEntity.MOTION_SWIM, .58), CRAWL(StalkerEntity.MOTION_CRAWL, .52);
        final int visual;
        final double speed;
        Move(int visual, double speed) {
            this.visual = visual;
            this.speed = speed;
        }
    }

    private record Edge(BlockPos from, BlockPos to) {}
    private record Step(PursuitTerrain.Spot from, PursuitTerrain.Spot to, Move move, List<Vec3> points) {
        Edge edge() { return new Edge(from.cell(), to.cell()); }
    }
    private record Node(PursuitTerrain.Spot spot, Node parent, Step step, double cost, double remaining) {}

    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private final PursuitTraversal traversal;
    private final ArrayDeque<Step> route = new ArrayDeque<>();
    private final Map<Edge, Long> blocked = new HashMap<>();
    private Search search;
    private BlockPos routedGoal, searchedGoal;
    private Vec3 expected, lastProgress;
    private int waypoint, motion, searches, expansions, failures;
    private long nextSearch, progressAt, searchStarted;

    PursuitNavigator(HorrorDirector director, StalkerEntity mob, ServerLevel level, PursuitTraversal traversal) {
        this.director = director;
        this.mob = mob;
        this.level = level;
        this.traversal = traversal;
    }

    void reset() {
        route.clear();
        search = null;
        routedGoal = searchedGoal = null;
        expected = lastProgress = null;
        waypoint = motion = 0;
        nextSearch = 0;
        blocked.clear();
    }

    int motion() { return motion; }
    boolean traversing() { return motion == Move.CLIMB.visual || motion == Move.VAULT.visual; }
    String status() {
        return "pursuitSearches="+searches+" expanded="+expansions+" blockedSteps="+failures+" plannedSteps="+route.size();
    }

    void tick(Vec3 target, double speedMultiplier, long now) {
        motion = 0;
        Vec3 position = mob.position();
        if (expected != null && position.distanceToSqr(expected) > .0225) rejectStep(now);
        expected = null;
        finishWaypoints(position);
        BlockPos goal = PursuitTerrain.cell(target);
        if (search == null && now >= nextSearch && needsRoute(goal)) {
            blocked.values().removeIf(until -> until <= now);
            PursuitTerrain terrain = new PursuitTerrain(director, mob, level, traversal.mayOpenPassages());
            Step current = route.peekFirst();
            PursuitTerrain.Spot start = current == null ? findStart(terrain, position) : current.to();
            if (start != null) {
                search = new Search(terrain, start, goal);
                searchedGoal = goal;
                searchStarted = now;
                searches++;
            } else {
                nextSearch = now + 8;
            }
        }
        if (search != null) {
            if (search.advance()) {
                boolean installed = install(search.result(), position);
                if (installed) routedGoal = searchedGoal;
                nextSearch = now + (installed ? 5 : 12);
                search = null;
            } else if (route.isEmpty() && now-searchStarted>=6 && !search.previewed) {
                // Begin a known safe prefix while the longer search continues.
                search.previewed = install(search.result(), position);
            }
        }
        finishWaypoints(position);
        Step step = route.peekFirst();
        if (step == null) return;

        if (lastProgress == null || lastProgress.distanceToSqr(position) > .04) {
            lastProgress = position;
            progressAt = now;
        } else if (now-progressAt >= 18) {
            rejectStep(now);
            return;
        }

        boolean low = step.move() == Move.CRAWL;
        if (low) {
            mob.beginCrawl();
        } else {
            mob.restoreStanding();
            if (mob.crawling()) {
                rejectStep(now);
                return;
            }
        }
        Vec3 delta = step.points().get(waypoint).subtract(position);
        double speed = Math.max(.07, Math.min(.72, mob.getAttributeValue(Attributes.MOVEMENT_SPEED)*speedMultiplier*step.move().speed));
        Vec3 next = position.add(delta.scale(Math.min(1, speed/delta.length())));
        boolean water = HorrorConfig.SWIM_ENABLED.get();
        boolean ground = step.move() == Move.WALK || step.move() == Move.DROP || low
                || waypoint == step.points().size()-1 && step.to().stance() == GROUND;
        if (!climbSupported(step, position, next)
                || !landingSupported(step, next)
                || !traversal.plannedStep(next, water, ground)
                    && (!openAlong(position, next, low) || !traversal.plannedStep(next, water, ground))) {
            rejectStep(now);
            return;
        }
        motion = step.move().visual;
        faceStep(step,delta);
        expected = next;
    }

    private void faceStep(Step step, Vec3 delta) {
        if (step.move()==Move.CLIMB) {
            Vec3 across=step.to().point().subtract(step.from().point());
            if(Math.abs(across.y)>1.01 && across.horizontalDistanceSqr()>.25) {
                face(across.scale(across.y>0?1:-1));
                return;
            }
            BlockPos at=mob.blockPosition();
            if(Math.abs(delta.y)>.02 && delta.horizontalDistanceSqr()<.04 && level.hasChunkAt(at)) {
                var block=level.getBlockState(at);
                if(block.getBlock() instanceof LadderBlock) {
                    face(Vec3.atLowerCornerOf(block.getValue(LadderBlock.FACING).getOpposite().getNormal()));
                    return;
                }
                if(block.getBlock() instanceof VineBlock) {
                    for(Direction side:SIDES) {
                        if(block.getValue(VineBlock.getPropertyForFace(side))) {
                            face(Vec3.atLowerCornerOf(side.getNormal()));
                            return;
                        }
                    }
                }
            }
        }
        if (delta.horizontalDistanceSqr()>.001) face(delta);
    }

    private void face(Vec3 direction) {
        mob.setYRot((float)Math.toDegrees(Math.atan2(-direction.x,direction.z)));
    }

    private boolean climbSupported(Step step, Vec3 from, Vec3 next) {
        if (step.move() != Move.CLIMB || Math.abs(next.y-from.y) < .02) return true;
        var terrain = new PursuitTerrain(director, mob, level, true);
        BlockPos column = BlockPos.containing(from);
        if (terrain.climbable(column) || terrain.climbable(column.below())
                || terrain.climbable(BlockPos.containing(next))) return true;
        BlockPos start = step.from().cell(), end = step.to().cell();
        for (Direction side : SIDES) {
            if (start.getX()+side.getStepX() != end.getX() || start.getZ()+side.getStepZ() != end.getZ()) continue;
            Direction towardWall = next.y>from.y ? side : side.getOpposite();
            BlockPos wall = BlockPos.containing(from.x, Math.min(from.y,next.y)-.015, from.z).relative(towardWall);
            return terrain.wall(wall, towardWall.getOpposite())
                    || terrain.wall(wall.above(), towardWall.getOpposite());
        }
        return false;
    }

    private boolean landingSupported(Step step, Vec3 next) {
        if (next.distanceToSqr(step.to().point()) > ARRIVAL_SQUARED
                || step.to().stance() != GROUND && step.to().stance() != LOW) return true;
        AABB body = mob.getBoundingBox().move(next.subtract(mob.position())).deflate(.04, 0, .04);
        AABB support = new AABB(body.minX,body.minY-.06,body.minZ,body.maxX,body.minY,body.maxZ);
        BlockPos at = BlockPos.containing(next);
        return level.hasChunksAt(at.offset(-1,-1,-1),at.offset(1,1,1))
                && level.getBlockCollisions(mob,support).iterator().hasNext();
    }

    private boolean openAlong(Vec3 from, Vec3 to, boolean low) {
        if (!traversal.mayOpenPassages()) return false;
        var openings = new LinkedHashSet<BlockPos>();
        var terrain = new PursuitTerrain(director, mob, level, true);
        if (!terrain.clear(from, to, low, openings) || openings.isEmpty()) return false;
        // A door can contribute both halves. Opening either half updates the other one.
        for (BlockPos pos : openings) {
            var state = level.getBlockState(pos);
            if (PursuitTraversal.openedState(state) != state && !traversal.openPassage(pos)) return false;
        }
        return true;
    }

    private boolean needsRoute(BlockPos goal) {
        if (route.isEmpty() || routedGoal == null) return true;
        return Math.abs(goal.getY()-routedGoal.getY()) >= 1 || goal.distSqr(routedGoal) >= 9;
    }

    private void rejectStep(long now) {
        Step step = route.peekFirst();
        if (step != null) blocked.put(step.edge(), now+55);
        failures++;
        route.clear();
        search = null;
        waypoint = 0;
        lastProgress = null;
        nextSearch = now+2;
        mob.clearTraversal();
    }

    private void finishWaypoints(Vec3 position) {
        while (!route.isEmpty()) {
            Step step = route.getFirst();
            if (position.distanceToSqr(step.points().get(waypoint)) > ARRIVAL_SQUARED) return;
            if (++waypoint == step.points().size()) {
                route.removeFirst();
                waypoint = 0;
            }
        }
        lastProgress = null;
    }

    private PursuitTerrain.Spot findStart(PursuitTerrain terrain, Vec3 position) {
        BlockPos cell = PursuitTerrain.cell(position);
        var candidates = new ArrayList<BlockPos>(7);
        candidates.add(cell);
        candidates.add(cell.below());
        candidates.add(cell.above());
        for (Direction side : SIDES) candidates.add(cell.relative(side));
        PursuitTerrain.Spot best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (BlockPos candidate : candidates) {
            if (blocked.containsKey(new Edge(candidate, candidate))) continue;
            var spot = terrain.spot(candidate);
            if (spot == null) continue;
            double distance = position.distanceToSqr(spot.point());
            if (distance < bestDistance && terrain.clear(position, spot.point(), mob.crawling() || spot.stance() == LOW, null)) {
                best = spot;
                bestDistance = distance;
            }
        }
        return best;
    }

    private boolean install(List<Step> result, Vec3 position) {
        if (result.isEmpty()) return false;
        Step current = route.peekFirst();
        if (current != null) {
            // Keep the edge already under way, especially while climbing or over a gap.
            for (int i=0; i<result.size(); i++) {
                if (!result.get(i).from().cell().equals(current.to().cell())) continue;
                route.clear();
                route.add(current);
                route.addAll(result.subList(i, result.size()));
                return true;
            }
            return false;
        }
        for (int i=0; i<result.size(); i++) {
            var start = result.get(i).from();
            if (position.distanceToSqr(start.point()) > 1.65) continue;
            var terrain = new PursuitTerrain(director, mob, level, traversal.mayOpenPassages());
            boolean low = mob.crawling() || start.stance() == LOW;
            if (!terrain.clear(position, start.point(), low, null)) continue;
            if (position.distanceToSqr(start.point()) > ARRIVAL_SQUARED) {
                Move alignment = low ? Move.CRAWL : start.stance() == WATER ? Move.SWIM
                        : start.stance() == CLIMB ? Move.CLIMB : Move.WALK;
                route.add(new Step(start, start, alignment, List.of(start.point())));
            }
            route.addAll(result.subList(i, result.size()));
            waypoint = 0;
            return true;
        }
        return false;
    }

    private final class Search {
        private final PursuitTerrain terrain;
        private final PursuitTerrain.Spot start;
        private final BlockPos goal;
        private final Vec3 goalPoint;
        private final int radius = HorrorConfig.ESCAPE_DISTANCE.get()+32;
        private final PriorityQueue<Node> open = new PriorityQueue<>(Comparator
                .comparingDouble((Node node) -> node.cost()+node.remaining()).thenComparingDouble(Node::remaining));
        private final Map<BlockPos, Node> visited = new HashMap<>();
        private Node best;
        private int expanded;
        private boolean previewed;

        Search(PursuitTerrain terrain, PursuitTerrain.Spot start, BlockPos requestedGoal) {
            this.terrain = terrain;
            this.start = start;
            PursuitTerrain.Spot destination = null;
            for (int offset : GOAL_HEIGHTS) {
                destination = terrain.spot(requestedGoal.offset(0, offset, 0));
                if (destination != null) break;
            }
            goal = destination == null ? requestedGoal : destination.cell();
            goalPoint = destination == null ? Vec3.atBottomCenterOf(goal) : destination.point();
            best = new Node(start, null, null, 0, start.point().distanceTo(goalPoint));
            visited.put(start.cell(), best);
            open.add(best);
        }

        boolean advance() {
            // Stale queue entries still count against the per-tick work cap.
            int previousProbes = terrain.probes();
            for (int work=0; work<EXPANSIONS_PER_TICK && !open.isEmpty() && expanded<MAX_EXPANSIONS
                    && terrain.probes()-previousProbes<COLLISION_PROBES_PER_TICK; work++) {
                Node node = open.remove();
                if (visited.get(node.spot().cell()) != node) continue;
                if (node.remaining() < best.remaining()) best = node;
                if (node.spot().cell().equals(goal)) {
                    best = node;
                    return true;
                }
                expanded++;
                expansions++;
                neighbors(node);
            }
            return open.isEmpty() || expanded >= MAX_EXPANSIONS;
        }

        List<Step> result() {
            var result = new ArrayDeque<Step>();
            for (Node node=best; node.step()!=null; node=node.parent()) result.addFirst(node.step());
            return List.copyOf(result);
        }

        private void neighbors(Node node) {
            var from = node.spot();
            BlockPos cell = from.cell();
            boolean climb = terrain.climbable(cell) || terrain.climbable(cell.below()) || from.stance() == CLIMB;
            if (climb || from.stance() == WATER) {
                vertical(node, cell.above(), climb);
                vertical(node, cell.below(), climb);
            }
            if (from.stance() == GROUND && terrain.trapdoor(cell.below())) {
                for (int drop=2; drop<=HorrorConfig.DROP_HEIGHT.get(); drop++) {
                    var landing = spot(cell.below(drop));
                    if (landing != null && (landing.stance() == GROUND || landing.stance() == WATER)
                            && connect(node, landing, Move.DROP, List.of(landing.point()))) break;
                }
            }
            for (Direction side : SIDES) {
                BlockPos across = cell.relative(side);
                boolean walking = adjacent(node, across);
                if (!walking && from.stance() == GROUND) obstacle(node, side, across);
            }
            if (from.stance() != LOW) {
                for (int dx : new int[]{-1, 1}) for (int dz : new int[]{-1, 1}) {
                    adjacent(node, cell.offset(dx, 0, dz));
                }
            }
        }

        private boolean adjacent(Node node, BlockPos across) {
            var from = node.spot();
            boolean traversable = false;
            for (int height : STEP_HEIGHTS) {
                var to = spot(across.offset(0, height, 0));
                if (to == null) continue;
                double rise = to.point().y-from.point().y;
                if (Math.abs(rise)>1.01) continue;
                Move move = from.stance() == LOW || to.stance() == LOW ? Move.CRAWL
                        : from.stance() == WATER || to.stance() == WATER ? Move.SWIM
                        : from.stance() == CLIMB || to.stance() == CLIMB ? Move.CLIMB : Move.WALK;
                if (move == Move.CRAWL && Math.abs(rise)>.51) continue;
                List<Vec3> points = elbow(from.point(), to.point());
                if (connect(node, to, move, points)) traversable = true;
                else if (move == Move.WALK && HorrorConfig.CRAWL_ENABLED.get()
                        && connect(node, to, Move.CRAWL, points)) traversable = true;
            }
            return traversable;
        }

        private void vertical(Node node, BlockPos cell, boolean climb) {
            var from = node.spot();
            var to = spot(cell);
            if (to == null || to.stance()==LOW) return;
            if (climb && (terrain.climbable(cell) || terrain.climbable(cell.below()))
                    || from.stance() == WATER && to.stance() == WATER) {
                connect(node, to, climb ? Move.CLIMB : Move.SWIM, List.of(to.point()));
            }
        }

        private void obstacle(Node node, Direction side, BlockPos across) {
            Vec3 from = node.spot().point();
            if (HorrorConfig.JUMP_ENABLED.get() && terrain.fence(across)) {
                var landing = spot(across.relative(side));
                if (landing != null && landing.stance() == GROUND) {
                    double crest = Math.max(across.getY()+1.54, Math.max(from.y, landing.point().y)+.04);
                    connect(node, landing, Move.VAULT, over(from, landing.point(), crest));
                }
            }
            int height = HorrorConfig.WALL_ENABLED.get() ? HorrorConfig.WALL_HEIGHT.get()
                    : HorrorConfig.MANTLE_ENABLED.get() ? HorrorConfig.MANTLE_HEIGHT.get() : 0;
            for (int rise=1; rise<=height; rise++) {
                if (!terrain.wall(across.above(rise-1), side.getOpposite())) break;
                var top = spot(across.above(rise));
                if (top != null && top.stance() == GROUND) {
                    connect(node, top, Move.CLIMB, elbow(from, top.point()));
                    break;
                }
            }
            boolean supported = height > 0;
            int depth = Math.max(height, HorrorConfig.DROP_HEIGHT.get());
            for (int drop=2; drop<=depth; drop++) {
                supported = supported && terrain.wall(node.spot().cell().below(drop-1), side);
                boolean shortDrop = drop<=HorrorConfig.DROP_HEIGHT.get();
                if (!shortDrop && !supported) break;
                var landing = spot(across.below(drop));
                if (landing == null || landing.stance() != GROUND && landing.stance() != WATER) continue;
                connect(node, landing, supported ? Move.CLIMB : Move.DROP, elbow(from, landing.point()));
                break;
            }
            if (!HorrorConfig.JUMP_ENABLED.get() || spot(across) != null || spot(across.below()) != null) return;
            for (int gap=2; gap<=HorrorConfig.GAP_RANGE.get(); gap++) {
                var landing = spot(node.spot().cell().relative(side, gap));
                if (landing == null || landing.stance() != GROUND) continue;
                if (connect(node, landing, Move.VAULT, over(from, landing.point(), Math.max(from.y, landing.point().y)+.85))) break;
            }
        }

        private PursuitTerrain.Spot spot(BlockPos pos) {
            if (Math.abs(pos.getX()-start.cell().getX()) > radius || Math.abs(pos.getZ()-start.cell().getZ()) > radius
                    || pos.getY() < Math.min(goal.getY(), start.cell().getY())-20
                    || pos.getY() > Math.max(goal.getY(), start.cell().getY())+20) return null;
            return terrain.spot(pos);
        }

        private boolean connect(Node from, PursuitTerrain.Spot to, Move move, List<Vec3> points) {
            if (blocked.containsKey(new Edge(from.spot().cell(), to.cell()))) return false;
            Vec3 previous = from.spot().point();
            double length = 0;
            for (Vec3 point : points) {
                length += previous.distanceTo(point);
                previous = point;
            }
            double cost = from.cost()+length/move.speed;
            previous = from.spot().point();
            for (Vec3 point : points) {
                if (!terrain.clear(previous, point, move == Move.CRAWL, null)) return false;
                previous = point;
            }
            Node known = visited.get(to.cell());
            if (known != null && known.cost() <= cost) return true;
            Node next = new Node(to, from, new Step(from.spot(), to, move, points),
                    cost, to.point().distanceTo(goalPoint));
            visited.put(to.cell(), next);
            open.add(next);
            return true;
        }
    }

    private static List<Vec3> elbow(Vec3 from, Vec3 to) {
        if (Math.abs(from.y-to.y)<.015) return List.of(to);
        Vec3 bend = to.y>from.y ? new Vec3(from.x, to.y, from.z) : new Vec3(to.x, from.y, to.z);
        return bend.distanceToSqr(from)<.0001 || bend.distanceToSqr(to)<.0001 ? List.of(to) : List.of(bend, to);
    }

    private static List<Vec3> over(Vec3 from, Vec3 to, double height) {
        return List.of(new Vec3(from.x, height, from.z), new Vec3(to.x, height, to.z), to);
    }
}
