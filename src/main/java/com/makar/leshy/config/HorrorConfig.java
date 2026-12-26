package com.makar.leshy.config;

import net.minecraftforge.common.ForgeConfigSpec;

public final class HorrorConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED, STANDALONE, PROTECT_NEWCOMERS, LOG_PLANS;
    public static final ForgeConfigSpec.IntValue GROUP_RADIUS, DARK_LIGHT, GRACE_SECONDS, COOLDOWN_SECONDS,
            EVENT_INTERVAL_MIN, EVENT_INTERVAL_MAX, MAX_HUNTS, MAX_EVENTS;
    public static final ForgeConfigSpec.DoubleValue QUIET_CHANCE, SEVERE_CHANCE, HUNT_THRESHOLD;
    public static final ForgeConfigSpec.BooleanValue STALKER_ENABLED;
    public static final ForgeConfigSpec.IntValue SPAWN_MIN, SPAWN_MAX, OBSERVE_SECONDS, FOLLOW_SECONDS,
            MANIFEST_SECONDS, CHASE_SECONDS, RETREAT_SECONDS, ENCOUNTER_COOLDOWN, SPAWN_ATTEMPTS;
    public static final ForgeConfigSpec.DoubleValue WALK_SPEED, CHASE_SPEED, MELEE_DAMAGE, RETREAT_DAMAGE;
    public static final ForgeConfigSpec.BooleanValue PSYCHOLOGICAL_ENABLED, SILHOUETTES, JUMPSCARES;
    public static final ForgeConfigSpec.IntValue CUE_COOLDOWN, PULSE_SECONDS, MAX_STINGS, STING_COOLDOWN;
    public static final ForgeConfigSpec.DoubleValue SILHOUETTE_CHANCE, STING_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue RESISTANCE_ENABLED, FLASHIER_ENABLED;
    public static final ForgeConfigSpec.IntValue BANISH_COOLDOWN;
    public static final ForgeConfigSpec.DoubleValue LIGHT_RATE, FIRE_RATE, RESISTANCE_DECAY, TEAM_MULTIPLIER,
            LIGHT_SLOW, INTERRUPT_PRESSURE, LIT_DAMAGE_MULTIPLIER, UNLIT_DAMAGE_MULTIPLIER;
    public static final ForgeConfigSpec.IntValue AI_DECISION_MIN, AI_DECISION_MAX, AI_ENCOUNTER_LIMIT;
    public static final ForgeConfigSpec.BooleanValue AI_ENABLED;
    public static final ForgeConfigSpec.IntValue SIGHT_RANGE, HEARING_RANGE, MEMORY_SECONDS, SEARCH_SECONDS,
            SWITCH_SECONDS, MAX_SWITCHES, AMBUSH_SECONDS;
    static {
        var b = new ForgeConfigSpec.Builder();
        b.push("general");
        ENABLED = b.define("enabled", true);
        STANDALONE = b.comment("Only if Utopia is absent. Overworld only; no city or sanctuary protection.").define("standaloneWithoutUtopia", false);
        PROTECT_NEWCOMERS = b.comment("Require completed Utopia onboarding.").define("protectNewcomers", true);
        LOG_PLANS = b.comment("Log director plans to server log, not to players.").define("logPlans", false);
        b.pop(); b.push("perception");
        GROUP_RADIUS = b.defineInRange("groupRadiusBlocks", 24, 4, 64);
        DARK_LIGHT = b.comment("Block-light threshold; not shader or flashlight brightness.").defineInRange("darkBlockLightThreshold", 7, 1, 15);
        GRACE_SECONDS = b.defineInRange("graceSeconds", 45, 0, 600);
        COOLDOWN_SECONDS = b.defineInRange("personalCooldownSeconds", 90, 10, 1800);
        b.pop(); b.push("director");
        EVENT_INTERVAL_MIN = b.defineInRange("minIntervalSeconds", 35, 5, 600);
        EVENT_INTERVAL_MAX = b.defineInRange("maxIntervalSeconds", 75, 5, 600);
        MAX_HUNTS = b.defineInRange("maxHuntPlansPerNight", 2, 0, 20);
        MAX_EVENTS = b.defineInRange("maxPlansPerNight", 18, 0, 200);
        QUIET_CHANCE = b.defineInRange("quietNightChance", 0.20, 0.0, 1.0);
        SEVERE_CHANCE = b.defineInRange("severeNightChance", 0.15, 0.0, 1.0);
        HUNT_THRESHOLD = b.defineInRange("huntThreshold", 65.0, 0.0, 100.0);
        b.pop(); b.push("stalker");
        STALKER_ENABLED = b.define("enabled", true);
        SPAWN_MIN = b.defineInRange("spawnMinBlocks", 24, 16, 48);
        SPAWN_MAX = b.defineInRange("spawnMaxBlocks", 40, 16, 64);
        SPAWN_ATTEMPTS = b.defineInRange("spawnAttempts", 24, 4, 48);
        OBSERVE_SECONDS = b.defineInRange("observeSeconds", 12, 3, 60);
        FOLLOW_SECONDS = b.defineInRange("followSeconds", 30, 5, 120);
        MANIFEST_SECONDS = b.defineInRange("manifestSeconds", 3, 1, 10);
        CHASE_SECONDS = b.defineInRange("chaseSeconds", 35, 5, 120);
        RETREAT_SECONDS = b.defineInRange("retreatSeconds", 10, 2, 30);
        ENCOUNTER_COOLDOWN = b.defineInRange("globalCooldownSeconds", 90, 15, 600);
        WALK_SPEED = b.defineInRange("walkSpeedMultiplier", 0.75, 0.3, 1.5);
        CHASE_SPEED = b.defineInRange("chaseSpeedMultiplier", 1.35, 0.5, 2.0);
        MELEE_DAMAGE = b.comment("Temporary ordinary melee damage; zero disables damage.").defineInRange("meleeDamage", 6.0, 0.0, 20.0);
        RETREAT_DAMAGE = b.defineInRange("retreatAfterDamage", 18.0, 1.0, 40.0);
        b.pop(); b.push("intelligence");
        AI_ENABLED=b.comment("Adaptive utility AI; false restores the classic linear encounter.").define("enabled",true);
        AI_DECISION_MIN=b.defineInRange("decisionMinTicks",40,20,200);
        AI_DECISION_MAX=b.defineInRange("decisionMaxTicks",100,20,200);
        AI_ENCOUNTER_LIMIT=b.defineInRange("maxEncounterSeconds",120,30,300);
        b.pop(); b.push("predator");
        SIGHT_RANGE=b.defineInRange("sightRangeBlocks",52,12,64);
        HEARING_RANGE=b.defineInRange("hearingRangeBlocks",48,8,64);
        MEMORY_SECONDS=b.defineInRange("memorySeconds",28,5,90);
        SEARCH_SECONDS=b.defineInRange("searchSeconds",20,3,60);
        SWITCH_SECONDS=b.defineInRange("targetSwitchCooldownSeconds",12,3,60);
        MAX_SWITCHES=b.defineInRange("maxTargetSwitchesPerEncounter",3,0,8);
        AMBUSH_SECONDS=b.defineInRange("ambushWaitSeconds",10,2,30);
        b.pop(); b.push("psychological");
        PSYCHOLOGICAL_ENABLED=b.define("enabled",true);
        SILHOUETTES=b.define("silhouettes",true);
        JUMPSCARES=b.define("jumpscares",true);
        CUE_COOLDOWN=b.defineInRange("ambientCooldownSeconds",25,10,300);
        PULSE_SECONDS=b.defineInRange("chasePulseSeconds",4,2,15);
        MAX_STINGS=b.defineInRange("maxJumpscaresPerPlayerPerNight",1,0,5);
        STING_COOLDOWN=b.defineInRange("jumpscareCooldownSeconds",120,30,600);
        SILHOUETTE_CHANCE=b.defineInRange("silhouetteChance",0.35,0.0,1.0);
        STING_DISTANCE=b.defineInRange("jumpscareDistance",8.0,3.0,12.0);
        b.pop(); b.push("resistance");
        RESISTANCE_ENABLED=b.define("enabled",true);
        LIGHT_RATE=b.defineInRange("lightPressurePerSecond",14.0,0.0,60.0);
        FIRE_RATE=b.defineInRange("firePressurePerSecond",18.0,0.0,60.0);
        RESISTANCE_DECAY=b.defineInRange("decayPerSecond",8.0,0.0,60.0);
        TEAM_MULTIPLIER=b.defineInRange("teamMultiplier",1.6,1.0,3.0);
        LIGHT_SLOW=b.defineInRange("maxLightSlowdown",.50,0.0,.75);
        INTERRUPT_PRESSURE=b.defineInRange("interruptAttackAtPressure",35.0,0.0,100.0);
        LIT_DAMAGE_MULTIPLIER=b.defineInRange("litDamageMultiplier",.35,0.0,1.0);
        UNLIT_DAMAGE_MULTIPLIER=b.defineInRange("unlitDamageMultiplier",.10,0.0,1.0);
        BANISH_COOLDOWN=b.defineInRange("banishCooldownSeconds",240,15,1800);
        b.pop(); b.push("flashierBridge");
        FLASHIER_ENABLED=b.comment("Use native Flashier server state and optical profiles, or a registered server beam provider. No manual NBT paths.").define("enabled",true);
        b.pop(); SPEC = b.build();
    }
    private HorrorConfig() {}
}
