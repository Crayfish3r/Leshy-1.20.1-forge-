package com.makar.leshy.event;

import com.makar.leshy.director.DirectorPolicy;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

/** Server-only planning notification. Not a spawn or an attack. Consumers must revalidate
 * eligibility before delayed effects. STALK/HUNT are emitted after successful entity admission. */
public final class HorrorPlanEvent extends Event {
    private final ServerPlayer target;
    private final DirectorPolicy.Kind kind;
    private final long nightId;
    private final double pressure;
    public HorrorPlanEvent(ServerPlayer target, DirectorPolicy.Kind kind, long nightId, double pressure) {
        this.target = target; this.kind = kind; this.nightId = nightId; this.pressure = pressure;
    }
    public ServerPlayer target() { return target; }
    public DirectorPolicy.Kind kind() { return kind; }
    public long nightId() { return nightId; }
    public double pressure() { return pressure; }
}
