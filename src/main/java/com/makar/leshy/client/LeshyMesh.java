package com.makar.leshy.client;

import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;

/** Original articulated mesh; regenerate geometry/UVs with tools/creature_assets.py. */
final class LeshyMesh {
    private LeshyMesh() {}
    static LayerDefinition layer() {
        var mesh = new MeshDefinition();
        var root = mesh.getRoot();
        var hips = root.addOrReplaceChild("hips", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-3F, -2F, -2F, 6F, 4F, 4F), PartPose.offsetAndRotation(0F, 13F, 0F, 0F, 0F, 0F));
        var torso = hips.addOrReplaceChild("torso", CubeListBuilder.create()
                .texOffs(21, 0).addBox(-2F, -10F, -1F, 4F, 10F, 2F)
                .texOffs(34, 0).addBox(-4F, -10F, -3F, 8F, 7F, 5F)
                .texOffs(61, 0).addBox(-5F, -11F, -1F, 10F, 4F, 4F)
                .texOffs(90, 0).addBox(-2F, -4F, -2F, 4F, 4F, 2F)
                .texOffs(103, 0).addBox(1F, -7F, -4F, 3F, 1F, 1F)
                .texOffs(112, 0).addBox(-4F, -7F, -4F, 3F, 1F, 1F)
                .texOffs(121, 0).addBox(1F, -5F, -4F, 2F, 1F, 1F)
                .texOffs(0, 13).addBox(-3F, -5F, -4F, 2F, 1F, 1F)
                .texOffs(7, 13).addBox(-1F, -12F, 1F, 2F, 3F, 2F), PartPose.offsetAndRotation(0F, -2F, 0F, 0F, 0F, 0F));
        var head = torso.addOrReplaceChild("head", CubeListBuilder.create()
                .texOffs(16, 13).addBox(-3F, -6F, -3F, 6F, 6F, 5F)
                .texOffs(39, 13).addBox(-2F, 0F, -3F, 4F, 2F, 4F)
                .texOffs(56, 13).addBox(-1F, -3F, -4F, 2F, 2F, 1F), PartPose.offsetAndRotation(0F, -10F, -1F, 0F, 0F, 0F));
        var horn_l = head.addOrReplaceChild("horn_l", CubeListBuilder.create()
                .texOffs(63, 13).addBox(0F, -4F, 0F, 1F, 4F, 2F)
                .texOffs(70, 13).addBox(0F, -6F, 0F, 1F, 2F, 1F)
                .texOffs(75, 13).addBox(1F, -4F, 0F, 2F, 1F, 1F), PartPose.offsetAndRotation(2F, -5F, 0F, 0F, 0F, -0.28F));
        var horn_r = head.addOrReplaceChild("horn_r", CubeListBuilder.create()
                .texOffs(82, 13).addBox(-1F, -3F, 0F, 1F, 3F, 2F)
                .texOffs(89, 13).addBox(-1F, -5F, 0F, 1F, 2F, 1F)
                .texOffs(94, 13).addBox(-3F, -3F, 0F, 2F, 1F, 1F), PartPose.offsetAndRotation(-2F, -5F, 0F, 0F, 0F, 0.4F));
        var arm_l = torso.addOrReplaceChild("arm_l", CubeListBuilder.create()
                .texOffs(101, 13).addBox(-1F, -2F, -2F, 3F, 4F, 4F)
                .texOffs(116, 13).addBox(0F, 1F, -1F, 2F, 7F, 2F), PartPose.offsetAndRotation(5F, -8F, 0F, 0F, 0F, 0F));
        var fore_l = arm_l.addOrReplaceChild("fore_l", CubeListBuilder.create()
                .texOffs(0, 25).addBox(-1F, 0F, -1F, 2F, 6F, 2F)
                .texOffs(9, 25).addBox(-2F, 6F, -2F, 3F, 2F, 3F)
                .texOffs(22, 25).addBox(-2F, 8F, -2F, 1F, 2F, 1F)
                .texOffs(27, 25).addBox(0F, 8F, -1F, 1F, 2F, 1F), PartPose.offsetAndRotation(1F, 8F, 0F, 0F, 0F, 0F));
        var arm_r = torso.addOrReplaceChild("arm_r", CubeListBuilder.create()
                .texOffs(32, 25).addBox(-2F, -2F, -2F, 3F, 4F, 4F)
                .texOffs(47, 25).addBox(-2F, 1F, -1F, 2F, 7F, 2F), PartPose.offsetAndRotation(-5F, -8F, 0F, 0F, 0F, 0F));
        var fore_r = arm_r.addOrReplaceChild("fore_r", CubeListBuilder.create()
                .texOffs(56, 25).addBox(-1F, 0F, -1F, 2F, 6F, 2F)
                .texOffs(65, 25).addBox(-1F, 6F, -2F, 3F, 2F, 3F)
                .texOffs(78, 25).addBox(-1F, 8F, -2F, 1F, 2F, 1F)
                .texOffs(83, 25).addBox(1F, 8F, -1F, 1F, 2F, 1F), PartPose.offsetAndRotation(-1F, 8F, 0F, 0F, 0F, 0F));
        var leg_l = hips.addOrReplaceChild("leg_l", CubeListBuilder.create()
                .texOffs(88, 25).addBox(-1F, 0F, -1F, 3F, 5F, 3F), PartPose.offsetAndRotation(2F, 1F, 0F, 0F, 0F, 0F));
        var shin_l = leg_l.addOrReplaceChild("shin_l", CubeListBuilder.create()
                .texOffs(101, 25).addBox(-1F, 0F, -1F, 2F, 4F, 2F)
                .texOffs(110, 25).addBox(-1F, 4F, -3F, 3F, 1F, 4F), PartPose.offsetAndRotation(0F, 5F, 0F, 0F, 0F, 0F));
        var leg_r = hips.addOrReplaceChild("leg_r", CubeListBuilder.create()
                .texOffs(0, 35).addBox(-2F, 0F, -1F, 3F, 5F, 3F), PartPose.offsetAndRotation(-2F, 1F, 0F, 0F, 0F, 0F));
        var shin_r = leg_r.addOrReplaceChild("shin_r", CubeListBuilder.create()
                .texOffs(13, 35).addBox(-1F, 0F, -1F, 2F, 4F, 2F)
                .texOffs(22, 35).addBox(-2F, 4F, -3F, 3F, 1F, 4F), PartPose.offsetAndRotation(0F, 5F, 0F, 0F, 0F, 0F));
        return LayerDefinition.create(mesh,128,128);
    }
}
