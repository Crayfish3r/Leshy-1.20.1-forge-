package com.makar.leshy.client;

import com.makar.leshy.ai.CombatPolicy;
import com.makar.leshy.entity.StalkerEntity;
import com.makar.leshy.entity.StalkerState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/** Articulated creature with state-driven animation; visual only. */
public final class LeshyModel extends EntityModel<StalkerEntity> {
    private static final float ARM_LENGTH=7.4F, FOREARM_LENGTH=6.55F, THIGH_LENGTH=6.25F, SHIN_LENGTH=5.45F;
    private final ModelPart root, hips, torso, head, jaw, hornL, hornR;
    private final ModelPart armL, armR, foreL, foreR, handL, handR, legL, legR, shinL, shinR, footL, footR;
    private final ModelPart[] parts;
    private final ModelPart[] attackParts;
    private final float[] neutralAttackPose=new float[24];

    public LeshyModel(ModelPart root) {
        this.root=root;
        parts=root.getAllParts().toArray(ModelPart[]::new);
        hips=root.getChild("hips"); torso=hips.getChild("torso"); head=torso.getChild("head");
        jaw=head.getChild("jaw");hornL=head.getChild("horn_l");hornR=head.getChild("horn_r");
        armL=torso.getChild("arm_l"); armR=torso.getChild("arm_r");
        foreL=armL.getChild("fore_l"); foreR=armR.getChild("fore_r");
        handL=foreL.getChild("hand_l");handR=foreR.getChild("hand_r");
        legL=hips.getChild("leg_l"); legR=hips.getChild("leg_r");
        shinL=legL.getChild("shin_l"); shinR=legR.getChild("shin_r");
        footL=shinL.getChild("foot_l");footR=shinR.getChild("foot_r");
        attackParts=new ModelPart[]{torso,head,armL,armR,foreL,foreR,handL,handR};
    }
    private static float smooth(float x) { x=Mth.clamp(x,0,1); return x*x*(3-2*x); }
    private static float fraction(float value) {return value-Mth.floor(value);}
    private void reset() { for(ModelPart part:parts) part.resetPose(); }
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
        reset();
        float partialTick=Mth.clamp(age-mob.tickCount,0,1);
        int motion=mob.visualMotion();
        if(mob.crawling() || motion==StalkerEntity.MOTION_CRAWL) {
            crawl(mob.visualCrawlDistance(partialTick)*.71F,yaw);
            return;
        }

