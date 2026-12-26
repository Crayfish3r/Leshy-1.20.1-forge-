package com.makar.leshy.network;

import com.makar.leshy.horror.CueKind;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** Fixed cue vocabulary, no entity IDs, arbitrary asset names or client requests. */
public record HorrorPacket(CueKind kind, ResourceLocation dimension, double x, double y, double z, float strength) {
    public HorrorPacket {
        if (kind==null || dimension==null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || Math.abs(x)>30_000_000 || Math.abs(z)>30_000_000 || Math.abs(y)>4096
                || !Float.isFinite(strength) || strength<0 || strength>1) throw new IllegalArgumentException("Invalid horror cue");
    }
    public static void encode(HorrorPacket p, FriendlyByteBuf out) {
        out.writeByte(p.kind.id); out.writeResourceLocation(p.dimension);
        out.writeDouble(p.x); out.writeDouble(p.y); out.writeDouble(p.z); out.writeFloat(p.strength);
    }
    public static HorrorPacket decode(FriendlyByteBuf in) {
        var kind=CueKind.byId(in.readUnsignedByte()); var dim=in.readResourceLocation();
        if(in.readableBytes()!=28) throw new IllegalArgumentException("Invalid horror packet size");
        return new HorrorPacket(kind,dim,in.readDouble(),in.readDouble(),in.readDouble(),in.readFloat());
    }
}
