package com.makar.leshy.director;

import java.util.Random;

/** Pure Java rules; no world access or client state. Scores range from 0 to 100. */
public final class DirectorPolicy {
    public enum Mood {
        QUIET(0.55), NORMAL(1.0), SEVERE(1.30);
        public final double multiplier;
        Mood(double multiplier) { this.multiplier = multiplier; }
    }
    public enum Kind { ATMOSPHERE, STALK, HUNT }
    public static Mood mood(Random random, double quiet, double severe) {
        // If sum > 1, normalize instead of making one mood unreachable by accident.
        double scale = Math.max(1.0, quiet + severe);
        double roll = random.nextDouble();
        return roll < quiet / scale ? Mood.QUIET : roll < (quiet + severe) / scale ? Mood.SEVERE : Mood.NORMAL;
    }
    public static double clamp(double value) { return Math.max(0, Math.min(100, value)); }
    public static double approach(double current, double target, double rise, double fall) {
        return clamp(current + Math.max(-fall, Math.min(rise, target - current)));
    }
    public static double danger(double darkness, int companions, double noise, double exposure, double zone) {
        double isolation = 1.0 / (1.0 + 1.5 * Math.max(0, companions));
        return clamp((30 * darkness + 32 * isolation + 18 * noise / 100 + 20 * exposure / 100) * zone);
    }
    public static double weight(double pressure, int personalPlans) {
        return (5 + pressure * pressure / 100) / (1 + personalPlans * 1.5);
    }
    public static Kind choose(Random random, NightPhase phase, Mood mood, double pressure, double threshold, boolean huntBudget) {
        if (phase.permitsHunt() && mood != Mood.QUIET && huntBudget && pressure >= threshold
                && random.nextDouble() < (mood == Mood.SEVERE ? 0.55 : 0.30)) return Kind.HUNT;
        if (phase != NightPhase.AWAKENING && pressure >= 30 && random.nextDouble() < 0.45) return Kind.STALK;
        return Kind.ATMOSPHERE;
    }
    private DirectorPolicy() {}
}
