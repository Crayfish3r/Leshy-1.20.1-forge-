package com.makar.leshy.resistance;

/** Pure, encounter-local rules. Inputs are server observations per fixed sample. */
public final class ResistanceMeter {
    private double pressure;
    public double pressure() { return pressure; }
    public void clear() { pressure = 0; }
    public void advance(double seconds, double light, double fire, boolean coordinated,
                        double lightRate, double fireRate, double decayRate, double teamMultiplier) {
        double dt = clamp(seconds, 0, 1);
        double beam = clamp(light, 0, 1.75);
        double gun = clamp(fire, 0, 2);
        double gain = beam * clamp(lightRate, 0, 100) + gun * clamp(fireRate, 0, 100) * (beam > 0 ? 1 : .55);
        if (coordinated && beam > 0) gain *= clamp(teamMultiplier, 1, 3);
        pressure = clamp(pressure + dt * (gain > 0 ? gain : -clamp(decayRate, 0, 100)), 0, 100);
    }
    public boolean repelled() { return pressure >= 100; }
    private static double clamp(double value, double min, double max) {
        return Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : min;
    }
}
