package com.makar.leshy.client;

import com.makar.leshy.entity.StalkerEntity;
import com.makar.leshy.entity.StalkerState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/** Articulated creature with state-driven animation; visual only. */
public final class LeshyModel extends EntityModel<StalkerEntity> {
    private final ModelPart root, hips, torso, head, armL, armR, foreL, foreR, legL, legR, shinL, shinR;
    private final ModelPart[] attackParts;
    private final float[] neutralAttackPose=new float[18];
    public LeshyModel(ModelPart root) {
        this.root=root;
        hips=root.getChild("hips"); torso=hips.getChild("torso"); head=torso.getChild("head");
        armL=torso.getChild("arm_l"); armR=torso.getChild("arm_r");
        foreL=armL.getChild("fore_l"); foreR=armR.getChild("fore_r");
        legL=hips.getChild("leg_l"); legR=hips.getChild("leg_r");
        shinL=legL.getChild("shin_l"); shinR=legR.getChild("shin_r");
        attackParts=new ModelPart[]{torso,head,armL,armR,foreL,foreR};
    }
    private static float smooth(float x) { x=Mth.clamp(x,0,1); return x*x*(3-2*x); }
    private void reset() { root.getAllParts().forEach(ModelPart::resetPose); }
    private void idle(float t) {
        torso.xRot=0.10F+Mth.sin(t*.09F)*.025F;
        head.zRot=Mth.sin(t*.045F)*.055F;
        armL.zRot=-.13F; armR.zRot=.13F;
        foreL.xRot=-.15F; foreR.xRot=-.15F;
    }
    /** Same geometry, independent pose for client-only apparitions. */
    public void apparition(float t) {
        reset(); idle(t);
        head.xRot=-.12F; head.zRot=.16F; armL.xRot=.04F; armR.xRot=-.08F;
    }
    @Override public void setupAnim(StalkerEntity mob,float limbSwing,float limbSwingAmount,float age,float yaw,float pitch) {
        reset(); idle(age);
        var state=mob.visualState();
        float phase=mob.visualPhaseTicks()+Mth.clamp(age-mob.tickCount,0,1);
        float amount=Mth.clamp(limbSwingAmount,0,1);
        float gait=limbSwing*.82F;
        int motion=mob.visualMotion();
        boolean fast=state==StalkerState.CHASING || state==StalkerState.RETREATING;
        float stride=(fast?1.15F:.66F)*amount;
        legL.xRot=Mth.cos(gait)*stride; legR.xRot=Mth.cos(gait+Mth.PI)*stride;
        shinL.xRot=Math.max(0,-legL.xRot)*.8F; shinR.xRot=Math.max(0,-legR.xRot)*.8F;
        armL.xRot=-legL.xRot*.75F; armR.xRot=-legR.xRot*.75F;
        hips.y+=Math.abs(Mth.sin(gait))*amount*(fast?.7F:.35F);
        torso.yRot=Mth.cos(gait)*amount*.12F;
        head.yRot=Mth.clamp(yaw*(float)(Math.PI/180.0),-.75F,.75F);
        head.xRot=Mth.clamp(pitch*(float)(Math.PI/180.0),-.45F,.45F)-torso.xRot*.65F;
        switch(state) {
            case OBSERVING -> { head.zRot+=.10F+.08F*Mth.sin(age*.035F); }
            case FOLLOWING -> { torso.xRot+=.09F*amount; foreL.xRot-=.18F*amount; foreR.xRot-=.18F*amount; }
            case MANIFESTING -> {
                float lift=smooth(phase/12F);
                torso.xRot-=.10F*lift; head.xRot-=.24F*lift;
                armL.zRot-=.48F*lift; armR.zRot+=.48F*lift;
                foreL.xRot-=.4F*lift; foreR.xRot-=.4F*lift;
            }
            case CHASING -> {
                float blend=smooth(phase/5F);
                if(motion==1) {torso.xRot+=.24F;head.xRot-=.18F;armL.zRot-=.22F;armR.zRot+=.22F;}
                torso.xRot+=.38F*blend; head.xRot-=.23F*blend;
                armL.xRot-=.60F*blend; armR.xRot-=.60F*blend;
                foreL.xRot-=.35F*blend; foreR.xRot-=.35F*blend;
            }
            case WINDUP -> {
                for(int i=0;i<attackParts.length;i++) {
                    ModelPart part=attackParts[i];neutralAttackPose[i*3]=part.xRot;neutralAttackPose[i*3+1]=part.yRot;neutralAttackPose[i*3+2]=part.zRot;
                }
                var attack=mob.visualAttack();
                int strike=attack==null?9:attack.first;
                float local=phase;
                if(attack==com.makar.leshy.ai.CombatPolicy.Attack.COMBO && phase>=13) {local=phase-13;strike=8;}
                float wind=Math.max(3,strike-4);
                float draw=smooth(local/wind), slash=smooth((local-wind)/4F);
                torso.xRot=.08F-.25F*draw+.60F*slash;
                torso.yRot=.27F*draw-.42F*slash;
                armR.xRot=-.35F-2.0F*draw+1.55F*slash;
                armR.zRot=.15F+.55F*draw-.45F*slash;
                foreR.xRot=-.15F-.8F*draw+.75F*slash;
                armL.xRot=-.30F-.45F*draw-.30F*slash;
                head.xRot=-torso.xRot*.65F;
                if(attack==com.makar.leshy.ai.CombatPolicy.Attack.HEAVY) {armL.xRot=armR.xRot;armL.zRot=-armR.zRot;foreL.xRot=foreR.xRot;}
                else if(attack==com.makar.leshy.ai.CombatPolicy.Attack.COMBO && phase>=13) {float x=armL.xRot;armL.xRot=armR.xRot;armR.xRot=x;torso.yRot=-torso.yRot;}
                else if(attack==com.makar.leshy.ai.CombatPolicy.Attack.LUNGE) {torso.xRot+=.32F*draw;armL.xRot-=.75F*draw;armR.xRot-=.30F*draw;}
                int finalStrike=attack==null?9:Math.max(attack.first,attack.second);
                int duration=attack==null?13:attack.duration;
                float weight=smooth(phase/3F)*(1F-smooth((phase-finalStrike)/Math.max(1F,duration-finalStrike)));
                for(int i=0;i<attackParts.length;i++) {
                    ModelPart part=attackParts[i];part.xRot=Mth.lerp(weight,neutralAttackPose[i*3],part.xRot);
                    part.yRot=Mth.lerp(weight,neutralAttackPose[i*3+1],part.yRot);part.zRot=Mth.lerp(weight,neutralAttackPose[i*3+2],part.zRot);
                }
            }
            case RETREATING -> {
                torso.xRot+=.29F; head.xRot-=.1F;
                armL.zRot-=.18F; armR.zRot+=.18F;
            }
        }
        if(motion==2) {legL.xRot=-.65F;legR.xRot=-.35F;shinL.xRot=.75F;shinR.xRot=.95F;torso.xRot+=.22F;}
        else if(motion==4) {float cycle=Mth.sin(age*.55F);if(state!=StalkerState.WINDUP){torso.xRot=.88F;head.xRot=-.65F;armL.xRot=-1.05F+cycle*.85F;armR.xRot=-1.05F-cycle*.85F;}legL.xRot=cycle*.45F;legR.xRot=-cycle*.45F;shinL.xRot=.4F;shinR.xRot=.4F;}
        else if(motion==3) {float cycle=Mth.sin(age*.48F);armL.xRot=-1.85F+cycle*.5F;armR.xRot=-1.85F-cycle*.5F;legL.xRot=cycle*.55F;legR.xRot=-cycle*.55F;torso.xRot=.20F;}
    }
    @Override public void renderToBuffer(PoseStack pose,VertexConsumer out,int light,int overlay,float r,float g,float b,float a) {
        root.render(pose,out,light,overlay,r,g,b,a);
    }
}
