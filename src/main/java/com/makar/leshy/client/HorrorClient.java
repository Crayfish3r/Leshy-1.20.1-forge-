package com.makar.leshy.client;

import com.makar.leshy.Leshy;
import com.makar.leshy.config.ClientHorrorConfig;
import com.makar.leshy.horror.CueKind;
import com.makar.leshy.horror.ParanoiaPolicy;
import com.makar.leshy.network.HorrorPacket;
import com.mojang.math.Axis;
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
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.player.AbstractClientPlayer;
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
    private static ClientLevel level;
    private static LocalPlayer player;
    private static long tick;
    private static final ArrayDeque<Illusion> illusions=new ArrayDeque<>();
    private static final class Illusion {
        final Vec3 point; final long until; final float yaw; final CueKind kind;
        final AbstractClientPlayer ally; int focus;
        Illusion(Vec3 point,long until,float yaw,CueKind kind,AbstractClientPlayer ally) { this.point=point;this.until=until;this.yaw=yaw;this.kind=kind;this.ally=ally; }
    }
    private static long silenceUntil, mirrorUntil, flickerUntil, mirrorDue;
    private static float flickerStrength;
    private static Vec3 mirrorLast, mirrorPoint;
    private static double mirrorTravel;
    private static boolean mirrorExtra;
    private static PlayerModel<AbstractClientPlayer> allyModel;
    private static boolean active() { var mc=Minecraft.getInstance(); return ready(mc) && mc.level==level && mc.player==player; }
    public static float flashlightFactor() {
        if(!active() || tick>=flickerUntil || !ClientHorrorConfig.FLICKER.get()) return 1F;
        // Slow, irregular dimming; never black out, never change the server's beam or battery.
        return ParanoiaPolicy.beamFactor(tick,flickerStrength);
    }
    @SubscribeEvent public static void onSound(PlaySoundEvent event) {
        if(!active() || tick>=silenceUntil || !ClientHorrorConfig.SILENCE.get() || !ClientHorrorConfig.AUDIO.get()) return;
        var sound=event.getSound();
        if(sound!=null && (sound.getSource()==SoundSource.AMBIENT || sound.getSource()==SoundSource.WEATHER)
                && !Leshy.MOD_ID.equals(sound.getLocation().getNamespace())) event.setSound(null);
    }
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
        if(mc.level==null || !mc.level.dimension().location().equals(packet.dimension())) return;
        if(packet.kind()==CueKind.CLEAR) { clear();return; }
        if(!ready(mc)) return;
        Vec3 point=new Vec3(packet.x(),packet.y(),packet.z());
        if(mc.player.distanceToSqr(point)>64*64) return;
        var kind=packet.kind();
        if(kind==CueKind.SILENCE) {
            if(ClientHorrorConfig.SILENCE.get() && ClientHorrorConfig.AUDIO.get()) {
                silenceUntil=tick+kind.duration;
                for(var sound:sounds) mc.getSoundManager().stop(sound.sound());
                mc.getSoundManager().stop(null,SoundSource.AMBIENT);mc.getSoundManager().stop(null,SoundSource.WEATHER);
                sounds.clear(); // stopped instances must not occupy the bounded queue
            }
            return;
        }
        if(kind==CueKind.MIRROR) { mirrorUntil=tick+kind.duration;mirrorLast=mc.player.position();mirrorTravel=0;mirrorDue=0;mirrorExtra=false;return; }
        if(kind==CueKind.FLICKER) { flickerUntil=tick+kind.duration;flickerStrength=packet.strength();return; }
        if((kind==CueKind.SILHOUETTE || kind==CueKind.DOUBLE || kind==CueKind.ALLY || kind==CueKind.PERIPHERAL) && ClientHorrorConfig.APPARITIONS.get()
                && mc.level.hasChunkAt(BlockPos.containing(point))) {
            if(kind==CueKind.SILHOUETTE) illusions.clear();
            illusions.removeIf(i->i.point.distanceToSqr(point)<1);
            while(illusions.size()>=3) illusions.removeFirst();
            Vec3 delta=mc.player.position().subtract(point);
            float yaw=(float)Math.toDegrees(Math.atan2(-delta.x,-delta.z));
            AbstractClientPlayer ally=null;
            if(kind==CueKind.ALLY) {
                double best=24*24;
                for(AbstractClientPlayer candidate:mc.level.players()) if(candidate!=mc.player && candidate.isAlive() && !candidate.isSpectator()
                        && candidate.distanceToSqr(mc.player)<best) { ally=candidate;best=candidate.distanceToSqr(mc.player); }
                if(ally==null) return;
                if(allyModel==null) allyModel=new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER),false);
            }
            illusions.addLast(new Illusion(point,tick+kind.duration,yaw,kind,ally));
            if(model==null) model=new LeshyModel(mc.getEntityModels().bakeLayer(StalkerRenderer.LAYER));
        }
        if(kind==CueKind.ALLY || kind==CueKind.PERIPHERAL) return;
        play(mc,kind,point,packet.strength());
    }

    private static void play(Minecraft mc,CueKind kind,Vec3 point,float strength) {
        float volume=ClientHorrorConfig.VOLUME.get().floatValue();
        if(!ClientHorrorConfig.AUDIO.get() || volume<=0) return;
        boolean relative=kind==CueKind.HEARTBEAT;
        String name=switch(kind) {
            case ECHO -> "creature_echo";
            case SILHOUETTE, DOUBLE -> "breath";
            case MIRROR -> "creature_step";
            default -> kind.name().toLowerCase(Locale.ROOT);
        };
        float level=switch(kind) {
            case CREATURE_HUNT -> .80F;
            case CREATURE_MANIFEST -> .66F;
            case CREATURE_STEP, CREATURE_CRAWL, CREATURE_CLIMB -> .60F;
            case CREATURE_BREATH, CREATURE_STRIKE, CREATURE_RETREAT -> .53F;
            case HEARTBEAT, ECHO, MIRROR, SILHOUETTE, DOUBLE -> .40F;
            default -> .52F;
        };
        var random=RandomSource.create();
        float pitch=switch(kind) {
            case CREATURE_STEP, CREATURE_CRAWL, CREATURE_CLIMB -> .96F+.08F*random.nextFloat();
            case MIRROR -> .93F;
            default -> 1F;
        };
        float gain=volume*level*(.58F+.42F*strength);
        var sound=new SimpleSoundInstance(new ResourceLocation(Leshy.MOD_ID,name),SoundSource.AMBIENT,gain,pitch,
                random,false,0,relative?SoundInstance.Attenuation.NONE:SoundInstance.Attenuation.LINEAR,
                relative?0:point.x,relative?0:point.y,relative?0:point.z,relative);
        while(sounds.size()>=6) mc.getSoundManager().stop(sounds.removeFirst().sound());
        int lifetime=kind==CueKind.MIRROR?12:kind.duration;
        sounds.addLast(new Playing(sound,kind,tick+lifetime));
        mc.getSoundManager().play(sound);
    }
    private static void clear() {
        Minecraft mc=Minecraft.getInstance();
        for(var s:sounds) mc.getSoundManager().stop(s.sound());
        sounds.clear();illusions.clear();model=null;
        flickerStrength=0; silenceUntil=mirrorUntil=flickerUntil=mirrorDue=0;mirrorLast=mirrorPoint=null;mirrorTravel=0;mirrorExtra=false;allyModel=null;
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear();level=null;player=null; }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if(event.phase!=TickEvent.Phase.END) return;
        Minecraft mc=Minecraft.getInstance();sync(mc);
        if(!ready(mc) || mc.isPaused()) return;
        tick++;
        if(tick<mirrorUntil && ClientHorrorConfig.MIRROR.get() && ClientHorrorConfig.AUDIO.get()) {
            Vec3 pos=mc.player.position();
            double moved=mirrorLast==null?0:Math.sqrt(Math.pow(pos.x-mirrorLast.x,2)+Math.pow(pos.z-mirrorLast.z,2));
            mirrorLast=pos;
            if(moved>0.035 && moved<1.5 && mc.player.onGround()) {
                mirrorTravel+=moved;mirrorExtra=true;
                if(mirrorTravel>=1.8 && mirrorDue==0) {mirrorTravel=0;mirrorDue=tick+5;mirrorPoint=pos.subtract(mc.player.getLookAngle().multiply(4,0,4));}
            } else if(mirrorExtra && moved<=.035 && mirrorDue==0) {
                mirrorExtra=false;mirrorDue=tick+9;mirrorPoint=pos.subtract(mc.player.getLookAngle().multiply(4,0,4));
            }
            if(mirrorDue!=0 && tick>=mirrorDue) {
                mirrorDue=0;
                if(mirrorPoint!=null) play(mc,CueKind.MIRROR,mirrorPoint,.72F);
            }
        } else { mirrorDue=0;mirrorLast=null;mirrorExtra=false; }

        for(var it=illusions.iterator();it.hasNext();) {
            Illusion i=it.next();
            if(tick>=i.until || !ClientHorrorConfig.APPARITIONS.get() || !mc.level.hasChunkAt(BlockPos.containing(i.point))
                    || mc.player.distanceToSqr(i.point)<25 || mc.player.distanceToSqr(i.point)>36*36) { it.remove();continue; }
            Vec3 delta=i.point.add(0,1.5,0).subtract(mc.player.getEyePosition());
            i.focus=mc.player.getLookAngle().dot(delta.normalize())>.985?i.focus+1:0;
            if(i.focus>=(i.kind==CueKind.PERIPHERAL?1:10)) it.remove();
        }
        if(illusions.isEmpty()) { model=null;allyModel=null; }
        for(var it=sounds.iterator();it.hasNext();) {
            var s=it.next();
            if(tick>=s.until() || !ClientHorrorConfig.AUDIO.get() || ClientHorrorConfig.VOLUME.get()==0
                    || (s.kind()==CueKind.MIRROR && !ClientHorrorConfig.MIRROR.get())) { mc.getSoundManager().stop(s.sound());it.remove(); }
        }
    }
    @SubscribeEvent public static void renderWorld(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES || illusions.isEmpty() || model==null
                || !ClientHorrorConfig.APPARITIONS.get()) return;
        Minecraft mc=Minecraft.getInstance();if(mc.level!=level || mc.player!=player || !ready(mc)) return;
        var pose=event.getPoseStack();var buffers=mc.renderBuffers().bufferSource();var type=RenderType.entityCutoutNoCull(SHADOW);
        for(Illusion i:illusions) {
            if(tick>=i.until) continue;
            Vec3 offset=i.point.subtract(event.getCamera().getPosition());
            pose.pushPose();
            try {
                pose.translate(offset.x,offset.y,offset.z);pose.mulPose(Axis.YP.rotationDegrees(i.yaw));
                pose.scale(-1F,-1F,1F);pose.translate(0,-1.501,0);
                if(i.kind==CueKind.ALLY && i.ally!=null && allyModel!=null) {
                    var skin=RenderType.entityCutoutNoCull(i.ally.getSkinTextureLocation());
                    allyModel.setupAnim(i.ally,0,0,0,0,0);
                    allyModel.renderToBuffer(pose,buffers.getBuffer(skin),0x00600060,OverlayTexture.NO_OVERLAY,.43F,.43F,.43F,1F);
                    buffers.endBatch(skin);
                } else {
                    model.apparition(tick);
                    model.renderToBuffer(pose,buffers.getBuffer(type),0xF000F0,OverlayTexture.NO_OVERLAY,1,1,1,1);
                }
            } finally { pose.popPose(); }
        }
        buffers.endBatch(type);
    }
}
