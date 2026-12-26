package com.makar.leshy.network;

import com.makar.leshy.Leshy;
import com.makar.leshy.client.HorrorClient;
import com.makar.leshy.horror.CueKind;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.Optional;
import java.util.function.Supplier;

public final class HorrorNetwork {
    private static final String VERSION="2";
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Leshy.MOD_ID,"horror"), ()->VERSION, VERSION::equals, VERSION::equals);
    private HorrorNetwork() {}
    public static void register() {
        CHANNEL.registerMessage(0,HorrorPacket.class,HorrorPacket::encode,HorrorPacket::decode,HorrorNetwork::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }
    private static void handle(HorrorPacket packet, Supplier<NetworkEvent.Context> context) {
        var ctx=context.get();
        ctx.enqueueWork(()-> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,()->()->HorrorClient.receive(packet)));
        ctx.setPacketHandled(true);
    }
    public static void send(ServerPlayer p, CueKind kind, Vec3 point, float strength) {
        if(p.connection==null || !p.connection.isAcceptingMessages()) return;
        CHANNEL.send(PacketDistributor.PLAYER.with(()->p),new HorrorPacket(kind,p.level().dimension().location(),point.x,point.y,point.z,strength));
    }
    public static void clear(ServerPlayer p) { send(p,CueKind.CLEAR,Vec3.ZERO,0); }
}
