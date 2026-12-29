package com.makar.leshy.client;

import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;

/** Birch mask and articulated roots. Geometry and UVs are authored by tools/creature_assets.py. */
final class LeshyMesh {
    private LeshyMesh() {}
    static LayerDefinition layer() {
        var mesh = new MeshDefinition();
        var root = mesh.getRoot();
        var hips = root.addOrReplaceChild("hips", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-2.5F, -1.6F, -2F, 5F, 4F, 4F)
                .texOffs(19, 0).addBox(-2F, -2F, 0.4F, 4F, 2F, 3F), PartPose.offsetAndRotation(0F, 10.6F, 0F, 0F, 0F, 0F));
        var torso = hips.addOrReplaceChild("torso", CubeListBuilder.create()
                .texOffs(34, 0).addBox(-1.5F, -10.2F, -0.8F, 3F, 10F, 3F)
                .texOffs(47, 0).addBox(-3.5F, -10F, -2.7F, 7F, 6F, 5F)
                .texOffs(72, 0).addBox(-3F, -9.4F, 1F, 6F, 5F, 2F)
                .texOffs(89, 0).addBox(-0.5F, -8.8F, -3.1F, 1F, 6F, 1F)
                .texOffs(94, 0).addBox(-0.5F, -10.6F, 2.4F, 1F, 6F, 1F)
                .texOffs(99, 0).addBox(-2F, -4.1F, -1.7F, 4F, 4F, 3F), PartPose.offsetAndRotation(0F, -1.7F, 0F, 0F, 0F, 0F));
        var rib_l = torso.addOrReplaceChild("rib_l", CubeListBuilder.create()
                .texOffs(114, 0).addBox(-0.5F, 0F, -1.1F, 3F, 1F, 1F)
                .texOffs(0, 14).addBox(-0.65F, 1.8F, -0.85F, 2F, 1F, 1F), PartPose.offsetAndRotation(1.3F, -7.3F, -2.2F, 0F, -0.1F, 0.36F));
        var rib_r = torso.addOrReplaceChild("rib_r", CubeListBuilder.create()
                .texOffs(7, 14).addBox(-2.5F, 0F, -1F, 3F, 1F, 1F)
                .texOffs(16, 14).addBox(-2.1F, 2.1F, -0.8F, 2F, 1F, 1F), PartPose.offsetAndRotation(-1.35F, -7.1F, -2.25F, 0F, 0.1F, -0.39F));
        var head = torso.addOrReplaceChild("head", CubeListBuilder.create()
                .texOffs(23, 14).addBox(-2.5F, -5.6F, -2.25F, 5F, 6F, 4F)
                .texOffs(42, 14).addBox(1.95F, -4.8F, -0.55F, 1F, 4F, 2F)
                .texOffs(49, 14).addBox(-2.4F, -6.3F, -0.55F, 5F, 2F, 3F), PartPose.offsetAndRotation(-0.12F, -9.55F, -1.15F, 0F, 0F, 0F));
        var mask_l = head.addOrReplaceChild("mask_l", CubeListBuilder.create()
                .texOffs(66, 14).addBox(0.13F, -6.15F, -3.1F, 3F, 7F, 1F)
                .texOffs(75, 14).addBox(0.48F, 0.34F, -3F, 2F, 2F, 1F)
                .texOffs(82, 14).addBox(1.52F, -6.8F, -2.95F, 1F, 1F, 1F), PartPose.offsetAndRotation(0.12F, 0F, 0F, 0F, -0.095F, -0.055F));
        var mask_r = head.addOrReplaceChild("mask_r", CubeListBuilder.create()
                .texOffs(87, 14).addBox(-3.12F, -6.45F, -3.1F, 3F, 7F, 1F)
                .texOffs(96, 14).addBox(-2.62F, 0.32F, -3.05F, 2F, 3F, 1F)
                .texOffs(103, 14).addBox(-2.85F, -7F, -2.94F, 2F, 1F, 1F), PartPose.offsetAndRotation(-0.14F, -0.25F, -0.1F, 0F, 0.07F, 0.065F));
        var jaw = head.addOrReplaceChild("jaw", CubeListBuilder.create()
                .texOffs(110, 14).addBox(-1.5F, 1.6F, -1.55F, 3F, 1F, 3F)
                .texOffs(0, 25).addBox(-1F, 1.84F, -1.69F, 2F, 1F, 1F), PartPose.offsetAndRotation(0F, 0.05F, -0.95F, 0F, 0F, 0F));
        var horn_l = head.addOrReplaceChild("horn_l", CubeListBuilder.create()
                .texOffs(7, 25).addBox(-0.5F, -0.8F, 0F, 1F, 2F, 5F)
                .texOffs(20, 25).addBox(-0.55F, -2.1F, 3.75F, 1F, 2F, 3F)
                .texOffs(29, 25).addBox(0.26F, -2.3F, 5.3F, 1F, 1F, 1F), PartPose.offsetAndRotation(1.7F, -5.25F, 0.6F, 0.43F, 0.29F, -0.14F));
        var horn_r = head.addOrReplaceChild("horn_r", CubeListBuilder.create()
                .texOffs(34, 25).addBox(-0.55F, -0.65F, 0F, 1F, 2F, 5F)
                .texOffs(47, 25).addBox(-0.9F, -2.3F, 3.1F, 1F, 2F, 2F)
                .texOffs(54, 25).addBox(-1.71F, -0.78F, 3.65F, 2F, 1F, 2F), PartPose.offsetAndRotation(-1.72F, -5.56F, 0.48F, 0.56F, -0.37F, 0.18F));
        var arm_l = torso.addOrReplaceChild("arm_l", CubeListBuilder.create()
                .texOffs(63, 25).addBox(-1.32F, -1.9F, -1.9F, 3F, 4F, 4F)
                .texOffs(78, 25).addBox(-0.95F, 0.4F, -0.95F, 2F, 7F, 2F)
                .texOffs(87, 25).addBox(-1.28F, 5.38F, -1.4F, 3F, 2F, 2F), PartPose.offsetAndRotation(4.22F, -7.75F, -0.03F, 0F, 0F, 0F));
        var fore_l = arm_l.addOrReplaceChild("fore_l", CubeListBuilder.create()
                .texOffs(98, 25).addBox(-0.99F, -0.45F, -0.92F, 2F, 7F, 2F)
                .texOffs(107, 25).addBox(-0.5F, 0.15F, -1.31F, 2F, 3F, 1F)
                .texOffs(114, 25).addBox(0.52F, 2.6F, -0.65F, 1F, 3F, 1F), PartPose.offsetAndRotation(0F, 7.4F, 0F, 0F, 0F, 0F));
        var hand_l = fore_l.addOrReplaceChild("hand_l", CubeListBuilder.create()
                .texOffs(0, 35).addBox(-1.28F, -0.16F, -1F, 3F, 2F, 2F)
                .texOffs(11, 35).addBox(-1.88F, 1.28F, -0.85F, 1F, 2F, 1F)
                .texOffs(16, 35).addBox(-0.48F, 1.35F, -0.54F, 1F, 3F, 1F)
                .texOffs(21, 35).addBox(0.98F, 1.42F, -0.39F, 1F, 3F, 1F)
                .texOffs(26, 35).addBox(-0.45F, 3.87F, -1.11F, 1F, 1F, 1F)
                .texOffs(31, 35).addBox(1.08F, 3.65F, -0.96F, 1F, 1F, 1F), PartPose.offsetAndRotation(0F, 6.55F, 0F, 0F, 0F, 0F));
        var arm_r = torso.addOrReplaceChild("arm_r", CubeListBuilder.create()
                .texOffs(36, 35).addBox(-1.67F, -2.03F, -1.8F, 3F, 4F, 4F)
                .texOffs(51, 35).addBox(-1F, 0.2F, -0.98F, 2F, 7F, 2F)
                .texOffs(60, 35).addBox(-1.62F, 5.5F, -1.32F, 3F, 2F, 2F), PartPose.offsetAndRotation(-4.2F, -7.83F, 0.05F, 0F, 0F, 0F));
        var fore_r = arm_r.addOrReplaceChild("fore_r", CubeListBuilder.create()
                .texOffs(71, 35).addBox(-1.02F, -0.39F, -0.99F, 2F, 7F, 2F)
                .texOffs(80, 35).addBox(-1.12F, -0.11F, -1.37F, 2F, 3F, 1F)
                .texOffs(87, 35).addBox(-1.58F, 2.48F, -0.72F, 1F, 3F, 1F), PartPose.offsetAndRotation(0F, 7.4F, 0F, 0F, 0F, 0F));
        var hand_r = fore_r.addOrReplaceChild("hand_r", CubeListBuilder.create()
                .texOffs(92, 35).addBox(-1.73F, -0.16F, -1F, 3F, 2F, 2F)
                .texOffs(103, 35).addBox(0.84F, 1.28F, -0.9F, 1F, 2F, 1F)
                .texOffs(108, 35).addBox(-0.52F, 1.35F, -0.54F, 1F, 3F, 1F)
                .texOffs(113, 35).addBox(-1.98F, 1.43F, -0.39F, 1F, 3F, 1F)
                .texOffs(118, 35).addBox(-0.55F, 3.91F, -1.14F, 1F, 1F, 1F)
                .texOffs(123, 35).addBox(-2.08F, 3.67F, -0.98F, 1F, 1F, 1F), PartPose.offsetAndRotation(0F, 6.55F, 0F, 0F, 0F, 0F));
        var leg_l = hips.addOrReplaceChild("leg_l", CubeListBuilder.create()
                .texOffs(0, 45).addBox(-1.13F, -0.04F, -1.27F, 3F, 6F, 3F)
                .texOffs(13, 45).addBox(-0.88F, 4.7F, -1.68F, 2F, 2F, 2F), PartPose.offsetAndRotation(1.78F, 0.15F, 0F, 0F, 0F, 0F));
        var shin_l = leg_l.addOrReplaceChild("shin_l", CubeListBuilder.create()
                .texOffs(22, 45).addBox(-0.95F, 0F, -0.91F, 2F, 5F, 2F)
                .texOffs(31, 45).addBox(-0.63F, 0.22F, -1.38F, 2F, 5F, 1F), PartPose.offsetAndRotation(0F, 6.25F, 0F, 0F, 0F, 0F));
        var foot_l = shin_l.addOrReplaceChild("foot_l", CubeListBuilder.create()
                .texOffs(38, 45).addBox(-0.96F, 0.05F, -2.72F, 3F, 1F, 4F)
                .texOffs(53, 45).addBox(-0.3F, 0.46F, -3.07F, 2F, 1F, 2F), PartPose.offsetAndRotation(0F, 5.45F, 0F, 0F, 0F, 0F));
        var leg_r = hips.addOrReplaceChild("leg_r", CubeListBuilder.create()
                .texOffs(62, 45).addBox(-1.83F, -0.04F, -1.24F, 3F, 6F, 3F)
                .texOffs(75, 45).addBox(-1.2F, 4.55F, -1.73F, 2F, 2F, 2F), PartPose.offsetAndRotation(-1.76F, 0.15F, 0F, 0F, 0F, 0F));
        var shin_r = leg_r.addOrReplaceChild("shin_r", CubeListBuilder.create()
                .texOffs(84, 45).addBox(-1.07F, 0F, -0.99F, 2F, 5F, 2F)
                .texOffs(93, 45).addBox(-1.4F, 0.55F, -1.5F, 2F, 4F, 1F)
                .texOffs(100, 45).addBox(-0.82F, 4.07F, -1.36F, 1F, 1F, 1F), PartPose.offsetAndRotation(0F, 6.25F, 0F, 0F, 0F, 0F));
        var foot_r = shin_r.addOrReplaceChild("foot_r", CubeListBuilder.create()
                .texOffs(105, 45).addBox(-2.03F, 0.05F, -2.7F, 3F, 1F, 4F)
                .texOffs(120, 45).addBox(-1.73F, 0.46F, -3.1F, 2F, 1F, 2F), PartPose.offsetAndRotation(0F, 5.45F, 0F, 0F, 0F, 0F));
        return LayerDefinition.create(mesh,128,128);
    }
}
