# LESHY 0.5.5 — Against the Dark

Patch for 0.5.4. Minecraft 1.20.1 / Forge 47.4.20 / Java 17. Protocol 5: replace mod on server and clients. The GitHub main branch was still 0.5.2 (tree b97360f3039391a6c700e52be9e21ea5ffa97001); baseline reconstructed by applying released archives through 0.5.4. No GitHub writes.

## Changes

- Actual chase commitment: a visible victim within 32 blocks is pursued instead of continually rolling idle tactics, except strong light/suppression, hard time limits or deliberate OP tactics. An aggressive response to direct close player attacks now also observes LivingAttackEvent (before vanilla hurt immunity), without changing damage there. Only eligible, nearby, visible attackers; no attacks in shelters, daytime, or after actual retreat/banishment. The same provoker can extend retaliation without resetting the chase or attack budget. Different provokers cannot constantly swap the target (60 tick lock). Direct melee suppression defaults to 0.08 instead of 0.35; gunfire and beam pressure unchanged. Knockback resistance 0.90 vs 0.50; base movement speed 0.34 vs 0.30. Normal damage, armor and vanilla immunity remain.
- Routes: validated existing/partial paths, multi-goal fallback near the last known clue (45 candidate cells maximum), checks remaining route nodes, throttled unsticking and side detours. Ground step height 1.0; near real climbable blocks a bounded vertical movement controller helps follow a player above. If no useful route, try a short physical jump with checked landing and corridor. Collision/gravity still enabled, no forced chunks or block edits. Jumps use conservative full-block landing surfaces; not all fences, roofs, custom climbables or parkour are supported. Beam light reduces speed and prevents boost/jump at the stated thresholds. Movement is not teleportation. Existing Paranormal spatial shifts remain separate.
- Burst: 28 ticks, factor 1.35 on top of existing chase multiplier, 100 ticks cooldown; automatically considered when a visible target is 5–22 blocks away, mob grounded, light <0.20 and suppression <0.35. Cancels if line of sight lost, light >=0.25 or pressure >=0.45. No resets of encounter chase budget.
- Under a directed beam, lateral detours when space permits, not guaranteed light avoidance. Actual repulsion and team banishment take priority over attack and traversal.
- Four weighted attacks; range checked both at selection and impact, LOS and target eligibility rechecked; no remote damage, bypass of invulnerability, AOE against non-targets, or forced health subtraction. Attack target fixed through windup. SLASH and COMBO take short tracking steps; LUNGE physically approaches (can attempt jump); HEAVY is a slow readable strike with knockback after successful damage. Separate tracked combat motion and attack ID, client animation for burst, jump, climb and variants. Existing creature sounds reused.

| Attack | Start / impact range | Strike ticks | Damage multiplier | Recovery after animation |
|---|---|---|---|---|
| SLASH | 2.7 / 2.7 | 9 | 1 | 17 ticks |
| LUNGE | 5.5 / 2.9 | 15 | 1.35 | 30 ticks |
| COMBO | 2.8 / 2.7 | 8, 21 | 0.78 each | 25 ticks |
| HEAVY | 3.0 / 3.0 | 17 | 1.6 | 32 ticks |

New config keys under existing `[combatPolish]`: advancedCombat, obstacleJumps, climbLadders, burstSpeedFactor, burstTicks, burstCooldownTicks, retaliationSeconds, nonGunSuppressionMultiplier. Existing `meleeDamage`, `chaseSpeedMultiplier`, `pursuitSpeedFactor` and resistance settings retained. Forge corrects missing config keys on load. Defaults assume prior default meleeDamage 6 HP, chaseSpeedMultiplier 1.35, pursuitSpeedFactor 1.25. AdvancedCombat=false disables new attack selection, burst and pursuit traversal; ordinary slash and reaction fixes remain. Test balance before public deployment.

## OP test sequence

1. Back up test world. Start valid night, in allowed territory with completed onboarding. `/leshy auto off`, `/leshy profile predator`, `/leshy hunt <player>`; requires valid hidden spawn. `/leshy ai force chase` if needed. `/leshy combat` prints attempt/hit counts, burst, detours, route failures, jump and climb counters.
2. In chase, `/leshy combat attack slash|lunge|combo|heavy` (one literal at a time); ignores recovery cooldown, but not range, sight, current windup, suppression, chase/encounter budgets or zone guards. `/leshy combat burst` and `/leshy combat jump` bypass respective cooldowns in an eligible unsuppressed OP chase, still require ground and valid jump corridor; a rejected jump is normal on obstructed terrain. `/leshy dismiss` then repeat hunt without encounter cooldown.
3. Test open street sprint, turning corners, doors open/closed, stairs, one-block steps, 2–3-block gaps, ladder shaft, crossing into a protected zone, disappearance of last clue. No closed door opening/breaking, wall climbing or arbitrary long-distance parkour.
4. `/leshy stalk <player>` then punch from close; expect defensive chase if not in real retreat. Compare punches to TaCZ + active flashlight; cooperative banishment must end encounter. Try shield, escaping around a corner during windup, dodge heavy and lunge, enter sanctuary, disconnect, dawn, respawn. Make sure no hits after loss of eligibility or retreat. Verify animations on remote client. Restore `/leshy auto on` after testing.

## Verification

Java 17 compilation and 20,000 seeded attack selection tests for dependency-free CombatPolicy; syntax-only Java parser for full source tree. No ForgeGradle dependencies in this environment, Maven DNS resolution failed, no in-game verification. Physical movement and compatibility with modded movement/collision require testing, especially ladder transitions and gap traversal. No claim that every route is solvable. No new external dependencies. Installer checks source version and expected file hashes, backs up originals, refuses local modifications unless explicitly forced, and supports dry run.
