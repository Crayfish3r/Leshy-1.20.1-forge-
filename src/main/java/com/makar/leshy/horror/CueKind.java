package com.makar.leshy.horror;

/** Wire IDs 6 and 20 are reserved for the removed screen scare and chase pulse. */
public enum CueKind {
    CLEAR(0,0), FOOTSTEPS(1,70), KNOCK(2,50), WHISPER(3,80), SILHOUETTE(4,70),
    HEARTBEAT(5,45), BREATH(7,70),
    CREATURE_MANIFEST(8,50), CREATURE_HUNT(9,40), CREATURE_STRIKE(10,16),
    CREATURE_RETREAT(11,45), CREATURE_STEP(12,12), DOUBLE(13,100), ECHO(14,50),
    SILENCE(15,160), MIRROR(16,160), ALLY(17,65), FLICKER(18,70), PERIPHERAL(19,24),
    CREATURE_BREATH(21,34), CREATURE_CRAWL(22,16), CREATURE_CLIMB(23,16);
    public final int id, duration;
    CueKind(int id, int duration) { this.id=id; this.duration=duration; }
    public boolean paranoia() { return id>=15 && id<=19; }
    public boolean creature() {
        return switch(this) {
            case CREATURE_MANIFEST, CREATURE_HUNT, CREATURE_STRIKE, CREATURE_RETREAT,
                    CREATURE_STEP, CREATURE_BREATH, CREATURE_CRAWL, CREATURE_CLIMB -> true;
            default -> false;
        };
    }
    public static CueKind byId(int id) {
        for (var kind : values()) if (kind.id==id) return kind;
        throw new IllegalArgumentException("Unknown horror cue: "+id);
    }
}
