package com.makar.leshy.client;

import com.makar.leshy.Leshy;
import com.makar.leshy.entity.StalkerEntity;
import com.makar.leshy.entity.StalkerRegistry;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid=Leshy.MOD_ID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class StalkerRenderer extends MobRenderer<StalkerEntity,LeshyModel> {
    public static final ModelLayerLocation LAYER=new ModelLayerLocation(new ResourceLocation(Leshy.MOD_ID,"stalker"),"main");
    private static final ResourceLocation TEXTURE=new ResourceLocation(Leshy.MOD_ID,"textures/entity/leshy.png");
    public StalkerRenderer(EntityRendererProvider.Context context) {
        super(context,new LeshyModel(context.bakeLayer(LAYER)),.45F);
    }
    @Override public ResourceLocation getTextureLocation(StalkerEntity entity) { return TEXTURE; }
    @SubscribeEvent public static void registerLayer(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(LAYER,LeshyMesh::layer);
    }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(StalkerRegistry.LESHY.get(),StalkerRenderer::new);
    }
}
