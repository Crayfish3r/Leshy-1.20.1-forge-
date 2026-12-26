package com.makar.leshy.director;

/** Utopia clock: 0 = 06:00, 12000 = 18:00. Never advances the world clock. */
public enum NightPhase {
    DAY(0), AWAKENING(0.35), WATCHING(0.65), HUNT(1.0), LAST_HOURS(0.8);
    public final double intensity;
    NightPhase(double intensity) { this.intensity = intensity; }
    public static NightPhase at(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        if (t < 12000) return DAY;
        if (t < 15000) return AWAKENING;
        if (t < 18000) return WATCHING;
        if (t < 21000) return HUNT;
        return LAST_HOURS;
    }
    public boolean permitsHunt() { return this == HUNT || this == LAST_HOURS; }
}
