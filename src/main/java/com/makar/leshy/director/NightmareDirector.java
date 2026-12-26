package com.makar.leshy.director;

import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.horror.CueKind;
import com.makar.leshy.horror.PsychologicalHorror;
import com.makar.leshy.entity.StalkerEncounter;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Server thread only. A scene owns UUIDs, never player/entity references or chunk tickets. */
final class NightmareDirector {
    private static final int HISTORY_LIMIT=512;
    private final HorrorDirector host;
    private final MinecraftServer server;
    private final PsychologicalHorror psychology;
    private final Random rng;
    private final List<Scene> active=new ArrayList<>();
    // Runtime-only novelty, survives dawn. LRU bounded even with large player turnover.
    private final LinkedHashMap<UUID,History> histories=new LinkedHashMap<>(16,.75f,true);
    private final Deque<NightmarePolicy.Story> global=new ArrayDeque<>();
    private static final class History {
        final Deque<NightmarePolicy.Story> stories=new ArrayDeque<>();
        final Deque<CueKind> cues=new ArrayDeque<>();
    }
    private static final class Scene {
        final UUID anchor;
        final LinkedHashSet<UUID> members;
        final NightmarePolicy.Story story;
        final List<NightmarePolicy.Beat> beats;
        final boolean debug;
        final DirectorPolicy.Kind planned;
        final long expires;
        int index, delivered;
        long due;
        UUID physical;
        boolean announced;
        Scene(UUID anchor,Collection<UUID> members,NightmarePolicy.Story story,boolean debug,DirectorPolicy.Kind planned,long now) {
            this.anchor=anchor;this.members=new LinkedHashSet<>(members);this.story=story;
            this.debug=debug;this.planned=planned;this.beats=NightmarePolicy.beats(story);due=now;expires=now+20*480L;
        }
    }
    NightmareDirector(HorrorDirector host,MinecraftServer server,PsychologicalHorror psychology,Random rng) {
        this.host=host;this.server=server;this.psychology=psychology;this.rng=rng;
    }
    private History history(UUID id) {
        History h=histories.computeIfAbsent(id,key->new History());
        while(histories.size()>HISTORY_LIMIT) histories.remove(histories.keySet().iterator().next());
        return h;
    }
    boolean owns(UUID id) {return active.stream().anyMatch(s->s.members.contains(id));}
    boolean encounterMember(UUID encounter,UUID player) {return active.stream().anyMatch(s->encounter.equals(s.physical)&&s.members.contains(player));}
    boolean room() {return active.size()<HorrorConfig.NIGHTMARE_CONCURRENT.get();}
    private ServerPlayer player(UUID id) {return server.getPlayerList().getPlayer(id);}
    private double tension(UUID id) {PlayerState p=host.storyState(id);return p==null?50:p.tension;}
    private double fatigue(UUID id) {PlayerState p=host.storyState(id);return p==null?0:p.fatigue;}
    private boolean eligible(ServerPlayer p,boolean debug,boolean initial,long now) {
        if(p==null || !host.validHorrorTarget(p) || !HorrorConfig.PSYCHOLOGICAL_ENABLED.get()) return false;
        if(debug) return true;
        PlayerState s=host.storyState(p.getUUID());
        return s!=null && s.active && now>=s.graceUntil
                && (!initial || (s.storyCues<HorrorConfig.NIGHTMARE_MAX_CUES.get() && now>=s.cooldownUntil && s.fatigue<85 && !owns(p.getUUID())));
    }
    private List<UUID> members(ServerPlayer anchor,boolean debug,boolean group,long now,StalkerEncounter encounter) {
        ArrayList<UUID> result=new ArrayList<>();result.add(anchor.getUUID());
        if(!group || (!debug && !HorrorConfig.NIGHTMARE_GROUPS.get())) return result;
        int radius=HorrorConfig.GROUP_RADIUS.get();double r2=(double)radius*radius;
        var nearby=new ArrayList<ServerPlayer>();
        for(ServerPlayer p:anchor.serverLevel().players()) if(p!=anchor && p.distanceToSqr(anchor)<=r2 && eligible(p,debug,true,now)
                && !owns(p.getUUID()) && (debug || !nearEncounter(p,encounter))) nearby.add(p);
        nearby.sort(Comparator.comparingDouble(p->p.distanceToSqr(anchor)));
        for(ServerPlayer p:nearby) {if(result.size()>=HorrorConfig.NIGHTMARE_GROUP_SIZE.get()) break;result.add(p.getUUID());}
        return result;
    }
    private boolean budget(UUID id,boolean debug) {
        PlayerState s=host.storyState(id);
        return debug || (s!=null && s.storyCues<HorrorConfig.NIGHTMARE_MAX_CUES.get());
    }
    private boolean nearEncounter(ServerPlayer p,StalkerEncounter e) {
        return e!=null && (e.targetId().equals(p.getUUID()) || (p.level()==e.mob().level() && p.distanceToSqr(e.mob())<40*40));
    }
    boolean selectable(ServerPlayer p,long now,StalkerEncounter encounter) {
        return room() && eligible(p,false,true,now) && !nearEncounter(p,encounter);
    }
    boolean start(ServerPlayer p,DirectorPolicy.Kind planned,DirectorPolicy.Mood mood,long now,StalkerEncounter encounter) {
        if(!selectable(p,now,encounter)) return false;
        List<UUID> group=members(p,false,true,now,encounter);
        var h=history(p.getUUID());
        var story=NightmarePolicy.choose(rng,tension(p.getUUID()),fatigue(p.getUUID()),group.size(),mood,h.stories,global);
        // Not every scenario involving a group is shared; solo experiences remain possible.
        if(story!=NightmarePolicy.Story.COLUMN && rng.nextDouble()<.35) group=List.of(p.getUUID());
        Scene s=new Scene(p.getUUID(),group,story,false,planned,now);
        active.add(s);
        NightmarePolicy.remember(global,story,3);
        for(UUID id:group) NightmarePolicy.remember(history(id).stories,story,3);
        host.storyStarted(p,s.members,story);
        return true;
    }
    String debugStart(ServerPlayer p,NightmarePolicy.Story story,boolean group,DirectorPolicy.Kind planned,long now,StalkerEncounter encounter) {
        if(!eligible(p,true,true,now)) return "Rejected: target/night not eligible or psychology disabled";
        // Replace only intersecting scenes, and bound total admin scenes too.
        for(Scene s:List.copyOf(active)) if(s.members.contains(p.getUUID())) finish(s,now,"admin replacement",true);
        if(active.size()>=4) return "Rejected: safety cap of four concurrent stories; use /leshy nightmare stop";
        var selected=members(p,true,group,now,encounter);
        Scene s=new Scene(p.getUUID(),selected,story,true,planned,now);active.add(s);
        host.storyLog("OP story "+story+" group="+selected.size()+" climax="+planned);
        return status(now);
    }
    void tick(long now,StalkerEncounter encounter,boolean automatic) {
        for(Scene s:List.copyOf(active)) {
            if(!active.contains(s)) continue;
            if(!s.debug && (!automatic || !HorrorConfig.NIGHTMARE_ENABLED.get())) {finish(s,now,"automatic disabled",true);continue;}
            if(now>=s.expires || !validate(s,now)) {finish(s,now,"expired/protected/anchor lost",true);continue;}
            if(s.physical!=null) {
                // A reentrant event or foreign removal must not leave a story waiting forever.
                if(!host.storyEncounterAlive(s.physical)) finish(s,now,"physical encounter missing",true);
                continue;
            }
            if(now<s.due) continue;
            if(!s.debug && encounter!=null && s.members.stream().map(this::player).filter(Objects::nonNull).anyMatch(p->nearEncounter(p,encounter))) {
                finish(s,now,"other physical encounter",false);continue;
            }
            advance(s,now);
        }
    }
    private boolean validate(Scene s,long now) {
        ServerPlayer anchor=player(s.anchor);
        if(!eligible(anchor,s.debug,false,now)) return false;
        double radius=HorrorConfig.GROUP_RADIUS.get()*1.5;
        for(UUID id:List.copyOf(s.members)) {
            if(id.equals(s.anchor)) continue;
            ServerPlayer p=player(id);
            if(!eligible(p,s.debug,false,now) || p.level()!=anchor.level() || p.distanceToSqr(anchor)>radius*radius) {
                s.members.remove(id); if(p!=null) psychology.reset(p);
                if(!s.debug) host.storyRest(id,now);
            }
        }
        return true;
    }
    private void advance(Scene s,long now) {
        if(s.index>=s.beats.size()) {finish(s,now,"complete",false);return;}
        var beat=s.beats.get(s.index++);
        ServerPlayer anchor=player(s.anchor);
        if(beat.act()==NightmarePolicy.Act.ECHO && !HorrorConfig.NIGHTMARE_ECHO.get()) {finish(s,now,"echo disabled",false);return;}
        if(beat.act()==NightmarePolicy.Act.CLIMAX) {
            boolean physical=s.debug?s.planned!=DirectorPolicy.Kind.ATMOSPHERE:
                    NightmarePolicy.escalate(s.story,rng,s.planned,tension(s.anchor),fatigue(s.anchor));
            if(physical && budget(s.anchor,s.debug)) {
                UUID spawned=host.storyClimax(anchor,s.planned,s.debug);
                if(spawned!=null) {
                    s.physical=spawned;
                    if(!host.storyEncounterAlive(spawned)) {finish(s,now,"physical interrupted during spawn",true);return;}
                    host.storyLog("story "+s.story+" physical climax "+s.planned);return;
                }
            }
        }
        // Occasional missing beat or premature ending: silence is not a guaranteed lead-in to danger.
        if(!s.debug && beat.act()!=NightmarePolicy.Act.LEAD && rng.nextDouble()<(beat.act()==NightmarePolicy.Act.ECHO?.28:.12)) {
            host.storyLog("story "+s.story+" skipped "+beat.act());schedule(s,now);return;
        }
        CueKind sharedKind=null;Vec3 point=null;
        if(s.members.size()>1 && rng.nextDouble()<.65) {
            var options=NightmarePolicy.order(rng,beat.cues(),history(s.anchor).cues);
            for(CueKind k:options) if(NightmarePolicy.shared(k)) {sharedKind=k;break;}
            if(sharedKind!=null) point=psychology.storySoundPoint(anchor);
        }
        for(UUID id:List.copyOf(s.members)) {
            ServerPlayer p=player(id); if(!eligible(p,s.debug,false,now) || !budget(id,s.debug)) continue;
            History h=history(id);double intensity=s.debug?80:tension(id);
            CueKind sent=null;
            if(point!=null && (s.debug || !h.cues.contains(sharedKind)) && psychology.storyCue(p,sharedKind,intensity,now,point)) sent=sharedKind;
            if(sent==null) {
                var options=NightmarePolicy.order(rng,beat.cues(),h.cues);
                for(CueKind cue:options) if(psychology.storyCue(p,cue,intensity,now,null)) {sent=cue;break;}
            }
            if(sent!=null) {
                s.delivered++;
                if(!s.debug) {NightmarePolicy.remember(h.cues,sent,4);host.storyCueDelivered(id,beat.act());}
            }
        }
        if(!active.contains(s))return;
        if(!s.debug && !s.announced && s.delivered>0) {s.announced=true;host.storyAtmosphere(anchor);}
        if(!active.contains(s))return;
        host.storyLog("story "+s.story+" "+beat.act()+" group="+s.members.size()+" deliveredTotal="+s.delivered);
        schedule(s,now);
    }
    private void schedule(Scene s,long now) {
        if(s.index>=s.beats.size()) {finish(s,now,"complete",false);return;}
        if(!s.debug && s.members.stream().noneMatch(id->budget(id,false))) {finish(s,now,"cue budget exhausted",false);return;}
        if(!s.debug && s.index>=2 && (fatigue(s.anchor)>85 || rng.nextDouble()<.10)) {finish(s,now,"tension release",false);return;}
        s.due=now+NightmarePolicy.delay(rng,s.beats.get(s.index));
    }
    void encounterEnded(UUID id,boolean banished,String reason,long now) {
        for(Scene s:List.copyOf(active)) if(id.equals(s.physical)) {
            s.physical=null;
            if(banished || reason.contains("admin") || reason.contains("target") || reason.contains("night") || reason.contains("disabled") || reason.contains("lost/dead")) finish(s,now,"physical end: "+reason,true);
            else schedule(s,now);
        }
    }
    private void finish(Scene s,long now,String reason,boolean clear) {
        if(!active.remove(s)) return;
        for(UUID id:s.members) {
            if(!s.debug) host.storyRest(id,now);
            ServerPlayer p=player(id);if(clear && p!=null) psychology.reset(p);
        }
        host.storyLog("story "+s.story+" ended: "+reason+" cues="+s.delivered);
    }
    void resetPlayer(UUID id,long now) {
        for(Scene s:List.copyOf(active)) if(s.anchor.equals(id)) finish(s,now,"anchor lifecycle",true);
        else if(s.members.remove(id) && !s.debug) host.storyRest(id,now);
    }
    void end(long now) {for(Scene s:List.copyOf(active)) finish(s,now,"night closed",true);}
    void clearHistory() {histories.clear();global.clear();}
    void stopAutomatic(long now) {for(Scene s:List.copyOf(active)) if(!s.debug) finish(s,now,"auto off",true);}
    String stop(long now) {int n=active.size();for(Scene s:List.copyOf(active)) finish(s,now,"admin stop",true);return "Stopped "+n+" stories; physical encounter unchanged";}
    String next(long now) {
        int n=0;
        for(Scene s:List.copyOf(active)) if(s.debug && s.physical==null) {
            if(!validate(s,now)) {finish(s,now,"invalid target",true);continue;}
            advance(s,now);n++;
        }
        return n==0?"Rejected: no ready OP stories (physical climax must end first)":"Advanced "+n+" OP stories";
    }
    String status(long now) {
        StringBuilder b=new StringBuilder("Nightmare stories "+active.size()+"/"+HorrorConfig.NIGHTMARE_CONCURRENT.get()+" | recent="+global);
        for(Scene s:active) b.append("\n").append(s.story).append(s.debug?" OP":" auto").append(" anchor=").append(s.anchor).append(" members=").append(s.members.size()).append(" beat=").append(s.index).append('/').append(s.beats.size()).append(" next=").append(s.physical!=null?"physical":Math.max(0,(s.due-now+19)/20)+"s").append(" cues=").append(s.delivered);
        return b.toString();
    }
}
