package com.makar.leshy.compat;

import com.makar.leshy.Leshy;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

/** TaCZ 1.20.1 uses tacz:bullet (Projectile) and four registered bullet damage types.
 * No compile dependency, reflection or client claims. Multiple pellets in one server tick coalesce. */
public final class TaczBridge {
    private TaczBridge() {}
    public static String status() { return ModList.get().isLoaded("tacz") ? "TaCZ projectile noise + bullet damage" : "TaCZ absent"; }
    public static boolean bullet(DamageSource source) {
        return source.typeHolder().unwrapKey().map(k -> {
            var id = k.location();
            return id.getNamespace().equals("tacz") && switch(id.getPath()) {
                case "bullet", "bullet_ignore_armor", "bullet_void", "bullet_void_ignore_armor" -> true;
                default -> false;
            };
        }).orElse(false);
    }
    public static void projectile(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || !(event.getEntity() instanceof Projectile bullet)) return;
        var key=ForgeRegistries.ENTITY_TYPES.getKey(bullet.getType());
        if (key==null || !key.getNamespace().equals("tacz") || !key.getPath().equals("bullet")) return;
        if (!(bullet.getOwner() instanceof ServerPlayer p)) return;
        var d=Leshy.director(level.getServer());
        if (d!=null) d.queueGunNoise(p);
    }
}
