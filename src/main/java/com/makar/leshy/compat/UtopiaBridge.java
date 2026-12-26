package com.makar.leshy.compat;

import com.makar.leshy.Leshy;
import com.makar.leshy.config.HorrorConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;
import java.lang.reflect.Method;

/** Only calls public Utopia methods. No compile dependency, mixin or private journal access. */
public final class UtopiaBridge {
    public record Access(String zone, double risk) { public boolean eligible() { return risk > 0; } }
    public static final Access DENIED = new Access("UNKNOWN", 0);
    private final boolean present = ModList.get().isLoaded("utopia");
    private Method city, inside, area, ready, canStart;
    private boolean failed;
    public UtopiaBridge() {
        if (!present) return;
        try {
            var boundary = Class.forName("com.makar.utopia.boundary.CityBoundaries");
            city = boundary.getMethod("isLesetsk", ServerLevel.class);
            inside = boundary.getMethod("inLesetsk", ServerPlayer.class);
            area = boundary.getMethod("contractArea", ServerLevel.class, double.class, double.class);
            ready = Class.forName("com.makar.utopia.shop.PersistenceRuntime").getMethod("sessionReady", ServerPlayer.class);
            canStart = Class.forName("com.makar.utopia.shop.NewPlayerExperience").getMethod("canStart", ServerPlayer.class);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) { fail(e); }
    }
    private void fail(Throwable e) {
        if (!failed) Leshy.LOG.error("Utopia integration failed. LESHY will fail closed for this server session.", e);
        failed = true;
    }
    public String mode() {
        if (failed) return "UTOPIA_ERROR";
        if (present) return "UTOPIA";
        return HorrorConfig.STANDALONE.get() ? "STANDALONE" : "UTOPIA_MISSING";
    }
    public boolean supports(ServerLevel level) {
        if (failed) return false;
        if (!present) return HorrorConfig.STANDALONE.get() && level.dimension().equals(Level.OVERWORLD);
        try { return (boolean) city.invoke(null, level); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException e) { fail(e); return false; }
    }
    /** Spatial policy is also applied to spawn, navigation and the entity's actual position. */
    public boolean permitsPosition(ServerLevel level, double x, double z) {
        if (!supports(level)) return false;
        if (!present) return true;
        try {
            String zone = (String) area.invoke(null, level, x, z);
            return switch (zone) {
                case "PORT", "TISHINA", "NEUTRAL", "MARKET", "PIER", "FACTORY", "RED" -> true;
                default -> false;
            };
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) { fail(e); return false; }
    }
    public Access access(ServerPlayer p) {
        if (!supports(p.serverLevel())) return DENIED;
        if (!present) return new Access("STANDALONE", 1.0);
        try {
            if (!(boolean) ready.invoke(null, p) || !(boolean) inside.invoke(null, p)) return DENIED;
            String zone = (String) area.invoke(null, p.serverLevel(), p.getX(), p.getZ());
            double risk = switch (zone) {
                case "HILL", "CAMP", "OUTSIDE" -> 0;
                case "PORT" -> 0.8;
                case "TISHINA" -> 1.05;
                case "NEUTRAL", "MARKET" -> 1.0;
                case "PIER", "FACTORY", "RED" -> 1.15;
                default -> 0;
            };
            if (risk > 0 && HorrorConfig.PROTECT_NEWCOMERS.get() && !(boolean) canStart.invoke(null, p))
                return new Access("ONBOARDING", 0);
            return new Access(zone, risk);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) { fail(e); return DENIED; }
    }
}
