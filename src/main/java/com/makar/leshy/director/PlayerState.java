package com.makar.leshy.director;

public final class PlayerState {
    double fear, pressure, noise, exposure, darkness;
    double tension, fatigue;
    int companions, personalPlans, storyCues;
    long graceUntil, cooldownUntil;
    boolean active;
    String zone = "UNKNOWN";
    public PlayerState(long now, int graceSeconds) { resetPresence(now, graceSeconds); }
    void resetPresence(long now, int graceSeconds) {
        active = false; fear = pressure = noise = exposure = darkness = 0;
        tension = 0;
        companions = 0; zone = "UNKNOWN";
        graceUntil = now + graceSeconds * 20L;
        // Personal plan counts and cooldown intentionally survive reconnect/death within this night.
    }
    void sample(double dark, int nearby, boolean sprinting, double zoneFactor, NightPhase phase, DirectorPolicy.Mood mood) {
        active = true; darkness = dark; companions = nearby;
        exposure = DirectorPolicy.approach(exposure, dark >= 0.5 ? 100 : 0, 100.0 / 90, 3.0);
        noise = DirectorPolicy.clamp(noise - 7 + (sprinting ? 12 : 0));
        double target = DirectorPolicy.danger(dark, nearby, noise, exposure, zoneFactor);
        fear = DirectorPolicy.approach(fear, target, 1.5, 3);
        pressure = DirectorPolicy.clamp(fear * phase.intensity * mood.multiplier);
    }
    void sheltered() {
        active = false; darkness = 0; companions = 0;
        fear = Math.max(0, fear - 8); pressure = 0;
        tension = Math.max(0,tension-6); fatigue=NightmarePolicy.fatigue(fatigue,false);
        exposure = Math.max(0, exposure - 8); noise = Math.max(0, noise - 15);
    }
}
