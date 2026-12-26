package com.makar.leshy.client;

import com.makar.leshy.Leshy;
import com.makar.leshy.config.ClientHorrorConfig;
import com.makar.leshy.horror.CueKind;
import com.makar.leshy.network.HorrorPacket;
import com.mojang.math.Axis;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayDeque;
import java.util.Locale;

/** Physical client only. No fake entities, world changes, movement, camera shake or global mixer changes. */
@Mod.EventBusSubscriber(modid=Leshy.MOD_ID,value=Dist.CLIENT)
public final class HorrorClient {
    private static final ResourceLocation SHADOW=new ResourceLocation(Leshy.MOD_ID,"textures/entity/shadow.png");
    private static final ResourceLocation FACE=new ResourceLocation(Leshy.MOD_ID,"textures/gui/sting.png");
    private static ClientLevel level;
    private static LocalPlayer player;
    private static long tick;
    private static Vec3 apparition;
    private static long apparitionUntil, pressureUntil, stingUntil;
    private static int focusTicks;
    private static float pressureStrength, stingStrength;
    private static float apparitionYaw;
    private static LeshyModel model;
    private static final ArrayDeque<Playing> sounds=new ArrayDeque<>();
    private record Playing(SimpleSoundInstance sound,CueKind kind,long until) {}
    private HorrorClient() {}
    private static boolean ready(Minecraft mc) {
        return mc.level!=null && mc.player!=null && mc.player.isAlive() && !mc.player.isSpectator() && !mc.player.isCreative();
    }
    private static void sync(Minecraft mc) {
        if(level!=mc.level || player!=mc.player || !ready(mc)) {
            clear(); level=mc.level; player=mc.player;
        }
    }
    public static void receive(HorrorPacket packet) {
        Minecraft mc=Minecraft.getInstance();sync(mc);
        if(packet.kind()==CueKind.CLEAR) { clear();return; }
        if(!ready(mc) || !mc.level.dimension().location().equals(packet.dimension())) return;
        Vec3 point=new Vec3(packet.x(),packet.y(),packet.z());
        if(mc.player.distanceToSqr(point)>64*64) return;
        var kind=packet.kind();
        if(kind==CueKind.STING && !ClientHorrorConfig.JUMPSCARE.get()) return;
        if(kind==CueKind.SILHOUETTE && ClientHorrorConfig.APPARITIONS.get()
                && mc.level.hasChunkAt(BlockPos.containing(point))) {
            apparition=point; apparitionUntil=tick+kind.duration;focusTicks=0;
            Vec3 delta=mc.player.position().subtract(point);
            apparitionYaw=(float)Math.toDegrees(Math.atan2(-delta.x,-delta.z));
            model=new LeshyModel(mc.getEntityModels().bakeLayer(StalkerRenderer.LAYER));
        }
        if(kind==CueKind.HEARTBEAT || kind==CueKind.STING || kind==CueKind.BREATH) {
            pressureUntil=tick+kind.duration; pressureStrength=packet.strength();
        }
        if(kind==CueKind.STING) { apparition=null;model=null;stingUntil=tick+kind.duration;stingStrength=packet.strength(); }
        if(ClientHorrorConfig.AUDIO.get() && ClientHorrorConfig.VOLUME.get()>0) {
            boolean relative=kind==CueKind.HEARTBEAT;
            String name=kind==CueKind.SILHOUETTE?"breath":kind.name().toLowerCase(Locale.ROOT);
            float gain=(float)(ClientHorrorConfig.VOLUME.get()*(0.30+0.65*packet.strength()));
            var sound=new SimpleSoundInstance(new ResourceLocation(Leshy.MOD_ID,name),SoundSource.AMBIENT,gain,1F,
                    RandomSource.create(),false,0,relative?SoundInstance.Attenuation.NONE:SoundInstance.Attenuation.LINEAR,
                    relative?0:point.x,relative?0:point.y,relative?0:point.z,relative);
            while(sounds.size()>=4) mc.getSoundManager().stop(sounds.removeFirst().sound());
            sounds.addLast(new Playing(sound,kind,tick+kind.duration));mc.getSoundManager().play(sound);
        }
    }
    private static void clear() {
        Minecraft mc=Minecraft.getInstance();
        for(var s:sounds) mc.getSoundManager().stop(s.sound());
        sounds.clear();apparition=null;model=null;apparitionUntil=pressureUntil=stingUntil=0;
        pressureStrength=stingStrength=0;
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear();level=null;player=null; }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if(event.phase!=TickEvent.Phase.END) return;
        Minecraft mc=Minecraft.getInstance();sync(mc);
        if(!ready(mc) || mc.isPaused()) return;
        tick++;
        if(apparition!=null && (tick>=apparitionUntil || !ClientHorrorConfig.APPARITIONS.get()
                || !mc.level.hasChunkAt(BlockPos.containing(apparition)) || mc.player.distanceToSqr(apparition)<5*5
                || mc.player.distanceToSqr(apparition)>36*36)) { apparition=null;model=null; }
        if(apparition!=null) {
            Vec3 delta=apparition.add(0,1.5,0).subtract(mc.player.getEyePosition());
            if(mc.player.getLookAngle().dot(delta.normalize())>0.985) focusTicks++; else focusTicks=0;
            if(focusTicks>=10) { apparition=null;model=null; }
        }
        if(!ClientHorrorConfig.JUMPSCARE.get()) stingUntil=0;
        for(var it=sounds.iterator();it.hasNext();) {
            var s=it.next();
            if(tick>=s.until() || !ClientHorrorConfig.AUDIO.get() || ClientHorrorConfig.VOLUME.get()==0
                    || (s.kind()==CueKind.STING && !ClientHorrorConfig.JUMPSCARE.get())) { mc.getSoundManager().stop(s.sound());it.remove(); }
        }
    }
    @SubscribeEvent public static void renderWorld(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES || apparition==null || model==null
                || !ClientHorrorConfig.APPARITIONS.get() || tick>=apparitionUntil) return;
        Minecraft mc=Minecraft.getInstance();if(mc.level!=level || mc.player!=player || !ready(mc)) return;
        Vec3 offset=apparition.subtract(event.getCamera().getPosition());
        var pose=event.getPoseStack();var buffers=mc.renderBuffers().bufferSource();var type=RenderType.entityCutoutNoCull(SHADOW);
        pose.pushPose();
        try {
            pose.translate(offset.x,offset.y,offset.z);pose.mulPose(Axis.YP.rotationDegrees(apparitionYaw));
            pose.scale(-1F,-1F,1F);pose.translate(0,-1.501,0);
            model.apparition(tick);
            model.renderToBuffer(pose,buffers.getBuffer(type),0xF000F0,OverlayTexture.NO_OVERLAY,1,1,1,1);
            buffers.endBatch(type);
        } finally { pose.popPose(); }
    }
    @SubscribeEvent public static void renderGui(RenderGuiEvent.Post event) {
        Minecraft mc=Minecraft.getInstance();if(mc.level!=level || mc.player!=player || !ready(mc) || mc.screen!=null) return;
        int w=event.getWindow().getGuiScaledWidth(),h=event.getWindow().getGuiScaledHeight();
        float visual=ClientHorrorConfig.VISUAL_STRENGTH.get().floatValue();
        var g=event.getGuiGraphics();
        if(ClientHorrorConfig.VIGNETTE.get() && tick<pressureUntil) {
            float fade=Math.min(1F,Math.max(0F,(pressureUntil-tick-event.getPartialTick())/12F));
            int a=(int)(110*visual*pressureStrength*fade);int color=a<<24;
            int band=Math.max(1,h/5),side=Math.max(1,w/10);
            g.fillGradient(0,0,w,band,color,0);g.fillGradient(0,h-band,w,h,0,color);
            // Horizontal gradient using narrow alpha strips; no GL state or full-screen flash.
            for(int i=0;i<8;i++){int c=((int)(a*(8-i)/8.0))<<24;int x0=side*i/8,x1=side*(i+1)/8;
                g.fill(x0,band,x1,h-band,c);g.fill(w-x1,band,w-x0,h-band,c);}
        }
        if(ClientHorrorConfig.JUMPSCARE.get() && tick<stingUntil && visual>0) {
            float fade=Math.min(1F,Math.max(0F,(stingUntil-tick-event.getPartialTick())/8F));
            float alpha=visual*stingStrength*fade;int size=Math.max(1,(int)(Math.min(w,h)*0.82));
            RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc();
            g.setColor(1,1,1,alpha);
            try {g.blit(FACE,(w-size)/2,(h-size)/2,size,size,0F,0F,128,128,128,128);}
            finally {g.setColor(1,1,1,1);RenderSystem.disableBlend();}
        }
    }
}
