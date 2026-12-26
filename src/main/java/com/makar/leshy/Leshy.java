package com.makar.leshy;

import com.makar.leshy.command.HorrorCommands;
import com.makar.leshy.config.HorrorConfig;
import com.makar.leshy.director.HorrorDirector;
import com.makar.leshy.entity.StalkerRegistry;
import com.makar.leshy.entity.StalkerEntity;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.VanillaGameEvent;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

@Mod(Leshy.MOD_ID)
public final class Leshy {
    public static final String MOD_ID = "leshy";
    public static final Logger LOG = LogUtils.getLogger();
    private static volatile HorrorDirector director;
    public Leshy() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, HorrorConfig.SPEC, "leshy-server.toml");
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, com.makar.leshy.config.ClientHorrorConfig.SPEC, "leshy-client.toml");
        com.makar.leshy.network.HorrorNetwork.register();
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        StalkerRegistry.TYPES.register(bus);
        bus.addListener(this::attributes);
        MinecraftForge.EVENT_BUS.register(this);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void projectile(EntityJoinLevelEvent event) { com.makar.leshy.compat.TaczBridge.projectile(event); }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void environmentNoise(VanillaGameEvent event) {
        if (!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)
                || !(event.getCause() instanceof ServerPlayer player)) return;
        var d=director(level.getServer());
        if(d==null) return;
        var type=event.getVanillaEvent();
        if(type==GameEvent.BLOCK_OPEN || type==GameEvent.BLOCK_CLOSE)
            d.queueEnvironmentNoise(player,event.getEventPosition(),4,HorrorConfig.HEARING_RANGE.get()*.35,"door");
        else if(type==GameEvent.BLOCK_DESTROY)
            d.queueEnvironmentNoise(player,event.getEventPosition(),7,HorrorConfig.HEARING_RANGE.get()*.60,"block break");
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void closeAttack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (!(event.getEntity() instanceof StalkerEntity mob) || !(mob.level() instanceof net.minecraft.server.level.ServerLevel level)) return;
        var d=director(level.getServer());if(d!=null) d.provoke(mob,event.getSource(),event.getAmount());
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void resistanceDamage(LivingDamageEvent event) {
        if (!(event.getEntity() instanceof StalkerEntity mob) || !(mob.level() instanceof net.minecraft.server.level.ServerLevel level)) return;
        var d=director(level.getServer());
        if (d!=null) event.setAmount(d.resistanceDamage(mob,event.getSource(),event.getAmount()));
    }
    private void attributes(EntityAttributeCreationEvent event) {
        event.put(StalkerRegistry.LESHY.get(), StalkerEntity.attributes().build());
    }
    @SubscribeEvent public void join(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof StalkerEntity mob)) return;
        var d = director(event.getLevel().getServer());
        if (d == null || !d.ownsStalker(mob)) event.setCanceled(true);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST) public void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            var d = director(p.serverLevel().getServer());
            if (d != null) d.queueDeath(p);
        }
    }
    public static HorrorDirector director(MinecraftServer server) {
        var d = director;
        return d != null && d.owns(server) ? d : null;
    }
    /** Integration entry point, accepts only authoritative server-thread reports. */
    public static void reportNoise(ServerPlayer player, double strength) {
        var d = director(player.serverLevel().getServer());
        if (d != null) d.reportNoise(player, strength);
    }
    @SubscribeEvent public void start(ServerStartedEvent e) { director = new HorrorDirector(e.getServer()); }
    @SubscribeEvent public void stop(ServerStoppingEvent e) {
        var d = director(e.getServer());
        if (d != null) { d.close(); director = null; }
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        var d = director(e.getServer());
        if (d != null) d.tick();
    }
    private void reset(PlayerEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        var d = director(p.serverLevel().getServer());
        if (d != null) d.resetPresence(p);
    }
    @SubscribeEvent public void login(PlayerEvent.PlayerLoggedInEvent e) { reset(e); }
    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent e) { reset(e); }
    @SubscribeEvent public void respawn(PlayerEvent.PlayerRespawnEvent e) { reset(e); }
    @SubscribeEvent public void dimension(PlayerEvent.PlayerChangedDimensionEvent e) { reset(e); }
    @SubscribeEvent public void commands(RegisterCommandsEvent e) { HorrorCommands.register(e.getDispatcher()); }
}
