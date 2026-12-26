package com.makar.leshy.resistance;

/** Normalized central cone; no light behind the emitter, beyond range or outside angle. */
public final class BeamGeometry {
    private BeamGeometry() {}
    public static double strength(double distance, double dot, double range, double halfAngle, double brightness) {
        if (!Double.isFinite(distance) || !Double.isFinite(dot) || !Double.isFinite(range)
                || !Double.isFinite(halfAngle) || !Double.isFinite(brightness)
                || distance < 0 || range < 1 || range > 64 || distance >= range
                || halfAngle < 5 || halfAngle > 70 || brightness <= 0 || brightness > 8) return 0;
        double edge = Math.cos(Math.toRadians(halfAngle));
        if (dot <= edge) return 0;
        double angular = Math.min(1, (dot-edge)/(1-edge));
        double falloff = 1 - .75 * distance/range;
        return Math.min(1.5, (brightness/2) * angular * falloff);
    }
}
