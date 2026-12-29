package com.makar.leshy.ai;

import java.util.Random;

/** Pure, tick-based 0.6 pursuit limits. Exact distance is only an escape cutoff. */
public final class PursuitPolicy {
    private PursuitPolicy() {}
    public static boolean escaped(double distanceSquared, int maxBlocks) {
        return !Double.isFinite(distanceSquared) || distanceSquared>(double)maxBlocks*maxBlocks;
    }
    public static boolean lossExpired(boolean visible,long lostSince,long now,int seconds) {
        return !visible && lostSince>=0 && now-lostSince>=20L*seconds;
    }
    public static boolean totalExpired(long firstChase,long now,int chaseSeconds,int searchSeconds) {
        return firstChase>=0 && now-firstChase>=20L*(chaseSeconds+searchSeconds+30L);
    }
    public static boolean retainClue(long clueTick,long now,int searchSeconds) {
        return now>=clueTick && now-clueTick<=20L*(searchSeconds+8L);
    }
    public static double searchRadius(int step) {
        return step<=0?0:2+Math.floorMod(step-1,8)*2;
    }
    public static int roarDelay(Random random) {return 280+random.nextInt(161);}
}