        idle(age);
        var state=mob.visualState();
        float phase=mob.visualPhaseTicks()+partialTick;
        float amount=Mth.clamp(limbSwingAmount,0,1);
        float gait=limbSwing*.82F;
        boolean fast=state==StalkerState.RETREATING;
        float stride=(fast?.86F:.66F)*amount;
        legL.xRot=Mth.cos(gait)*stride; legR.xRot=Mth.cos(gait+Mth.PI)*stride;
        shinL.xRot=Math.max(0,-legL.xRot)*.8F; shinR.xRot=Math.max(0,-legR.xRot)*.8F;
        armL.xRot=-legL.xRot*.75F; armR.xRot=-legR.xRot*.75F;
        hips.y+=Math.abs(Mth.sin(gait))*amount*(fast?.7F:.35F);
        torso.yRot=Mth.cos(gait)*amount*.12F;
        head.yRot=Mth.clamp(yaw*(float)(Math.PI/180.0),-.75F,.75F);
        head.xRot=Mth.clamp(pitch*(float)(Math.PI/180.0),-.45F,.45F)-torso.xRot*.65F;
        switch(state) {
            case OBSERVING -> { head.zRot+=.10F+.08F*Mth.sin(age*.035F); }
            case FOLLOWING, SEARCHING -> { torso.xRot+=.09F*amount; foreL.xRot-=.18F*amount; foreR.xRot-=.18F*amount; }
            case MANIFESTING -> {
                float lift=smooth(phase/12F);
                torso.xRot-=.10F*lift; head.xRot-=.24F*lift;
                armL.zRot-=.48F*lift; armR.zRot+=.48F*lift;
                foreL.xRot-=.4F*lift; foreR.xRot-=.4F*lift;
                jaw.xRot=.4F*lift;
            }
            case CHASING -> run(gait,amount,phase,pitch,motion==StalkerEntity.MOTION_BURST);
            case WINDUP -> {
                for(int i=0;i<attackParts.length;i++) {
                    ModelPart part=attackParts[i];neutralAttackPose[i*3]=part.xRot;neutralAttackPose[i*3+1]=part.yRot;neutralAttackPose[i*3+2]=part.zRot;
                }
                var attack=mob.visualAttack();
                int strike=attack==null?9:attack.first;
                float local=phase;
                if(attack==CombatPolicy.Attack.COMBO && phase>=13) {local=phase-13;strike=8;}
                float wind=Math.max(3,strike-4);
                float draw=smooth(local/wind), slash=smooth((local-wind)/4F);
                torso.xRot=.08F-.25F*draw+.60F*slash;
                torso.yRot=.27F*draw-.42F*slash;
                armR.xRot=-.35F-2.0F*draw+1.55F*slash;
                armR.zRot=.15F+.55F*draw-.45F*slash;
                foreR.xRot=-.15F-.8F*draw+.75F*slash;
                handR.xRot=-.22F*draw+.49F*slash;
                armL.xRot=-.30F-.45F*draw-.30F*slash;
                head.xRot=-torso.xRot*.65F;
                jaw.xRot=.24F*slash;
                if(attack==CombatPolicy.Attack.HEAVY) {armL.xRot=armR.xRot;armL.zRot=-armR.zRot;foreL.xRot=foreR.xRot;handL.xRot=handR.xRot;}
                else if(attack==CombatPolicy.Attack.COMBO && phase>=13) {float x=armL.xRot;armL.xRot=armR.xRot;armR.xRot=x;torso.yRot=-torso.yRot;}
                else if(attack==CombatPolicy.Attack.LUNGE) {torso.xRot+=.32F*draw;armL.xRot-=.75F*draw;armR.xRot-=.30F*draw;}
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
        if(motion==StalkerEntity.MOTION_VAULT) {
            legL.xRot=-.65F;legR.xRot=-.35F;shinL.xRot=.75F;shinR.xRot=.95F;torso.xRot+=.22F;
        } else if(motion==StalkerEntity.MOTION_SWIM) {
            float cycle=Mth.sin(age*.55F);
            if(state!=StalkerState.WINDUP) {
                torso.xRot=.88F;head.xRot=-.65F;armL.xRot=-1.05F+cycle*.85F;armR.xRot=-1.05F-cycle*.85F;
            }
            legL.xRot=cycle*.45F;legR.xRot=-cycle*.45F;shinL.xRot=.4F;shinR.xRot=.4F;
        } else if(state!=StalkerState.WINDUP) {
            float climbWeight=smooth(mob.visualClimbWeight(partialTick));
            if(climbWeight>0) climb(mob.visualClimbDistance(partialTick)*.72F,climbWeight);
        }
    }

    private void run(float gait,float amount,float phase,float pitch,boolean burst) {
        float weight=smooth(amount/.72F)*smooth(phase/6F);
        float cycle=gait/Mth.TWO_PI;
        float stride=Mth.sin(gait);
        hips.y=Mth.lerp(weight,hips.y,12.55F-.47F*Mth.cos(2*gait));
        torso.xRot=Mth.lerp(weight,torso.xRot,burst?.68F:.50F);
        torso.yRot=.17F*stride*weight;
        torso.zRot=.07F*Mth.cos(gait)*weight;
        head.xRot=Mth.clamp(pitch*Mth.DEG_TO_RAD,-.26F,.26F)-.94F*torso.xRot;
        head.zRot-=torso.zRot*.7F;
        jaw.xRot=(burst?.27F:.18F)*weight;

        runningFoot(legL,shinL,footL,cycle,weight);
        runningFoot(legR,shinR,footR,cycle+.5F,weight);
        armL.xRot=Mth.lerp(weight,armL.xRot,-.62F+.93F*stride);
        armR.xRot=Mth.lerp(weight,armR.xRot,-.62F-.93F*stride);
        foreL.xRot=Mth.lerp(weight,foreL.xRot,-.67F+.37F*stride);
        foreR.xRot=Mth.lerp(weight,foreR.xRot,-.67F-.37F*stride);
        handL.xRot=.17F*(1+stride)*weight;
        handR.xRot=.17F*(1-stride)*weight;
    }

    private void runningFoot(ModelPart leg,ModelPart shin,ModelPart foot,float cycle,float weight) {
        float step=fraction(cycle);
        float swing=smooth((step-.56F)/.44F);
        float lift=Mth.sin(Mth.PI*swing);
        float frontToBack=step<.56F?-1+2*step/.56F:1-2*swing;
        aim(leg,shin,foot,THIGH_LENGTH,SHIN_LENGTH,22.53F-hips.y-leg.y-4.25F*lift,
                5.85F*frontToBack,.28F*lift,-1,0,weight);
    }

    // This pose always uses the low silhouette, including the first frame under a ceiling.
    private void crawl(float cycle,float yaw) {
        float shift=Mth.sin(cycle*Mth.TWO_PI);
        hips.y=19.43F+.11F*Mth.cos(cycle*Mth.TWO_PI*2);
        torso.xRot=1.48F+.025F*shift;
        head.xRot=.46F-torso.xRot;
        head.yRot=Mth.clamp(yaw*Mth.DEG_TO_RAD,-.18F,.18F);
        head.zRot=.04F*shift;
        hornL.xRot=-.79F;
        hornR.xRot=-.77F;
        armL.x-=.55F;
        armR.x+=.55F;
        legL.x-=.19F;
        legR.x+=.19F;

        crawlingHand(armL,foreL,handL,cycle);
        crawlingHand(armR,foreR,handR,cycle+.5F);
        crawlingFoot(legL,shinL,footL,cycle+.5F);
        crawlingFoot(legR,shinR,footR,cycle);
    }

    private void crawlingHand(ModelPart arm,ModelPart fore,ModelPart hand,float cycle) {
        float step=fraction(cycle);
        float reach=smooth((step-.63F)/.37F);
        float drag=step<.63F?step/.63F:1-reach;
        float lift=1.3F*Mth.sin(reach*Mth.PI);
        float shoulderY=hips.y+torso.y+arm.y*Mth.cos(torso.xRot)-arm.z*Mth.sin(torso.xRot);
        aim(arm,fore,hand,ARM_LENGTH,FOREARM_LENGTH,22.25F-shoulderY-lift,-12.15F+5.8F*drag,
                -1.32F-.24F*lift,-1,torso.xRot,1);
    }

    private void crawlingFoot(ModelPart leg,ModelPart shin,ModelPart foot,float cycle) {
        float step=fraction(cycle);
        float lift=smooth((step-.64F)/.36F);
        float drag=step<.64F?step/.64F:1-lift;
        aim(leg,shin,foot,THIGH_LENGTH,SHIN_LENGTH,22.10F-hips.y-leg.y-Mth.sin(lift*Mth.PI),
                4.65F+3.45F*drag,.13F,1,0,1);
    }

    private void climb(float cycle,float weight) {
        float shift=Mth.sin(cycle*Mth.TWO_PI);
        hips.y=Mth.lerp(weight,hips.y,11.3F);
        hips.z=Mth.lerp(weight,hips.z,-.54F);
        torso.xRot=Mth.lerp(weight,torso.xRot,.25F);
        torso.zRot=Mth.lerp(weight,torso.zRot,.085F*shift);
        torso.yRot=Mth.lerp(weight,torso.yRot,-.08F*shift);
        head.xRot=Mth.lerp(weight,head.xRot,-.34F);
        armL.zRot=Mth.lerp(weight,armL.zRot,-.17F);
        armR.zRot=Mth.lerp(weight,armR.zRot,.17F);
        climbingHand(armL,foreL,handL,cycle,weight);
        climbingHand(armR,foreR,handR,cycle+.5F,weight);
        climbingFoot(legL,shinL,footL,cycle+.5F,weight);
        climbingFoot(legR,shinR,footR,cycle,weight);
    }

    private void climbingHand(ModelPart arm,ModelPart fore,ModelPart hand,float cycle,float weight) {
        float step=fraction(cycle);
        float reach=smooth((step-.62F)/.38F);
        float pull=step<.62F?step/.62F:1-reach;
        aim(arm,fore,hand,ARM_LENGTH,FOREARM_LENGTH,-11.75F+8.9F*pull,-6.45F+3.25F*Mth.sin(Mth.PI*reach),
                -1.05F,1,torso.xRot,weight);
    }

    private void climbingFoot(ModelPart leg,ModelPart shin,ModelPart foot,float cycle,float weight) {
        float step=fraction(cycle);
        float recovery=smooth((step-.60F)/.40F);
        float push=step<.60F?step/.60F:1-recovery;
        aim(leg,shin,foot,THIGH_LENGTH,SHIN_LENGTH,4.7F+5.1F*push,-4.25F+1.6F*Mth.sin(Mth.PI*recovery),
                -.33F,-1,0,weight);
    }

    /** Two linked pivots reach a target in the side plane while the hand or foot keeps its contact angle. */
    private static void aim(ModelPart upper,ModelPart lower,ModelPart tip,float length,float endLength,
                            float dy,float dz,float tipPitch,float bend,float parentPitch,float weight) {
        float reach=Mth.clamp(Mth.sqrt(dy*dy+dz*dz),Math.abs(length-endLength)+.001F,length+endLength-.001F);
        float shoulder=(float)Math.acos(Mth.clamp((length*length+reach*reach-endLength*endLength)/(2*length*reach),-1,1));
        float flex=Mth.PI-(float)Math.acos(Mth.clamp((length*length+endLength*endLength-reach*reach)/(2*length*endLength),-1,1));
        float upperPitch=(float)Math.atan2(dz,dy)+bend*shoulder;
        float lowerPitch=-bend*flex;
        upper.xRot=Mth.lerp(weight,upper.xRot,upperPitch-parentPitch);
        lower.xRot=Mth.lerp(weight,lower.xRot,lowerPitch);
        tip.xRot=Mth.lerp(weight,tip.xRot,tipPitch-upperPitch-lowerPitch);
    }
    @Override public void renderToBuffer(PoseStack pose,VertexConsumer out,int light,int overlay,float r,float g,float b,float a) {
        root.render(pose,out,light,overlay,r,g,b,a);
    }
}
