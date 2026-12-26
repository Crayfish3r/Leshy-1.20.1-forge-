package com.makar.leshy.resistance;

import net.minecraft.server.level.ServerPlayer;
import java.util.Objects;
import java.util.function.Function;

/** Optional server-only adapter contract for a flashlight mod. No packet or client input.
 * Register once during mod initialization. Return null unless the held light really emits.
 * Range and angle must come from the authoritative active profile. */
public final class ServerBeamApi {
    public record Beam(double range, double halfAngle, double brightness) {
        public Beam {
            if (!Double.isFinite(range) || range < 1 || range > 64 || !Double.isFinite(halfAngle)
                    || halfAngle < 5 || halfAngle > 70 || !Double.isFinite(brightness)
                    || brightness <= 0 || brightness > 8) throw new IllegalArgumentException("Invalid server beam");
        }
    }
    private static volatile Function<ServerPlayer, Beam> provider;
    private ServerBeamApi() {}
    public static synchronized void register(Function<ServerPlayer, Beam> source) {
        Objects.requireNonNull(source);
        if (provider != null) throw new IllegalStateException("A LESHY beam provider is already registered");
        provider = source;
    }
    public static boolean registered() { return provider != null; }
    public static Beam read(ServerPlayer player) {
        var source = provider;
        return source == null ? null : source.apply(player);
    }
}
