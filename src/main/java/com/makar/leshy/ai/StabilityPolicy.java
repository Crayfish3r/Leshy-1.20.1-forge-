package com.makar.leshy.ai;

/** Bounded movement and route-reuse rules, independent of world/API classes. */
public final class StabilityPolicy {
    private StabilityPolicy() {}
    /** Zero means reject a nonfinite or unreasonably large displacement. */
    public static int movementSamples(double dx,double dy,double dz) {
        double squared=dx*dx+dy*dy+dz*dz;
        if(!Double.isFinite(squared) || squared>144) return 0;
        return Math.max(1,(int)Math.ceil(Math.sqrt(squared)*2));
    }
    public static boolean reuseRoute(double goalDistanceSquared,long sinceProgress) {
        return Double.isFinite(goalDistanceSquared) && goalDistanceSquared>=0 && goalDistanceSquared<=2
                && sinceProgress>=0 && sinceProgress<35;
    }
    /** Hard cap on collision samples for the complete obstacle-candidate search. */
    public static final int TRAVERSAL_PROBES=384;
    public static int segmentSamples(double length) {
        if(!Double.isFinite(length) || length<0 || length>1.2) return 0;
        return Math.max(1,(int)Math.ceil(length/.12));
    }
}
