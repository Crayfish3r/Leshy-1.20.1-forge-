package com.makar.leshy.director;

import com.makar.leshy.Leshy;
import com.makar.leshy.ai.UtilityBrain;
import com.makar.leshy.compat.UtopiaBridge;
import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.event.HorrorPlanEvent;
import com.makar.leshy.entity.StalkerEncounter;
import com.makar.leshy.entity.StalkerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import java.util.*;

/** One director per logical server. All methods run on its game thread. No chunk loads. */
public final class HorrorDirector {
    private final MinecraftServer server;
    private final com.makar.leshy.horror.PsychologicalHorror psychology;
    private final NightmareDirector nightmare;
    private final UtopiaBridge bridge = new UtopiaBridge();
    private final com.makar.leshy.compat.FlashierBridge flashier = new com.makar.leshy.compat.FlashierBridge();
    private final Random random = new Random();
    private final Map<UUID, PlayerState> players = new HashMap<>();
    private record Noise(Vec3 point,double amount,double radius,String source) {}
    private final Map<UUID,Noise> pendingNoise = new HashMap<>();
    private final Set<UUID> pendingDeaths = new HashSet<>();
    private final ArrayDeque<String> recent = new ArrayDeque<>();
    private long tick, nextPlanAt, lastDayTime = Long.MIN_VALUE, nightId = Long.MIN_VALUE;
    private ServerLevel nightLevel;
    private NightPhase phase = NightPhase.DAY;
    private DirectorPolicy.Mood mood = DirectorPolicy.Mood.NORMAL;
    private int plans, hunts;
    private UtilityBrain.Archetype archetype, debugArchetype;
    private boolean paused, automatic=true;
    private StalkerEncounter encounter;
    private long nextEncounterAt;
    private record Participant(ServerPlayer player, PlayerState state, UtopiaBridge.Access access) {}
    private record Cell(int x, int z) {
        static Cell of(ServerPlayer p) { return new Cell(Math.floorDiv(p.getBlockX(), 64), Math.floorDiv(p.getBlockZ(), 64)); }
    }
    public HorrorDirector(MinecraftServer server) {
        this.server = server;
        this.psychology = new com.makar.leshy.horror.PsychologicalHorror(server,this);
        this.nightmare = new NightmareDirector(this,server,psychology,random);
        Leshy.LOG.info("Psychological Horror started, mode={}", bridge.mode());
    }
    public void tick() {
        tick++;
        // LivingDeathEvent is fired inside hurt(), before other mods may cancel death.
        // Resolve on the next director tick, never tear down a running strike callback.
        for (UUID dead : List.copyOf(pendingDeaths)) {
            ServerPlayer p=server.getPlayerList().getPlayer(dead);
            if(p!=null && !p.isAlive()) resetPresence(p);
        }
        pendingDeaths.clear();
        ServerLevel level = null;
        if (!paused && HorrorConfig.ENABLED.get()) {
            for (ServerLevel candidate : server.getAllLevels()) {
                if (bridge.supports(candidate)) { level = candidate; break; }
            }
        }
        // A frozen world clock is not an endless hunt. Do not alter the gamerule.
        if (level == null || !level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) { if(nightLevel!=null) endNight(); return; }
        long time = level.getDayTime();
        NightPhase current = NightPhase.at(time);
        if (current == NightPhase.DAY) { if(nightLevel!=null) endNight(); return; }
        long id = Math.floorDiv(time, 24000L);
        if (level != nightLevel || id != nightId || time < lastDayTime) {
            endNight();
            nightLevel = level; nightId = id;
            mood = DirectorPolicy.mood(random, HorrorConfig.QUIET_CHANCE.get(), HorrorConfig.SEVERE_CHANCE.get());
            archetype=UtilityBrain.Archetype.roll(random);
            nextPlanAt = tick + interval();
            Leshy.LOG.info("Night {} opened: {} / {}", nightId, mood,archetype);
        }
        phase = current; lastDayTime = time;
        // World access occurs on the normal server tick, not inside EntityJoinLevelEvent.
        for (var shot:pendingNoise.entrySet()) {
            ServerPlayer p=server.getPlayerList().getPlayer(shot.getKey());
            Noise noise=shot.getValue();
            if (p!=null) reportNoiseAt(p,noise.amount(),noise.point(),noise.radius(),noise.source());
        }
        pendingNoise.clear();
        if (encounter != null) {
            var active = encounter;
            if (!HorrorConfig.STALKER_ENABLED.get() || !active.tick(tick)) {
                if (encounter == active) stopEncounter(active.ending().isEmpty() ? "disabled" : active.ending());
            }
        }
        psychology.tick(tick,encounter);
        if(tick%5==0) nightmare.tick(tick,encounter,automatic);
        if (tick % 20 != 0) return;
        sample(level);
    }
    private void endNight() {
        stopEncounter("night closed");
        nightmare.end(tick);
        psychology.end();
        nextEncounterAt = 0;
        if (nightLevel != null) Leshy.LOG.info("Night {} closed: {} plans, {} hunt plans", nightId, plans, hunts);
        nightLevel = null; nightId = Long.MIN_VALUE; lastDayTime = Long.MIN_VALUE;
        phase = NightPhase.DAY; archetype=null; players.clear(); pendingNoise.clear(); pendingDeaths.clear(); plans = hunts = 0; nextPlanAt = 0;
        // Recent bounded diagnostic history survives dawn; no live targets retained.
    }
    private long interval() {
        int a = HorrorConfig.EVENT_INTERVAL_MIN.get(), b = HorrorConfig.EVENT_INTERVAL_MAX.get();
        int min = Math.min(a, b), max = Math.max(a, b);
        double scale = switch (mood) { case QUIET -> 1.65; case NORMAL -> 1; case SEVERE -> 0.75; };
        return Math.max(100L, Math.round((min + random.nextInt(max - min + 1)) * 20.0 * scale));
    }
    private boolean validPlayer(ServerPlayer p, ServerLevel level) {
        return p != null && p.serverLevel() == level && p.isAlive() && !p.isRemoved() && !p.isSpectator()
                && !p.isCreative() && !(p instanceof FakePlayer);
    }
    private void sample(ServerLevel level) {
        var eligible = new ArrayList<Participant>();
        var cells = new HashMap<Cell, List<Participant>>();
        // Mark inactive first; offline state cannot be selected. Keep cooldown/history until dawn.
        for (PlayerState state : players.values()) state.active = false;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!validPlayer(p, level)) continue;
            var state = players.computeIfAbsent(p.getUUID(), key -> new PlayerState(tick, HorrorConfig.GRACE_SECONDS.get()));
            var access = bridge.access(p);
            state.zone = access.zone();
            BlockPos pos = BlockPos.containing(p.getX(), p.getEyeY(), p.getZ());
            if (!access.eligible() || !level.hasChunkAt(pos)) { state.sheltered(); continue; }
            var participant = new Participant(p, state, access);
            eligible.add(participant);
            cells.computeIfAbsent(Cell.of(p), key -> new ArrayList<>()).add(participant);
        }
        // A bridge error midway through iteration invalidates the entire sample.
        if (!bridge.supports(level)) { endNight(); return; }
        int radius = HorrorConfig.GROUP_RADIUS.get();
        double radiusSquared = (double) radius * radius;
        for (Participant participant : eligible) {
            ServerPlayer p = participant.player();
            Cell cell = Cell.of(p);
            int nearby = 0;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                var bucket = cells.get(new Cell(cell.x() + dx, cell.z() + dz));
                if (bucket == null) continue;
                for (Participant other : bucket) {
                    if (other != participant && p.distanceToSqr(other.player()) <= radiusSquared) nearby++;
                }
            }
            int light = level.getBrightness(LightLayer.BLOCK, BlockPos.containing(p.getX(), p.getEyeY(), p.getZ()));
            double dark = Math.max(0, 1 - light / (double) HorrorConfig.DARK_LIGHT.get());
            PlayerState state=participant.state();
            state.sample(dark, nearby, p.isSprinting(), participant.access().risk(), phase, mood);
            boolean engaged=nightmare.owns(p.getUUID()) || (encounter!=null && encounter.targets(p.getUUID()));
            state.tension=NightmarePolicy.tension(state.tension,state.pressure,engaged);
            state.fatigue=NightmarePolicy.fatigue(state.fatigue,engaged);
        }
        if (automatic && tick >= nextPlanAt && plans < HorrorConfig.MAX_EVENTS.get()) {
            nextPlanAt = tick + interval();
            select(level, eligible);
        }
    }
    private void select(ServerLevel level, List<Participant> eligible) {
        boolean stories=HorrorConfig.NIGHTMARE_ENABLED.get() && HorrorConfig.PSYCHOLOGICAL_ENABLED.get();
        if(stories && !nightmare.room()) return;
        double total = 0;
        var candidates = new ArrayList<Participant>();
        for (Participant p : eligible) {
            var s = p.state();
            if (tick < s.graceUntil || tick < s.cooldownUntil || nightmare.owns(p.player().getUUID())) continue;
            if(stories && !nightmare.selectable(p.player(),tick,encounter)) continue;
            candidates.add(p);
            total += selectionWeight(s,stories);
        }
        if (candidates.isEmpty()) return;
        double roll = random.nextDouble() * total;
        Participant selected = candidates.get(candidates.size() - 1);
        for (Participant p : candidates) {
            roll -= selectionWeight(p.state(),stories);
            if (roll < 0) { selected = p; break; }
        }
        ServerPlayer target = selected.player();
        if (!validPlayer(target, level) || !bridge.access(target).eligible()) return;
        if (NightPhase.at(level.getDayTime()) == NightPhase.DAY || !level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) return;
        PlayerState s = selected.state();
        var kind = DirectorPolicy.choose(random, phase, mood, s.pressure, HorrorConfig.HUNT_THRESHOLD.get(), hunts < HorrorConfig.MAX_HUNTS.get());
        if(stories) { nightmare.start(target,kind,mood,tick,encounter);return; }
        if (kind != DirectorPolicy.Kind.ATMOSPHERE && !startEncounter(target, kind, false)) kind = DirectorPolicy.Kind.ATMOSPHERE;
        recordPlan(target, s, kind);
    }
    private static double selectionWeight(PlayerState s,boolean stories) {
        double base=DirectorPolicy.weight(s.pressure,s.personalPlans);
        return stories?NightmarePolicy.weight(base,s.tension,s.fatigue):base;
    }
    PlayerState storyState(UUID id) {return players.get(id);}
    void storyLog(String text) {remember(text);if(HorrorConfig.LOG_PLANS.get()) Leshy.LOG.info("[STORY] {}",text);}
    void storyStarted(ServerPlayer anchor,Collection<UUID> members,NightmarePolicy.Story story) {
        plans++;
        for(UUID id:members) {
            PlayerState s=players.get(id);if(s==null) continue;
            s.personalPlans++;
            s.cooldownUntil=Math.max(s.cooldownUntil,tick+HorrorConfig.COOLDOWN_SECONDS.get()*20L);
        }
        storyLog("story "+story+" start target="+anchor.getGameProfile().getName()+" group="+members.size());
    }
    void storyCueDelivered(UUID id,NightmarePolicy.Act act) {
        PlayerState s=players.get(id);if(s==null)return;
        s.storyCues++;
        s.tension=DirectorPolicy.clamp(s.tension+(act==NightmarePolicy.Act.CLIMAX?16:8));
        s.fatigue=DirectorPolicy.clamp(s.fatigue+(act==NightmarePolicy.Act.CLIMAX?22:14));
    }
    void storyRest(UUID id,long now) {
        PlayerState s=players.get(id);if(s==null)return;
        s.cooldownUntil=Math.max(s.cooldownUntil,now+Math.max(HorrorConfig.COOLDOWN_SECONDS.get(),HorrorConfig.NIGHTMARE_REST.get())*20L);
    }
    void storyAtmosphere(ServerPlayer target) {
        if(!validHorrorTarget(target))return;
        PlayerState s=players.get(target.getUUID());
        if(s!=null) MinecraftForge.EVENT_BUS.post(new HorrorPlanEvent(target,DirectorPolicy.Kind.ATMOSPHERE,nightId,s.pressure));
    }
    UUID storyClimax(ServerPlayer target,DirectorPolicy.Kind kind,boolean debug) {
        if(kind==DirectorPolicy.Kind.ATMOSPHERE || !validEncounterTarget(target)) return null;
        PlayerState s=players.get(target.getUUID());
        if(!debug) {
            if(s==null || !s.active || tick<s.graceUntil || encounter!=null || tick<nextEncounterAt) return null;
            if(kind==DirectorPolicy.Kind.HUNT && (hunts>=HorrorConfig.MAX_HUNTS.get() || !huntAllowed()
                    || mood==DirectorPolicy.Mood.QUIET || s.pressure<HorrorConfig.HUNT_THRESHOLD.get())) return null;
            if(kind==DirectorPolicy.Kind.STALK && (phase==NightPhase.AWAKENING || s.pressure<30)) return null;
        }
        if(!startEncounter(target,kind,debug))return null;
        if(encounter==null || !encounter.mob().isAlive() || encounter.mob().isRemoved()) return null;
        UUID spawned=encounter.mob().getUUID();
        if(!debug) {
            if(kind==DirectorPolicy.Kind.HUNT) hunts++;
            storyCueDelivered(target.getUUID(),NightmarePolicy.Act.CLIMAX);
            MinecraftForge.EVENT_BUS.post(new HorrorPlanEvent(target,kind,nightId,s.pressure));
        }
        return spawned;
    }
    boolean storyEncounterAlive(UUID id) {return encounter!=null && id.equals(encounter.mob().getUUID());}
    public String nightmareStatus() {return nightmare.status(tick);}
    public String debugStory(ServerPlayer p,NightmarePolicy.Story story,boolean group,DirectorPolicy.Kind climax) {
        if(climax!=DirectorPolicy.Kind.ATMOSPHERE && !NightmarePolicy.physical(story))return "Rejected: this story has no physical climax";
        return nightmare.debugStart(p,story,group,climax,tick,encounter);
    }
    public String debugStoryNext() {return nightmare.next(tick);}
    public String debugStoryStop() {return nightmare.stop(tick);}
    private void recordPlan(ServerPlayer target, PlayerState s, DirectorPolicy.Kind kind) {
        s.personalPlans++; s.cooldownUntil = tick + HorrorConfig.COOLDOWN_SECONDS.get() * 20L;
        plans++; if (kind == DirectorPolicy.Kind.HUNT) hunts++;
        String entry = String.format(Locale.ROOT, "night=%d phase=%s %s target=%s pressure=%.1f zone=%s", nightId, phase, kind, target.getGameProfile().getName(), s.pressure, s.zone);
        remember(entry);
        if (HorrorConfig.LOG_PLANS.get()) Leshy.LOG.info("[PLAN] {}", entry);
        psychology.plan(target,kind,s.pressure,tick);
        MinecraftForge.EVENT_BUS.post(new HorrorPlanEvent(target, kind, nightId, s.pressure));
    }
    private void remember(String entry) {
        if (recent.size() >= 32) recent.removeFirst();
        recent.addLast(entry);
    }
    public boolean ownsStalker(StalkerEntity mob) { return encounter != null && encounter.mob() == mob; }
    public boolean permitsStalkerPosition(ServerLevel level, double x, double z) {
        // Preserve the exact existing two-block margin, without repeated dimension lookups.
        return level==nightLevel && bridge.permitsPositionWithMargin(level,x,z,2);
    }
    private boolean liveNight() {
        return !paused && HorrorConfig.ENABLED.get() && HorrorConfig.STALKER_ENABLED.get()
                && nightLevel != null && bridge.supports(nightLevel)
                && nightLevel.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)
                && NightPhase.at(nightLevel.getDayTime()) != NightPhase.DAY
                && Math.floorDiv(nightLevel.getDayTime(), 24000L) == nightId
                && nightLevel.getDayTime() >= lastDayTime;
    }
    public boolean canTickStalker(StalkerEntity mob) {
        return ownsStalker(mob) && liveNight() && mob.level() == nightLevel
                && permitsStalkerPosition(nightLevel, mob.getX(), mob.getZ());
    }
    public boolean canTraverseStalker(StalkerEntity mob) {
        return canTickStalker(mob) && validEncounterTarget(server.getPlayerList().getPlayer(encounter.targetId()));
    }
    public String traversalStatus() {return encounter==null?"No active encounter":encounter.traversalStatus();}
    public String debugTraversal(String action) {return encounter==null?"Rejected: no active encounter":encounter.debugTraversal(action,tick);}
    public String navigationStatus() {return encounter==null?"No active encounter":encounter.navigationStatus(tick);}
    public String debugNavigationReplan() {return encounter==null?"Rejected: no active encounter":encounter.debugReplan();}
    public String debugNavigationParticles(ServerPlayer viewer) {
        return encounter==null?"Rejected: no active encounter":encounter.debugParticles(viewer);
    }
    public boolean validHorrorTarget(ServerPlayer target) {
        return target!=null && !paused && HorrorConfig.ENABLED.get() && nightLevel!=null
                && validPlayer(target,nightLevel) && bridge.supports(nightLevel)
                && nightLevel.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)
                && NightPhase.at(nightLevel.getDayTime())!=NightPhase.DAY
                && Math.floorDiv(nightLevel.getDayTime(),24000L)==nightId
                && nightLevel.getDayTime()>=lastDayTime && bridge.access(target).eligible()
                && nightLevel.hasChunkAt(target.blockPosition());
    }
    public String debugCue(ServerPlayer target,com.makar.leshy.horror.CueKind kind) {
        return psychology.debug(target,kind,tick);
    }
    public boolean validEncounterTarget(ServerPlayer target) {
        return liveNight() && validPlayer(target, nightLevel) && bridge.access(target).eligible()
                && nightLevel.hasChunkAt(target.blockPosition());
    }
    public boolean canRetarget(ServerPlayer target,boolean debug) {
        if(!validEncounterTarget(target)) return false;
        if(debug) return true;
        PlayerState s=players.get(target.getUUID());
        boolean sameStory=encounter!=null && nightmare.encounterMember(encounter.mob().getUUID(),target.getUUID());
        return s!=null && s.active && tick>=s.graceUntil && (sameStory || (!nightmare.owns(target.getUUID()) && tick>=s.cooldownUntil));
    }
    public void targetChanged(UUID previous,ServerPlayer target,boolean debug) {
        ServerPlayer old=server.getPlayerList().getPlayer(previous);
        if(old!=null) psychology.reset(old);
        if(!debug) {
            PlayerState s=players.get(target.getUUID());
            if(s!=null) s.cooldownUntil=Math.max(s.cooldownUntil,tick+HorrorConfig.COOLDOWN_SECONDS.get()*20L);
        }
        remember("retarget "+previous+" -> "+target.getGameProfile().getName());
    }
    public boolean paranormalCue(ServerPlayer p,com.makar.leshy.horror.CueKind kind) { return psychology.paranormal(p,kind,tick); }
    public void feintCue(StalkerEntity mob) { psychology.feint(mob,tick); }
    public String paranormalStatus() { return encounter==null?"No active encounter":encounter.paranormalStatus(tick); }
    public String predatorStatus() { return encounter==null?"No active encounter":encounter.memoryStatus(tick); }
    public String debugRetarget(ServerPlayer p) { return encounter==null?"Rejected: no active encounter":encounter.debugRetarget(p,tick); }
    public boolean huntAllowed() { return liveNight() && NightPhase.at(nightLevel.getDayTime()).permitsHunt(); }
    private boolean startEncounter(ServerPlayer target, DirectorPolicy.Kind kind, boolean debug) {
        if (!validEncounterTarget(target) || (!debug && (encounter != null || tick < nextEncounterAt
                || (kind == DirectorPolicy.Kind.HUNT && !huntAllowed())))) return false;
        var profile=debug && debugArchetype!=null?debugArchetype:archetype;
        if(profile==null) return false;
        var candidate = StalkerEncounter.prepare(this, target, kind, tick, random, profile, debug);
        if (candidate == null) { remember("spawn skipped: no safe hidden position for " + target.getGameProfile().getName()); return false; }
        // Only replace after a safe spawn candidate has been found; never maintain two live mobs.
        if(debug && encounter!=null) stopEncounter("admin replacement");
        // Claim before addFreshEntity, because EntityJoinLevelEvent checks ownership synchronously.
        encounter = candidate;
        boolean added=candidate.spawn();
        if (!added || encounter!=candidate || candidate.mob().isRemoved() || !candidate.mob().isAlive()) {
            candidate.discard();
            if(encounter==candidate) encounter=null;
            remember("spawn rejected/interrupted by world/event"); return false;
        }
        remember("spawned " + kind + " " + candidate.status());
        return true;
    }
    public com.makar.leshy.compat.FlashierBridge flashier() { return flashier; }
    public float resistanceDamage(StalkerEntity mob, net.minecraft.world.damagesource.DamageSource source,float amount) {
        if (!ownsStalker(mob) || !canTickStalker(mob)) return amount;
        return encounter.resistanceDamage(source,amount,tick);
    }
    public void provoke(StalkerEntity mob,net.minecraft.world.damagesource.DamageSource source,float amount) {
        if(ownsStalker(mob) && canTickStalker(mob)) encounter.provoke(source,amount);
    }
    public String combatStatus() {return encounter==null?"No active encounter":encounter.combatStatus();}
    public String debugAttack(com.makar.leshy.ai.CombatPolicy.Attack attack) {return encounter==null?"Rejected: no active encounter":encounter.debugAttack(attack,tick);}
    public String debugMovement(boolean jump) {return encounter==null?"Rejected: no active encounter":encounter.debugMovement(jump,tick);}
    public String resistanceStatus() {
        return com.makar.leshy.compat.TaczBridge.status()+" | "+flashier.status()+" | "+encounterStatus();
    }
    public String reloadLights() { return flashier.reload(); }
    public String inspectLight(ServerPlayer player) { return flashier.inspect(player); }
    private void stopEncounter(String reason) {
        if (encounter == null) return;
        var old = encounter; encounter = null;
        ServerPlayer target=server.getPlayerList().getPlayer(old.targetId());
        if(target!=null) psychology.reset(target);
        old.discard();
        int cooldown=HorrorConfig.ENCOUNTER_COOLDOWN.get();
        if (old.banished()) cooldown=Math.max(cooldown,HorrorConfig.BANISH_COOLDOWN.get());
        nextEncounterAt = Math.max(nextEncounterAt,tick + cooldown*20L);
        remember("encounter ended: " + reason);
        nightmare.encounterEnded(old.mob().getUUID(),old.banished(),reason,tick);
    }
    public String encounterStatus() {
        return encounter == null ? "No active stalker; global cooldown=" + Math.max(0,(nextEncounterAt-tick+19)/20) + "s" : encounter.status();
    }
    public String dismissEncounter() { stopEncounter("admin dismiss"); return encounterStatus(); }
    /** OP-only explicit encounter. No automatic plan budgets/cooldowns are consumed. */
    public String debugEncounter(ServerPlayer target, DirectorPolicy.Kind kind) {
        if (kind == DirectorPolicy.Kind.ATMOSPHERE || !validEncounterTarget(target)) return "Rejected: target/night not eligible (check Utopia, onboarding, survival and world clock)";
        if (!startEncounter(target, kind, true)) return "Rejected: no safe hidden spawn position or spawn refused";
        remember("OP encounter: "+kind+" target="+target.getGameProfile().getName());
        return encounterStatus();
    }
    public String intelligenceStatus() {
        return "night archetype="+archetype+" | OP override="+(debugArchetype==null?"auto":debugArchetype)
                +" | "+(encounter==null?"no active encounter":encounter.intelligenceStatus());
    }
    public String debugIntent(UtilityBrain.Intent value) {
        return encounter==null?"Rejected: no active encounter":encounter.debugIntent(value,tick);
    }
    public String debugProfile(UtilityBrain.Archetype value) {
        debugArchetype=value;
        return "Next OP encounter archetype: "+(value==null?"auto (night profile)":value);
    }
    /** Testing switch: leave the night runtime and manual commands active. */
    public String debugAutomatic(boolean enabled) {
        automatic=enabled;
        if(!enabled) nightmare.stopAutomatic(tick);
        if(enabled && nightLevel!=null) nextPlanAt=tick+interval();
        return "Automatic plans "+(enabled?"enabled":"disabled (OP commands remain active)");
    }
    public String debugClearCue(ServerPlayer target) {
        psychology.reset(target);
        return "Cleared cues for "+target.getGameProfile().getName();
    }
    public void queueDeath(ServerPlayer player) {
        if(server.isSameThread() && nightLevel!=null) pendingDeaths.add(player.getUUID());
    }
    public void resetPresence(ServerPlayer player) {
        pendingDeaths.remove(player.getUUID());
        nightmare.resetPlayer(player.getUUID(),tick);
        psychology.reset(player);
        pendingNoise.remove(player.getUUID());
        if (encounter != null) {
            encounter.forget(player.getUUID());
            if(encounter.targets(player.getUUID())) stopEncounter("target lifecycle reset");
        }
        PlayerState s = players.get(player.getUUID());
        if (s != null) s.resetPresence(tick, HorrorConfig.GRACE_SECONDS.get());
    }
    /** Coalesce pellets and bursts, without world access in the entity-join callback. */
    public void queueGunNoise(ServerPlayer player) {
        queueEnvironmentNoise(player,player.position(),12,HorrorConfig.HEARING_RANGE.get(),"gunshot");
    }
    public void queueEnvironmentNoise(ServerPlayer player,Vec3 point,double amount,double radius,String source) {
        if(server.isSameThread() && nightLevel!=null && !paused && player.serverLevel()==nightLevel
                && point!=null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
                && Double.isFinite(amount) && amount>0 && Double.isFinite(radius) && radius>0)
            pendingNoise.merge(player.getUUID(),new Noise(point,amount,radius,source),(a,b)->b.radius()>=a.radius()?b:a);
    }
    /** Optional server-side integration for gunshots or other real, validated noise sources. */
    public void reportNoise(ServerPlayer player, double amount) {
        if (!server.isSameThread()) return;
        reportNoiseAt(player,amount,player.position(),Math.min(HorrorConfig.HEARING_RANGE.get(),Math.max(3,amount*2)),"interaction");
    }
    private void reportNoiseAt(ServerPlayer player,double amount,Vec3 origin,double radius,String source) {
        if (!server.isSameThread() || paused || nightLevel == null || !HorrorConfig.ENABLED.get()
                || !nightLevel.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT) || !Double.isFinite(amount) || amount <= 0) return;
        if (!validPlayer(player, nightLevel) || NightPhase.at(nightLevel.getDayTime()) == NightPhase.DAY || !bridge.access(player).eligible()) return;
        var s = players.get(player.getUUID());
        if (s != null && s.active) s.noise = DirectorPolicy.clamp(s.noise + Math.min(amount, 100));
        if(encounter!=null) encounter.noise(player,origin,radius,tick,source);
    }
    public String status() {
        long active = players.values().stream().filter(p -> p.active).count();
        return String.format(Locale.ROOT, "LESHY 0.5.7 | %s | enabled=%s paused=%s automatic=%s | phase=%s mood=%s night=%s | eligible=%d tracked=%d | plans=%d/%d hunts=%d/%d | next=%ss",
                bridge.mode(), HorrorConfig.ENABLED.get(), paused, automatic, phase, nightLevel == null ? "-" : mood, nightLevel == null ? "-" : nightId,
                active, players.size(), plans, HorrorConfig.MAX_EVENTS.get(), hunts, HorrorConfig.MAX_HUNTS.get(), nightLevel == null ? "-" : Math.max(0, (nextPlanAt - tick + 19) / 20)) + " | " + encounterStatus() + " | " + nightmare.status(tick);
    }
    public String describe(ServerPlayer player) {
        PlayerState s = players.get(player.getUUID());
        if (s == null) return player.getGameProfile().getName() + ": no state in current night | " + psychology.describe(player,tick);
        return String.format(Locale.ROOT, "%s | eligible=%s zone=%s fear=%.1f pressure=%.1f darkness=%.2f noise=%.1f exposure=%.1f companions=%d personalPlans=%d grace=%ds cooldown=%ds",
                player.getGameProfile().getName(), s.active, s.zone, s.fear, s.pressure, s.darkness, s.noise, s.exposure, s.companions, s.personalPlans,
                Math.max(0, (s.graceUntil - tick + 19) / 20), Math.max(0, (s.cooldownUntil - tick + 19) / 20)) + String.format(Locale.ROOT," | tension=%.1f fatigue=%.1f storyCues=%d",s.tension,s.fatigue,s.storyCues) + " | " + psychology.describe(player,tick);
    }
    public List<String> recent() { return List.copyOf(recent); }
    public void setPaused(boolean value) { paused = value; if (value) endNight(); }
    public boolean owns(MinecraftServer value) { return server == value; }
    public void close() { endNight(); nightmare.clearHistory(); recent.clear(); }
}
