package com.makar.leshy.horror;

/** Pure bounded psychological intensity; never changes the player's controls or combat stats. */
public final class ParanoiaPolicy {
    private ParanoiaPolicy() {}
    private static double unit(double n) { return Double.isFinite(n)?Math.max(0,Math.min(1,n)):0; }
    public static double dread(double previous,long elapsedTicks,double pressure) {
        double decay=Math.max(0,elapsedTicks)/1200.0*.25;
        return unit(Math.max(0,unit(previous)-decay)+.10+.18*unit(pressure/100));
    }
    public static double probability(double configured,double dread) {
        return unit(configured)*(.65+.35*unit(dread));
    }
    public static float strength(double dread) { return (float)(.45+.40*unit(dread)); }
    public static float beamFactor(long tick,float strength) {
        double wave=.5+.5*Math.sin(tick*.57+Math.sin(tick*.19)*1.8);
        return (float)(1-.62*unit(strength)*wave*wave);
    }
}
