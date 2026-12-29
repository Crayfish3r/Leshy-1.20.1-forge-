package com.makar.leshy.entity;

import com.makar.leshy.ai.PursuitPolicy;
import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.HorrorDirector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import static com.makar.leshy.entity.PursuitTerrain.Stance.*;

/** One bounded planner and collision-aware route follower for all encounter movement. */
final class PursuitNavigator {
    private static final int TICK_NODES=20, TICK_PROBES=340, MAX_NODES=2700, SURVEY_WINDOW=96, SURVEY_CAP=384;
    private static final double ARRIVAL=.025;
    private static final Direction[] SIDES={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private static final int[] HEIGHTS={0,1,-1};
    private static final int[] DIAGONALS={-1,1};
    private static final DustParticleOptions WALK_DUST=new DustParticleOptions(new Vector3f(.30F,.85F,.43F),.85F);
    private static final DustParticleOptions LOW_DUST=new DustParticleOptions(new Vector3f(.74F,.52F,.25F),.85F);
    private static final DustParticleOptions CLIMB_DUST=new DustParticleOptions(new Vector3f(.32F,.68F,1F),.85F);
    private static final DustParticleOptions DOOR_DUST=new DustParticleOptions(new Vector3f(1F,.54F,.16F),1F);

    enum Status { READY, PLANNING, MOVING, ARRIVED, NO_ROUTE }
    private enum Objective { POINT, CLUE, SURVEY }
    private enum Move {
        WALK(0,1), DROP(StalkerEntity.MOTION_VAULT,.85), VAULT(StalkerEntity.MOTION_VAULT,.81),
        CLIMB(StalkerEntity.MOTION_CLIMB,.65), SWIM(StalkerEntity.MOTION_SWIM,.58), CRAWL(StalkerEntity.MOTION_CRAWL,.52);
        final int visual;
        final double speed;
        Move(int visual,double speed) {this.visual=visual;this.speed=speed;}
    }

    private record Goal(Vec3 point,Objective kind) {
        boolean changed(Goal prior) {
            return prior==null || prior.kind!=kind || Math.abs(point.y-prior.point.y)>.38
                    || point.subtract(prior.point).horizontalDistanceSqr()>1;
        }
    }
    private record Edge(PursuitTerrain.Spot from,PursuitTerrain.Spot to) {}
    private record Step(PursuitTerrain.Spot from,PursuitTerrain.Spot to,Move move,List<Vec3> points,Set<BlockPos> passages) {
        Edge edge() {return new Edge(from,to);}
    }
    private record Node(PursuitTerrain.Spot spot,Node parent,Step step,double cost,double remaining) {}
    private record Penalty(long until,double cost) {}

    private final HorrorDirector director;
    private final StalkerEntity mob;
    private final ServerLevel level;
    private final PursuitTraversal traversal;
    private final ArrayDeque<Step> route=new ArrayDeque<>();
    private final Map<Edge,Penalty> penalties=new LinkedHashMap<>();
    private final EnumMap<PursuitTerrain.Fault,Integer> faults=new EnumMap<>(PursuitTerrain.Fault.class);
    private final ArrayDeque<String> recent=new ArrayDeque<>();
    private Search search;
    private Goal plannedGoal;
    private PursuitTerrain.Trace lastFault=PursuitTerrain.CLEAR;
    private Vec3 expected, progressPosition;
    private int waypoint,motion,retries,searches,expansions,probes,reuses,repairs,partials;
    private long nextSearch,retryAt,progressAt,nextInspection,nextRefresh,searchStarted,plannedAt;
    private boolean force, planComplete;
    private Status status=Status.READY;
    private String previousSearch="-";

    PursuitNavigator(HorrorDirector director,StalkerEntity mob,ServerLevel level,PursuitTraversal traversal) {
        this.director=director;
        this.mob=mob;
        this.level=level;
        this.traversal=traversal;
    }

    void reset() {
        pause();
        route.clear();
        penalties.clear();
        plannedGoal=null;
        search=null;
        waypoint=retries=0;
        nextSearch=retryAt=nextRefresh=0;
        planComplete=force=false;
        status=Status.READY;
    }

    void pause() {
        expected=null;
        progressPosition=null;
        motion=0;
        mob.clearTraversal();
    }

    void replan() {
        force=true;
        search=null;
        nextSearch=retryAt=0;
    }

    int motion() {return motion;}
    boolean traversing() {return motion==Move.CLIMB.visual || motion==Move.VAULT.visual;}
    Status statusValue() {return status;}
    Vec3 waypoint() {return route.isEmpty()?null:route.getFirst().points().get(waypoint);}

    String status() {
        Step step=route.peekFirst();
        return "nav="+status+" goal="+(plannedGoal==null?"-":plannedGoal.kind()+"@"+position(plannedGoal.point()))
                +" next="+(step==null?"-":step.move()+"@"+position(waypoint()))+" remaining="+route.size()
                +" pose="+mob.getPose()+" searches="+searches+" nodes="+expansions+" probes="+probes
                +" reused="+reuses+" partial="+partials+" repairs="+repairs+" retries="+retries
                +" job="+(search==null?"-":search.expanded+"/"+search.open.size())
                +" result="+previousSearch
                +" last="+lastFault.fault()+"@"+lastFault.block();
    }
    String history() {return status()+" faults="+faults+(recent.isEmpty()?"":"\n"+String.join("\n",recent));}
    private static String position(Vec3 point) {
        return String.format(java.util.Locale.ROOT,"%.2f %.2f %.2f",point.x,point.y,point.z);
    }

    int particles(ServerPlayer viewer) {
        int count=0;
        Vec3 from=mob.position();
        for(Step step:route) {
            var color=step.passages().isEmpty()?switch(step.move()) {
                case CRAWL -> LOW_DUST;
                case CLIMB, SWIM, VAULT, DROP -> CLIMB_DUST;
                default -> WALK_DUST;
            }:DOOR_DUST;
            for(int i=step==route.peekFirst()?waypoint:0;i<step.points().size();i++) {
                Vec3 end=step.points().get(i);
                int divisions=Math.max(1,(int)Math.ceil(from.distanceTo(end)*2));
                for(int n=1;n<=divisions && count<48;n++) {
                    Vec3 at=from.lerp(end,(double)n/divisions);
                    if(viewer.distanceToSqr(at)<=64*64 && level.hasChunkAt(BlockPos.containing(at))) {
                        level.sendParticles(viewer,color,false,at.x,at.y+.18,at.z,1,0,0,0,0);
                        count++;
                    }
                }
                from=end;
                if(count>=48) return count;
            }
        }
        return count;
    }

    static BlockPos sector(Vec3 point) {
        BlockPos at=PursuitTerrain.cell(point);
        return new BlockPos(at.getX(),Math.floorDiv(at.getY(),2),at.getZ());
    }

    void tick(Vec3 target,double speed,long now) {
        navigate(new Goal(target,Objective.POINT),speed,now,Set.of());
    }

    void investigate(Vec3 target,double speed,long now) {
        navigate(new Goal(target,Objective.CLUE),speed,now,Set.of());
    }

    void explore(Vec3 evidence,Set<BlockPos> checked,double speed,long now) {
        navigate(new Goal(evidence,Objective.SURVEY),speed,now,checked);
    }

    private void navigate(Goal goal,double speed,long now,Set<BlockPos> checked) {
        motion=0;
        Vec3 position=mob.position();
        if(expected!=null && position.distanceToSqr(expected)>.0144) {
            var live=new PursuitTerrain(director,mob,level,false).live(position,expected,mob.crawling(),HorrorConfig.SWIM_ENABLED.get());
            if(live.clear()) {
                var swept=mob.getBoundingBox().expandTowards(expected.subtract(position));
                var fault=level.getEntityCollisions(mob,swept).isEmpty()?PursuitTerrain.Fault.CLIPPED:PursuitTerrain.Fault.ENTITY;
                live=new PursuitTerrain.Trace(fault,PursuitTerrain.cell(expected));
            }
            fail(live,now);
        }
        expected=null;
        finishWaypoints(position);
        if(retryAt>now) return;

        if(search!=null && goal.changed(search.goal) && (search.goal.kind()!=goal.kind()
                || now-searchStarted>=40 && goal.point.distanceToSqr(search.goal.point)>9) && now>=nextRefresh) {
            search=null;
            nextSearch=now;
        }
        boolean atGoal=route.isEmpty() && planComplete && arrived(position,goal);
        boolean needs=force || goal.changed(plannedGoal) || route.isEmpty()
                && (goal.kind()==Objective.SURVEY || !atGoal)
                || route.size()>10 && goal.kind()!=Objective.SURVEY && now-plannedAt>=40
                    && route.size()>2*position.distanceTo(goal.point());
        if(search==null && now>=nextSearch && needs) {
            penalties.values().removeIf(value->value.until()<=now);
            var terrain=new PursuitTerrain(director,mob,level,traversal.mayOpenPassages());
            Step current=route.peekFirst();
            var start=current==null?findStart(terrain,position):current.to();
            if(start==null) {
                record(new PursuitTerrain.Trace(PursuitTerrain.Fault.NO_SUPPORT,mob.blockPosition()),now);
                nextSearch=now+9;
                status=Status.NO_ROUTE;
            } else {
                search=new Search(terrain,start,goal,checked);
                searches++;
                force=false;
                nextRefresh=now+12;
                searchStarted=now;
            }
        } else if(!route.isEmpty() && search==null) {
            reuses++;
        }
        if(search!=null) {
            if(search.advance()) {
                acceptSearch(position,now);
            } else if(route.isEmpty() && !search.usedPrefix && search.goal.kind()==Objective.POINT && now-searchStarted>=18) {
                // A moving target can leave a search snapshot. Use a short proven approach while the original job continues.
                List<Step> prefix=search.result();
                if(prefix.size()>=4 && install(prefix.subList(0,Math.min(4,prefix.size())),position)) {
                    search.usedPrefix=true;
                    planComplete=false;
                    plannedGoal=search.goal;
                    partials++;
                }
            }
        }
        finishWaypoints(position);
        Step step=route.peekFirst();
        if(step==null) {
            if(search!=null) status=Status.PLANNING;
            else if(plannedGoal!=null && !goal.changed(plannedGoal) && planComplete && arrived(position,goal)) status=Status.ARRIVED;
            else if(status!=Status.NO_ROUTE) status=Status.READY;
            return;
        }
        status=Status.MOVING;
        if(progressPosition==null || progressPosition.distanceToSqr(position)>.0225) {
            progressPosition=position;
            progressAt=now;
        } else if(now-progressAt>=18) {
            fail(new PursuitTerrain.Trace(PursuitTerrain.Fault.STALLED,mob.blockPosition()),now);
            return;
        }
        follow(step,position,speed,now);
    }

    private void acceptSearch(Vec3 position,long now) {
        List<Step> candidate=search.result();
        previousSearch=search.reached?"goal floor":search.frontier!=null?"reachable sector"
                :search.open.isEmpty()?"reachable graph exhausted":"work cap";
        if(install(candidate,position)) {
            plannedGoal=search.goal;
            planComplete=search.reached;
            plannedAt=now;
            if(!planComplete && plannedGoal.kind()!=Objective.SURVEY) partials++;
            nextSearch=now+(planComplete?6:14);
        } else if(search.reached && candidate.isEmpty()) {
            keepCurrentStep();
            plannedGoal=search.goal;
            planComplete=true;
            plannedAt=now;
            nextSearch=now+5;
            status=route.isEmpty()?Status.ARRIVED:Status.MOVING;
        } else {
            if(route.isEmpty()) {
                record(new PursuitTerrain.Trace(PursuitTerrain.Fault.NO_ROUTE,PursuitTerrain.cell(search.goal.point())),now);
                status=Status.NO_ROUTE;
            } else if(search.reached && search.goal.changed(plannedGoal)) {
                // The old tail has diverged from the new goal. Finish the current physical move, then start from there.
                keepCurrentStep();
                force=true;
            }
            nextSearch=now+(force?3:15);
        }
        search=null;
    }

    private void keepCurrentStep() {
        Step current=route.peekFirst();
        route.clear();
        if(current!=null) route.add(current);
    }

    private static boolean close(Vec3 point,Goal goal) {
        Vec3 delta=point.subtract(goal.point());
        double radius=goal.kind()==Objective.POINT?.72:1.55;
        return PursuitPolicy.floorError(goal.point().y,point.y,goal.kind()==Objective.POINT)==0
                && delta.horizontalDistanceSqr()<=radius*radius;
    }

    private boolean arrived(Vec3 position,Goal goal) {
        if(goal.kind()==Objective.SURVEY || !close(position,goal)) return false;
        return goal.kind()==Objective.CLUE || new PursuitTerrain(director,mob,level,false).live(position,
                new Vec3(goal.point().x,position.y,goal.point().z),mob.crawling(),HorrorConfig.SWIM_ENABLED.get()).clear();
    }

    private void follow(Step step,Vec3 position,double speedMultiplier,long now) {
        boolean water=HorrorConfig.SWIM_ENABLED.get();
        Vec3 delta=step.points().get(waypoint).subtract(position);
        double speed=Math.max(.07,Math.min(.72,mob.getAttributeValue(Attributes.MOVEMENT_SPEED)*speedMultiplier*step.move().speed));
        if(step.move()==Move.SWIM || step.from().swimming() || step.to().swimming()) speed=Math.min(speed,HorrorConfig.SWIM_SPEED.get());
        Vec3 next=position.add(delta.scale(Math.min(1,speed/delta.length())));
        boolean low=step.move()==Move.CRAWL;
        var live=new PursuitTerrain(director,mob,level,false);
        if(low) {
            var fit=live.live(position,position,true,water);
            if(!fit.clear() && !mob.crawling() && fit.fault()!=PursuitTerrain.Fault.PASSAGE) {
                fail(new PursuitTerrain.Trace(PursuitTerrain.Fault.POSE,mob.blockPosition()),now);
                return;
            }
            mob.beginCrawl();
        } else if(mob.crawling()) {
            mob.restoreStanding();
            if(mob.crawling()) {
                if(!align(step,position,water)) fail(new PursuitTerrain.Trace(PursuitTerrain.Fault.POSE,mob.blockPosition()),now);
                return;
            }
        }
        if(step.move()==Move.CLIMB && !climbSupported(live,step,position,next)) {
            if(!traversal.mayOpenPassages()
                    || !climbSupported(new PursuitTerrain(director,mob,level,true),step,position,next)) {
                fail(new PursuitTerrain.Trace(PursuitTerrain.Fault.NO_SUPPORT,mob.blockPosition()),now);
                return;
            }
        }
        boolean landing=next.distanceToSqr(step.to().point())<=ARRIVAL*ARRIVAL
                && (step.to().stance()==GROUND || step.to().stance()==LOW);
        if(landing && !live.supported(step.to().point())) {
            fail(new PursuitTerrain.Trace(PursuitTerrain.Fault.NO_SUPPORT,step.to().cell()),now);
            return;
        }
        if(now>=nextInspection) {
            nextInspection=now+8;
            inspectPrefix(position,water,now);
        }
        var result=traversal.plannedStep(next,water,step.move()==Move.WALK || low || landing);
        if(!result.clear()) {
            if((result.fault()==PursuitTerrain.Fault.PASSAGE || result.fault()==PursuitTerrain.Fault.PASSAGE_REACH
                    || result.fault()==PursuitTerrain.Fault.SOLID) && align(step,position,water)) return;
            fail(result,now);
            return;
        }
        motion=step.move().visual;
        faceStep(step,delta);
        expected=next;
    }

    private void inspectPrefix(Vec3 current,boolean water,long now) {
        var terrain=new PursuitTerrain(director,mob,level,traversal.mayOpenPassages());
        int inspected=0;
        for(Step step:route) {
            if(inspected++>=3) break;
            if(!trace(terrain,current,step.points().subList(step==route.getFirst()?waypoint:0,step.points().size()),
                    step.move()==Move.CRAWL,water,new LinkedHashSet<>())) {
                if(search==null) {force=true;nextSearch=Math.min(nextSearch,now+1);}
                return;
            }
            current=step.to().point();
        }
    }

    private boolean align(Step step,Vec3 position,boolean water) {
        Vec3 delta=step.from().point().subtract(position);
        if(retries>=2 || delta.lengthSqr()<.012 || delta.lengthSqr()>1 || Math.abs(delta.y)>.30) return false;
        Vec3 corrected=position.add(delta.scale(Math.min(1,.21/delta.length())));
        if(!traversal.plannedStep(corrected,water,true).clear()) return false;
        repairs++;
        retries++;
        expected=corrected;
        waypoint=0;
        motion=mob.crawling()?Move.CRAWL.visual:0;
        return true;
    }

    private void fail(PursuitTerrain.Trace fault,long now) {
        record(fault,now);
        expected=null;
        progressPosition=null;
        mob.clearTraversal();
        Step step=route.peekFirst();
        if(step!=null && ++retries<3 && fault.fault()!=PursuitTerrain.Fault.PROTECTED
                && fault.fault()!=PursuitTerrain.Fault.UNLOADED && fault.fault()!=PursuitTerrain.Fault.BORDER) {
            retryAt=now+retries*2L;
            repairs++;
            return;
        }
        if(step!=null) {
            if(penalties.size()>=48) penalties.remove(penalties.keySet().iterator().next());
            boolean transientBlock=fault.fault()==PursuitTerrain.Fault.ENTITY || fault.fault()==PursuitTerrain.Fault.PASSAGE_CHANGED;
            penalties.put(step.edge(),new Penalty(now+(transientBlock?16:55),transientBlock?2:12));
        }
        route.clear();
        waypoint=retries=0;
        planComplete=false;
        search=null;
        nextSearch=retryAt=now+3;
        status=Status.NO_ROUTE;
    }

    private void record(PursuitTerrain.Trace trace,long now) {
        lastFault=trace;
        faults.merge(trace.fault(),1,Integer::sum);
        if(recent.size()==7) recent.removeFirst();
        recent.addLast(now+" "+trace.fault()+" @ "+trace.block()+" retry="+retries);
    }

    private void finishWaypoints(Vec3 position) {
        while(!route.isEmpty()) {
            Step step=route.getFirst();
            if(position.distanceToSqr(step.points().get(waypoint))>ARRIVAL*ARRIVAL) return;
            if(++waypoint==step.points().size()) {
                route.removeFirst();
                waypoint=retries=0;
            }
        }
        progressPosition=null;
    }

    private PursuitTerrain.Spot findStart(PursuitTerrain terrain,Vec3 position) {
        BlockPos cell=PursuitTerrain.cell(position);
        List<BlockPos> around=new ArrayList<>(7);
        around.add(cell);around.add(cell.below());around.add(cell.above());
        for(Direction side:SIDES) around.add(cell.relative(side));
        PursuitTerrain.Spot best=null;
        double score=Double.POSITIVE_INFINITY;
        for(BlockPos candidate:around) for(var spot:terrain.spots(candidate)) {
            double distance=position.distanceToSqr(spot.point());
            if(distance>=score || distance>1.8 || Math.abs(position.y-spot.point().y)>.72) continue;
            if(trace(terrain,position,List.of(spot.point()),mob.crawling()||spot.low(),HorrorConfig.SWIM_ENABLED.get(),new LinkedHashSet<>())) {
                best=spot;
                score=distance;
            }
        }
        return best;
    }

    private boolean install(List<Step> result,Vec3 position) {
        if(result.isEmpty()) return false;
        Step current=route.peekFirst();
        if(current!=null) {
            for(int i=0;i<result.size();i++) {
                if(!result.get(i).from().equals(current.to())) continue;
                route.clear();
                route.add(current);
                route.addAll(result.subList(i,result.size()));
                return true;
            }
            var terrain=new PursuitTerrain(director,mob,level,traversal.mayOpenPassages());
            Vec3 from=current.to().point();
            for(int i=0;i<Math.min(8,result.size());i++) {
                var join=result.get(i).from();
                Vec3 end=join.point();
                if(from.distanceToSqr(end)>1.45 || Math.abs(from.y-end.y)>.07
                        || current.to().stance()==CLIMB || join.stance()==CLIMB
                        || current.to().swimming() || join.swimming() || !terrain.supported(from.lerp(end,.5))) continue;
                var openings=new LinkedHashSet<BlockPos>();
                boolean low=current.to().low() || join.low();
                if(!trace(terrain,from,List.of(end),low,HorrorConfig.SWIM_ENABLED.get(),openings)) continue;
                keepCurrentStep();
                route.add(new Step(current.to(),join,low?Move.CRAWL:Move.WALK,List.of(end),Set.copyOf(openings)));
                route.addAll(result.subList(i,result.size()));
                return true;
            }
            return false;
        }
        var terrain=new PursuitTerrain(director,mob,level,traversal.mayOpenPassages());
        for(int i=0;i<Math.min(10,result.size());i++) {
            var start=result.get(i).from();
            if(position.distanceToSqr(start.point())>1.35 || Math.abs(position.y-start.point().y)>.62) continue;
            boolean low=mob.crawling() || start.low();
            var openings=new LinkedHashSet<BlockPos>();
            if(!trace(terrain,position,List.of(start.point()),low,HorrorConfig.SWIM_ENABLED.get(),openings)) continue;
            if(position.distanceToSqr(start.point())>ARRIVAL*ARRIVAL) {
                var origin=new PursuitTerrain.Spot(PursuitTerrain.cell(position),position,start.stance());
                Move align=low?Move.CRAWL:start.stance()==CLIMB?Move.CLIMB:start.swimming()?Move.SWIM:Move.WALK;
                route.add(new Step(origin,start,align,List.of(start.point()),Set.copyOf(openings)));
            }
            route.addAll(result.subList(i,result.size()));
            waypoint=retries=0;
            return true;
        }
        return false;
    }

    private boolean climbSupported(PursuitTerrain terrain,Step step,Vec3 from,Vec3 next) {
        if(Math.abs(next.y-from.y)<.02) return true;
        BlockPos feet=PursuitTerrain.cell(from), after=PursuitTerrain.cell(next);
        if(terrain.climbable(feet) || terrain.climbable(feet.below()) || terrain.climbable(after)) return true;
        Vec3 across=step.to().point().subtract(step.from().point());
        if(across.horizontalDistanceSqr()<.2) return false;
        Direction side=direction(across.scale(next.y>from.y?1:-1));
        BlockPos wall=PursuitTerrain.cell(from).relative(side);
        return terrain.wall(wall,side.getOpposite()) || terrain.wall(wall.below(),side.getOpposite());
    }

    private void faceStep(Step step,Vec3 delta) {
        if(step.move()==Move.CLIMB) {
            Vec3 across=step.to().point().subtract(step.from().point());
            if(Math.abs(across.y)>1.01 && across.horizontalDistanceSqr()>.25) {
                face(across.scale(across.y>0?1:-1));
                return;
            }
            BlockPos at=mob.blockPosition();
            if(Math.abs(delta.y)>.02 && delta.horizontalDistanceSqr()<.04 && level.hasChunkAt(at)) {
                var state=level.getBlockState(at);
                if(state.getBlock() instanceof LadderBlock) {
                    face(Vec3.atLowerCornerOf(state.getValue(LadderBlock.FACING).getOpposite().getNormal()));
                    return;
                }
                if(state.getBlock() instanceof VineBlock) for(Direction side:SIDES) {
                    if(state.getValue(VineBlock.getPropertyForFace(side))) {
                        face(Vec3.atLowerCornerOf(side.getNormal()));
                        return;
                    }
                }
            }
        }
        if(delta.horizontalDistanceSqr()>.001) face(delta);
    }

    private static Direction direction(Vec3 delta) {
        if(Math.abs(delta.x)>Math.abs(delta.z)) return delta.x>0?Direction.EAST:Direction.WEST;
        return delta.z>0?Direction.SOUTH:Direction.NORTH;
    }
    private void face(Vec3 direction) {
        mob.setYRot((float)Math.toDegrees(Math.atan2(-direction.x,direction.z)));
    }

    private final class Search {
        private final PursuitTerrain terrain;
        private final Goal goal;
        private final PursuitTerrain.Spot start;
        private final Set<BlockPos> checked;
        private final boolean water=HorrorConfig.SWIM_ENABLED.get(), low=HorrorConfig.CRAWL_ENABLED.get();
        private final int radius=HorrorConfig.ESCAPE_DISTANCE.get()+24;
        private final PriorityQueue<Node> open=new PriorityQueue<>(Comparator.<Node>comparingDouble(n->n.cost()+n.remaining())
                .thenComparingDouble(Node::remaining));
        private final Map<PursuitTerrain.Spot,Node> found=new HashMap<>();
        private Node best, frontier;
        private double frontierScore=Double.NEGATIVE_INFINITY;
        private int expanded;
        private boolean reached,usedPrefix;

        Search(PursuitTerrain terrain,PursuitTerrain.Spot start,Goal goal,Set<BlockPos> checked) {
            this.terrain=terrain;
            this.goal=goal;
            this.start=start;
            this.checked=Set.copyOf(checked);
            best=new Node(start,null,null,0,remaining(start.point()));
            found.put(start,best);
            open.add(best);
        }

        private double remaining(Vec3 position) {
            if(goal.kind()==Objective.SURVEY) return 0;
            Vec3 delta=position.subtract(goal.point());
            double range=goal.kind()==Objective.POINT?.72:1.55;
            double floor=PursuitPolicy.floorError(goal.point().y,position.y,goal.kind()==Objective.POINT);
            return Math.hypot(Math.max(0,delta.horizontalDistance()-range),floor);
        }

        boolean advance() {
            int before=terrain.probes();
            boolean surveying=goal.kind()==Objective.SURVEY;
            int limit=surveying?SURVEY_CAP:MAX_NODES;
            for(int work=0;work<TICK_NODES && !open.isEmpty() && expanded<limit && terrain.probes()-before<TICK_PROBES;work++) {
                Node node=open.remove();
                if(found.get(node.spot())!=node) continue;
                if(surveying) {
                    rankFrontier(node);
                    if(frontier!=null && expanded>=SURVEY_WINDOW) break;
                } else {
                    if(node.remaining()+.04<best.remaining() && PursuitPolicy.partialFloorProgress(
                            goal.point().y,start.point().y,node.spot().point().y,goal.kind()==Objective.POINT)) best=node;
                    if(close(node.spot().point(),goal) && accepts(node.spot())) {
                        best=node;
                        reached=true;
                        break;
                    }
                }
                expanded++;
                expansions++;
                neighbors(node);
            }
            probes+=terrain.probes()-before;
            return reached || open.isEmpty() || expanded>=limit || surveying && frontier!=null && expanded>=SURVEY_WINDOW;
        }

        private boolean accepts(PursuitTerrain.Spot spot) {
            if(goal.kind()!=Objective.POINT) return true;
            Vec3 from=spot.point();
            Vec3 to=new Vec3(goal.point().x,from.y,goal.point().z);
            // Require a legal approach on the observed floor, even if an adjacent room is close in X/Z.
            return terrain.live(from,to,spot.low(),water).clear();
        }

        private void rankFrontier(Node node) {
            if(node.step()==null || node.cost()<2.25 || checked.contains(sector(node.spot().point()))) return;
            Vec3 point=node.spot().point();
            double fromClue=point.distanceTo(goal.point());
            double levelChange=Math.abs(point.y-start.point().y);
            double transition=node.step().passages().isEmpty()?0:.5;
            double score=-.22*fromClue-.12*node.cost()+transition+Math.min(.7,levelChange*.15);
            if(score>frontierScore) {frontierScore=score;frontier=node;}
        }

        List<Step> result() {
            Node end=goal.kind()==Objective.SURVEY?frontier:best;
            if(end==null || end.parent()==null || (goal.kind()!=Objective.SURVEY && !reached
                    && best.remaining()+1>=remaining(start.point()))) return List.of();
            var out=new ArrayDeque<Step>();
            for(Node node=end;node.step()!=null;node=node.parent()) out.addFirst(node.step());
            return List.copyOf(out);
        }

        private List<PursuitTerrain.Spot> spots(BlockPos cell) {
            if(goal.kind()==Objective.SURVEY) {
                if(Math.abs(cell.getX()-start.cell().getX())>15 || Math.abs(cell.getZ()-start.cell().getZ())>15
                        || Math.abs(cell.getY()-start.cell().getY())>9) return List.of();
            } else if(Math.abs(cell.getX()-start.cell().getX())>radius || Math.abs(cell.getZ()-start.cell().getZ())>radius
                    || cell.getY()<Math.min(start.cell().getY(),goal.point().y)-12
                    || cell.getY()>Math.max(start.cell().getY(),goal.point().y)+12) return List.of();
            return terrain.spots(cell);
        }

        private void neighbors(Node node) {
            var from=node.spot();
            BlockPos cell=from.cell();
            adjacent(node,cell,6);
            for(Direction side:SIDES) {
                BlockPos across=cell.relative(side);
                boolean connected=false;
                for(int height:HEIGHTS) connected|=adjacent(node,across.offset(0,height,0),4);
                if(!connected && from.stance()==GROUND) obstacle(node,side,across);
            }
            if(!from.low()) for(int dx:DIAGONALS) for(int dz:DIAGONALS) {
                adjacent(node,cell.offset(dx,0,dz),2);
            }
            boolean climb=terrain.climbable(cell) || terrain.climbable(cell.below()) || from.stance()==CLIMB;
            if(climb || from.swimming()) {
                vertical(node,cell.above(),climb);
                vertical(node,cell.below(),climb);
            }
            if(from.stance()==GROUND && terrain.trapdoor(cell.below())) {
                for(int drop=1;drop<=HorrorConfig.DROP_HEIGHT.get();drop++) {
                    if(drop(node,cell.below(drop),false)) break;
                }
            }
        }

        private boolean adjacent(Node node,BlockPos cell,int limit) {
            var from=node.spot();
            Vec3 position=from.point();
            boolean usable=false;
            int attempts=0;
            var options=spots(cell);
            if(options.size()>1) {
                options=new ArrayList<>(options);
                options.sort(Comparator.comparingDouble(s->s.point().distanceToSqr(position)));
            }
            for(var to:options) {
                if(from.equals(to) || Math.abs(to.point().y-position.y)>1.001) continue;
                if(attempts++>=limit) break;
                Move move=from.low()||to.low()?Move.CRAWL:from.swimming()||to.swimming()?Move.SWIM
                        :from.stance()==CLIMB||to.stance()==CLIMB?Move.CLIMB:Move.WALK;
                if(move==Move.CRAWL && Math.abs(to.point().y-position.y)>.55) continue;
                if(step(node,to,move) || (move==Move.WALK && low && step(node,to,Move.CRAWL))) usable=true;
            }
            return usable;
        }

        private void vertical(Node node,BlockPos cell,boolean climb) {
            if(climb && (terrain.climbable(cell) || terrain.climbable(cell.below()))) {
                for(var to:spots(cell)) if(!to.low() && step(node,to,Move.CLIMB)) break;
            } else if(node.spot().swimming()) {
                for(var to:spots(cell))
                    if(to.swimming() && step(node,to,node.spot().low() || to.low()?Move.CRAWL:Move.SWIM)) break;
            }
        }

        private void obstacle(Node node,Direction side,BlockPos across) {
            var from=node.spot();
            Vec3 feet=from.point();
            if(HorrorConfig.JUMP_ENABLED.get() && terrain.fence(across)) {
                for(var landing:spots(across.relative(side))) {
                    if(landing.stance()!=GROUND) continue;
                    double crest=Math.max(across.getY()+1.54,Math.max(feet.y,landing.point().y)+.035);
                    if(connect(node,landing,Move.VAULT,over(feet,landing.point(),crest))) break;
                }
            }
            int height=HorrorConfig.WALL_ENABLED.get()?HorrorConfig.WALL_HEIGHT.get()
                    :HorrorConfig.MANTLE_ENABLED.get()?HorrorConfig.MANTLE_HEIGHT.get():0;
            for(int rise=1;rise<=height;rise++) {
                if(!terrain.wall(across.above(rise-1),side.getOpposite())) break;
                boolean linked=false;
                for(var top:spots(across.above(rise))) {
                    if(top.stance()==GROUND && connect(node,top,Move.CLIMB,elbow(feet,top.point()))) {linked=true;break;}
                }
                if(linked) break;
            }
            boolean wall=height>0;
            for(int down=2;down<=Math.max(height,HorrorConfig.DROP_HEIGHT.get());down++) {
                wall=wall && terrain.wall(from.cell().below(down-1),side);
                if(!wall && down>HorrorConfig.DROP_HEIGHT.get()) break;
                if(drop(node,across.below(down),wall)) break;
            }
            if(!HorrorConfig.JUMP_ENABLED.get() || !spots(across).isEmpty() || !spots(across.below()).isEmpty()) return;
            for(int gap=2;gap<=HorrorConfig.GAP_RANGE.get();gap++) {
                boolean linked=false;
                for(var landing:spots(from.cell().relative(side,gap))) {
                    if(landing.stance()==GROUND && Math.abs(landing.point().y-feet.y)<=1
                            && connect(node,landing,Move.VAULT,over(feet,landing.point(),Math.max(feet.y,landing.point().y)+.85))) {
                        linked=true;break;
                    }
                }
                if(linked) break;
            }
        }

        private boolean drop(Node node,BlockPos cell,boolean wall) {
            for(var landing:spots(cell)) if((landing.stance()==GROUND || landing.swimming())
                    && connect(node,landing,landing.low()?Move.CRAWL:wall?Move.CLIMB:Move.DROP,
                    elbow(node.spot().point(),landing.point()))) return true;
            return false;
        }

        private boolean step(Node node,PursuitTerrain.Spot to,Move move) {
            Vec3 from=node.spot().point(), end=to.point();
            if(connect(node,to,move,List.of(end))) return true;
            if(Math.abs(end.y-from.y)<.012) return false;
            if(connect(node,to,move,elbow(from,end))) return true;
            // Shift partway before raising or lowering the body on a stair or threshold.
            for(double fraction:new double[]{.25,.5}) {
                Vec3 before=new Vec3(from.x+(end.x-from.x)*fraction,from.y,from.z+(end.z-from.z)*fraction);
                Vec3 after=new Vec3(before.x,end.y,before.z);
                if(connect(node,to,move,List.of(before,after,end))) return true;
            }
            return false;
        }

        private boolean connect(Node from,PursuitTerrain.Spot to,Move move,List<Vec3> points) {
            var openings=new LinkedHashSet<BlockPos>();
            if(!trace(terrain,from.spot().point(),points,move==Move.CRAWL,water,openings)) return false;
            double length=0;
            Vec3 previous=from.spot().point();
            for(Vec3 point:points) {length+=previous.distanceTo(point);previous=point;}
            var edge=new Edge(from.spot(),to);
            Penalty penalty=penalties.get(edge);
            double cost=from.cost()+length/move.speed+.04+.6*openings.size()+(penalty==null?0:penalty.cost());
            Node old=found.get(to);
            if(old==null || old.cost()>cost) {
                Node next=new Node(to,from,new Step(from.spot(),to,move,points,Set.copyOf(openings)),cost,remaining(to.point()));
                found.put(to,next);
                open.add(next);
            }
            return true;
        }
    }

    private static boolean trace(PursuitTerrain terrain,Vec3 start,List<Vec3> points,boolean low,boolean water,Set<BlockPos> openings) {
        Vec3 previous=start;
        for(Vec3 point:points) {
            if(!terrain.trace(previous,point,low,water,openings,true).clear()) return false;
            previous=point;
        }
        if(openings.isEmpty()) return true;
        previous=start;
        for(Vec3 point:points) {
            if(!terrain.trace(previous,point,low,water,openings,false).clear()) return false;
            previous=point;
        }
        return true;
    }

    private static List<Vec3> elbow(Vec3 from,Vec3 to) {
        if(Math.abs(from.y-to.y)<.015 || from.subtract(to).horizontalDistanceSqr()<.0001) return List.of(to);
        Vec3 bend=to.y>from.y?new Vec3(from.x,to.y,from.z):new Vec3(to.x,from.y,to.z);
        return List.of(bend,to);
    }

    private static List<Vec3> over(Vec3 from,Vec3 to,double top) {
        return List.of(new Vec3(from.x,top,from.z),new Vec3(to.x,top,to.z),to);
    }
}
