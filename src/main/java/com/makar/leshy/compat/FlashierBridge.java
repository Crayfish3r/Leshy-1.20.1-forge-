package com.makar.leshy.compat;

import com.makar.leshy.Leshy;
import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.resistance.ServerBeamApi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Method;
import java.util.UUID;

/** Optional, read-only bridge to the supplied Flashier Atmosphere 0.2.0-alpha
 * and Flashier Flashlights 1.2.0. Only public, non-Minecraft-named methods are
 * resolved reflectively, so the same adapter works with reobfuscated mod jars.
 * No file I/O, client state, battery consumption or manual NBT paths. */
public final class FlashierBridge {
    private static final String ORIGINAL = "com.keerdm.flashlightmod.";
    private static final String ADDON = "dev.flashier.atmosphere.";
    private NativeApi api;
    private String bindingStatus = "not bound";
    private boolean warned;

    private record Reading(ServerBeamApi.Beam beam, String reason) {}
    private record NativeApi(Method held, Method type, Method serverProfile,
                             Method range, Method angle, Method brightness,
                             Method playerOn, Method hand, Method itemOn,
                             Method battery, Method energy,
                             ForgeConfigSpec.BooleanValue requireBattery) {
        static NativeApi bind() throws ReflectiveOperationException {
            var itemProfile = Class.forName(ADDON + "ItemProfile");
            var profileType = Class.forName(ADDON + "FlashlightType");
            var profiles = Class.forName(ADDON + "ProfileRegistry");
            var optics = Class.forName(ADDON + "BeamProfile");
            var toggle = Class.forName(ORIGINAL + "event.FlashlightToggleHandler");
            var item = Class.forName(ORIGINAL + "item.FlashlightItem");
            var batteryItem = Class.forName(ORIGINAL + "item.BatteryItem");
            var config = Class.forName(ORIGINAL + "config.FlashlightConfig");
            return new NativeApi(itemProfile.getMethod("held", Player.class),
                    itemProfile.getMethod("type", ItemStack.class),
                    profiles.getMethod("server", profileType),
                    optics.getMethod("range"), optics.getMethod("beamSpread"),
                    optics.getMethod("brightnessMultiplier"),
                    toggle.getMethod("isFlashlightOn", UUID.class),
                    toggle.getMethod("getFlashlightHand", UUID.class),
                    item.getMethod("isFlashlightOn", ItemStack.class),
                    item.getMethod("getBatteryInSlot", ItemStack.class),
                    batteryItem.getMethod("getEnergyStored", ItemStack.class),
                    (ForgeConfigSpec.BooleanValue) config.getField("REQUIRE_BATTERY_TO_FUNCTION").get(null));
        }
        Reading read(ServerPlayer p) throws ReflectiveOperationException {
            ItemStack stack = (ItemStack) held.invoke(null, p);
            if (stack == null || stack.isEmpty()) return new Reading(null, "no held flashlight");
            String id = String.valueOf(ForgeRegistries.ITEMS.getKey(stack.getItem()));
            if (!(Boolean) playerOn.invoke(null, p.getUUID())) return new Reading(null, id + "; player light off");
            InteractionHand active = (InteractionHand) hand.invoke(null, p.getUUID());
            // Atmosphere chooses the main-hand flashlight first, even with two held.
            // Reject an inconsistent hand instead of borrowing the optics/charge of another item.
            if (active == null || p.getItemInHand(active) != stack)
                return new Reading(null, id + "; active hand mismatch (toggle selected flashlight)");
            // Original isFlashlightOn calls getOrCreateTag. Avoid even that mutation on untagged stacks.
            if (stack.getTag() == null || !(Boolean) itemOn.invoke(null, stack))
                return new Reading(null, id + "; item light off");
            String power;
            if (requireBattery.get()) {
                ItemStack cell = (ItemStack) battery.invoke(null, stack);
                if (cell == null || cell.isEmpty()) return new Reading(null, id + "; battery missing");
                int charge = (Integer) energy.invoke(null, cell);
                if (charge <= 0) return new Reading(null, id + "; battery empty/invalid");
                power = charge + " FE";
            } else {
                power = "battery not required by Flashier";
            }
            // Read the live server snapshot, not the JSON or the client's profile.
            Object profile = serverProfile.invoke(null, type.invoke(null, stack));
            if (profile == null) return new Reading(null, id + "; server profile missing");
            var beam = new ServerBeamApi.Beam(((Number) range.invoke(profile)).doubleValue(),
                    ((Number) angle.invoke(profile)).doubleValue(), ((Number) brightness.invoke(profile)).doubleValue());
            return new Reading(beam, id + "; " + active + "; " + power);
        }
    }

    public FlashierBridge() { reload(); }

    /** Rebind the optional adapter. Profiles are already live; /flashlight reload owns their reload. */
    public String reload() {
        api = null;
        warned = false;
        if (!ModList.get().isLoaded("flashieratmosphere") || !ModList.get().isLoaded("flashlightmod")) {
            bindingStatus = "Flashier Atmosphere or Flashier Flashlights absent";
            return status();
        }
        try {
            api = NativeApi.bind();
            bindingStatus = "native Flashier server API bound";
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            bindingStatus = "Flashier API incompatible: " + ex.getClass().getSimpleName();
            warn(ex);
        }
        return status();
    }
    private void warn(Throwable ex) {
        if (!warned) { warned = true; Leshy.LOG.warn("LESHY flashlight adapter failed closed", ex); }
    }
    public String status() {
        if (!HorrorConfig.FLASHIER_ENABLED.get()) return "flashlight bridge disabled";
        if (ServerBeamApi.registered()) return "registered server beam provider";
        return bindingStatus + (warned && api != null ? "; see server log for adapter error" : "");
    }
    private Reading read(ServerPlayer p) {
        if (!HorrorConfig.FLASHIER_ENABLED.get()) return new Reading(null, "bridge disabled");
        if (p == null || !p.serverLevel().getServer().isSameThread()) return new Reading(null, "not on server thread");
        try {
            if (ServerBeamApi.registered()) {
                var beam = ServerBeamApi.read(p);
                return new Reading(beam, beam == null ? "provider reports no light" : "registered provider");
            }
            if (api == null) return new Reading(null, bindingStatus);
            return api.read(p);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            warn(ex);
            return new Reading(null, "adapter error: " + ex.getClass().getSimpleName());
        }
    }
    public ServerBeamApi.Beam beam(ServerPlayer p) { return read(p).beam(); }
    public String inspect(ServerPlayer p) {
        Reading reading = read(p);
        return status() + " | " + reading.reason() + " | effective beam=" + reading.beam();
    }
}
