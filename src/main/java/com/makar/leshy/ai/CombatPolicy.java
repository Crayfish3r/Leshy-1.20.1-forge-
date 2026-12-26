package com.makar.leshy.ai;

import java.util.Random;

/** Deterministic rules when supplied with a seeded RNG. No Minecraft dependencies. */
public final class CombatPolicy {
    public enum Attack {
        SLASH(9,0,13,17,2.7,2.7,1.0),
        LUNGE(15,0,21,30,5.5,2.9,1.35),
        COMBO(8,21,26,25,2.8,2.7,.78),
        HEAVY(17,0,23,32,3.0,3.0,1.6);
        public final int first, second, duration, recovery;
        public final double startRange, hitRange, damage;
        Attack(int first,int second,int duration,int recovery,double startRange,double hitRange,double damage) {
            this.first=first;this.second=second;this.duration=duration;this.recovery=recovery;
            this.startRange=startRange;this.hitRange=hitRange;this.damage=damage;
        }
        public int strike(int index) { return index==0?first:index==1?second:0; }
    }
    public static boolean canStart(Attack attack,double distance,boolean visible,boolean suppressed,boolean mobile) {
        return attack!=null && Double.isFinite(distance) && distance>=0 && distance<=attack.startRange && visible && !suppressed && (attack!=Attack.LUNGE || mobile);
    }
    public static Attack choose(double distance,boolean mobile,boolean provoked,boolean group,Attack previous,Random rng) {
        double[] weights={4,3,provoked?5:3,group?4:2};
        double total=0; var attacks=Attack.values();
        for(int i=0;i<attacks.length;i++) {
            if(!canStart(attacks[i],distance,true,false,mobile)) weights[i]=0;
            if(attacks[i]==previous) weights[i]*=.35;
            total+=weights[i];
        }
        if(total<=0) return null;
        double pick=rng.nextDouble()*total;
        for(int i=0;i<attacks.length;i++) if((pick-=weights[i])<0) return attacks[i];
        return null;
    }
    public static double speed(double base,double light,double burst,boolean accelerating) {
        return Math.max(.05,Math.min(3.0,base*(accelerating?burst:1)*Math.max(.05,Math.min(1,light))));
    }
    private CombatPolicy() {}
}
