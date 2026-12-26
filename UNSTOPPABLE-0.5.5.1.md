# LESHY 0.5.5.1 — Unstoppable

Patch for 0.5.5 Against the Dark; Forge 1.20.1 / 47.4.20 / Java 17. Apply using `py -3 apply_patch.py` (default project `C:\MCDev\leshy-0.1.0`). Server and all clients must update (network protocol 6, swimming animation). No new dependencies.

## Traversal

- Ground navigation first; local mantle/vault/arc fallbacks on blocked or stalled routes. The vanilla pathfinder now considers wooden doors and floating; fallback multi-goal search includes lower floors down to six blocks beneath the clue.
- Mantle: 1–3 full-block ledges, real adjacent support and free space above the head. Wall climb: up to six blocks by default (up to eight configurable), only from an adjacent wall with support along the ascent and a safe top landing; prefers elevated known target. No arbitrary vertical flight.
- Fence and wall vault: dedicated rise, crossing and descent for 1.5-block obstacles, requiring a full-size unobstructed corridor and supported landing. Jump: sampled arcs toward landings 2–5 blocks ahead, controlled drops to four blocks below. These are local physical manoeuvres, not an unrestricted parkour graph.
- The encounter queues one absolute waypoint for the next entity travel tick; the mob executes one small displacement using normal `Entity.move` collisions. Every segment is checked twice (planning and execution), with loaded-chunk, world border, sanctuary, collision and fluid checks. On interruption, release control and let normal gravity/physics resume. No `noPhysics`, no teleport, no chunk tickets added. Ordinary paranormal teleport remains separate from this module.
- Wooden doors (including properly tagged modded `DoorBlock`s) can be opened by the vanilla door API, only within reach and on/near the current route with a clear ray. Iron doors and unrelated block types are not opened. Door remains open; no breaking or placement. By default respects Forge's mob-griefing event and gamerule. If `mobGriefing=false`, doors remain closed unless the administrator explicitly sets `respectMobGriefing=false` in `[traversal]`. This override is not recommended with other claim/protection mods unless tested. Utopia zone restrictions still apply.
- Water: local 3D steering with limited diving, ascent and lateral alternatives, deliberate shore entry, supported shore exit where possible. Air supply is unlimited while swimming support is enabled. No lava traversal. No fully global underwater pathfinder. Swimming motion is synchronized; non-lunge attacks can still be attempted in water with the existing range/LOS rules.
- Pursuit keeps following the last remembered position for up to six seconds before switching to search; active traversal can continue during search/following. Existing encounter/chase budgets, suppression, banishment and protected targets remain in force. A null target is handled safely.

## Server config (world/serverconfig/leshy-server.toml)

Forge adds defaults automatically. Restart server after editing for controlled tests.

```toml
[traversal]
openWoodenDoors = true
respectMobGriefing = true
mantleObstacles = true
mantleHeight = 3
climbWalls = true
wallHeight = 6
swim = true
swimBlocksPerTick = 0.29
maxJumpDistance = 5
maxControlledDrop = 4
jumpCooldownTicks = 25
```

Existing `[combatPolish]` flags `obstacleJumps` and `climbLadders` remain respected for jumps and ladders respectively. Wall climbing requires `mantleObstacles=true` as well. Speeds are blocks per server tick for special movement; ordinary walk/chase speeds unchanged.

## OP test commands (permission 2)

`/leshy traversal` reports counts of jumps, climbs, door opens, swim ticks and aborted planned movements. `/leshy traversal mantle|wall|jump|drop|door|swim` attempts a single specified manoeuvre in a live, unsuppressed manual chase. No manoeuvre cooldown for OP attempts, but actual geometrical requirements, safety and the chase budget apply. `/leshy combat jump` still automatically selects an appropriate local traversal. Use `/leshy auto off`, `/leshy hunt <player>`, then the test commands. A failed geometry check returns an explicit rejection, not a teleport.

## In-game acceptance checklist (not yet run)

1. Night, valid noncreative target in Lesetsk, enable manual hunt. Build test obstacles in a disposable world/area outside sanctuaries, not the live map.
2. Full-block steps 1/2/3 high, with at least two blocks of free space above. Verify actual ascent and movement toward the target; repeat with an overhang and confirm no clipping.
3. Fence, wall and closed wooden door; confirm actual vault/open and pursuit. Repeat with iron door, mobGriefing=false, and a wooden door at a protected boundary. Check that the door state does not change in prohibited cases.
4. Gaps 2–5 blocks between takeoff and landing centers; controlled drops 1–4 blocks. Verify no invisible bridge if the landing is removed mid-jump, normal falling when a movement aborts, and no movement into unloaded chunks.
5. Climb six-block facade with ledge, then remove support or obstruct the top; check abort. No automatic crawling through one-block apertures; body is 0.65 x 1.95 and needs full clearance.
6. Pool, underwater target, shoreline and obstructed water path. Verify diving, ascent, melee range/LOS, exit where reachable, no lava traversal.
7. During each traversal enter Hill/Camp, disconnect target, end night, or suppress the monster. No further special movement/attack or door interaction should occur after eligibility is lost. Verify one entity only; no reset of chase or resistance budget.
8. Check repeat runs and server tick time; local route searches are bounded, but actual performance and modded collision behavior require profiling.

## Verification

- Java 17 pure geometry compilation and 4,836 cases: endpoint, maximum per-step displacement, mantle clearance and fence vault.
- Java 17 syntax parse of all 37 main Java files (not type attribution).
- Forge API names checked against 1.20.1 documentation. Full ForgeGradle compile and game tests not performed: no Gradle/Forge dependencies and DNS to Maven unavailable in this environment.
- Local navigation remains heuristic. Complex urban parkour, one-block-high windows, fully submerged global routing, arbitrary wall adhesion, closed iron doors and custom locked doors are not guaranteed. The manual path is a controlled kinematic manoeuvre, not a ballistic simulation. All limits and balance are provisional.
