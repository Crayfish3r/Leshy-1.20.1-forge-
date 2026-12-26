package com.makar.leshy.horror;
import java.util.Random;

/** No client-side randomness decides whether a player is targeted. */
public final class CuePolicy {
    private CuePolicy() {}
    public static CueKind atmosphere(Random random, double pressure, double silhouetteChance) {
        double p = Math.max(0, Math.min(1, pressure/100));
        if (random.nextDouble() < silhouetteChance*(0.25+0.75*p)) return CueKind.SILHOUETTE;
        double roll = random.nextDouble();
        if (roll < 0.30) return CueKind.FOOTSTEPS;
        if (roll < 0.50) return CueKind.KNOCK;
        if (roll < 0.70) return CueKind.WHISPER;
        if (roll < 0.90 || p < 0.5) return CueKind.BREATH;
        return CueKind.HEARTBEAT;
    }
}
