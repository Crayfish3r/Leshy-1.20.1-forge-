package com.makar.leshy.ai;

import java.util.EnumMap;
import java.util.Set;
import java.util.Locale;
import java.util.Random;

/** Server-only decision policy, independent of Minecraft. Hard constraints belong to encounter. */
public final class UtilityBrain {
    public enum Archetype {
        OBSERVER(.28,.90,.90,.65,.55,.35), PREDATOR(.82,.55,.48,.35,.85,.75),
        MANIPULATOR(.49,.85,.70,.65,.75,.55), ENRAGED(.92,.40,.25,.20,.70,.90),
        GHOST(.20,.70,.78,.85,.38,.30);
        final double aggression, curiosity, patience, caution, obsession, confidence;
        Archetype(double a,double c,double p,double ca,double o,double co) {
            aggression=a;curiosity=c;patience=p;caution=ca;obsession=o;confidence=co;
        }
        public static Archetype roll(Random random) { return values()[random.nextInt(values().length)]; }
    }
    public enum Intent { WATCH, SHADOW, FREEZE, REPOSITION, REVEAL, CHASE, WITHDRAW, SEARCH, AMBUSH, INTERCEPT, PHASE, SHIFT, DOUBLE, FEINT, ECHO }
    public record Context(double distance, boolean visible, boolean watched, int companions,
                          double light,double pressure,double health,boolean hunting,boolean revealed,
                          double age,boolean blocked,boolean remembered,boolean moving) {}
    private final Archetype profile;
    private final Random random;
    private double aggression,curiosity,patience,caution,obsession,confidence;
    private double irritation, exhaustion;
    private Intent intent=Intent.WATCH;
    private final EnumMap<Intent,Double> scores=new EnumMap<>(Intent.class);
    private final EnumMap<Intent,Integer> visits=new EnumMap<>(Intent.class);
    public UtilityBrain(Archetype profile,Random random) {
        this.profile=profile;this.random=random;
        aggression=jitter(profile.aggression);curiosity=jitter(profile.curiosity);patience=jitter(profile.patience);
        caution=jitter(profile.caution);obsession=jitter(profile.obsession);confidence=jitter(profile.confidence);
    }
    private double jitter(double base) { return clamp(base+(random.nextDouble()-.5)*.24); }
    private static double clamp(double x) { return Math.max(0,Math.min(1,x)); }
    public Archetype profile() { return profile; }
    public Intent intent() { return intent; }
    public void commit(Intent next) { if(next!=intent) { intent=next;visits.merge(next,1,Integer::sum); } }
    /** dt is seconds since the last decision; fatigue cannot be reset by switching tactics. */
    public void update(Context c,double dt,boolean chasing) {
        dt=Math.max(0,Math.min(10,dt));
        irritation=clamp(irritation+dt*(.055*c.pressure()+.035*c.light()-.018));
        exhaustion=clamp(exhaustion+dt*(chasing?.023:-.009));
        double danger=clamp(.5*c.light()+.5*c.pressure());
        aggression=approach(aggression,clamp(profile.aggression+.30*irritation-.30*exhaustion),dt*.018);
        curiosity=approach(curiosity,clamp(profile.curiosity+.15*(c.visible()?1:0)-.25*danger),dt*.015);
        patience=approach(patience,clamp(profile.patience-.28*irritation+.10*exhaustion),dt*.012);
        caution=approach(caution,clamp(profile.caution+.36*danger+.08*Math.min(3,c.companions())),dt*.022);
        obsession=approach(obsession,clamp(profile.obsession+.15*(c.visible()?1:0)-.15*exhaustion),dt*.010);
        confidence=approach(confidence,clamp(profile.confidence-.35*danger-.12*Math.min(3,c.companions())),dt*.020);
    }
    private static double approach(double value,double target,double step) { return clamp(value+Math.max(-step,Math.min(step,target-value))); }
    public Intent choose(Context c) { return choose(c,Set.of()); }
    public Intent choose(Context c,Set<Intent> available) {
        scores.clear();
        double near=clamp(1-c.distance()/40), isolated=1.0/(1+c.companions());
        double danger=clamp(.42*c.light()+.38*c.pressure()+.20*(1-c.health()));
        double age=clamp(c.age());
        put(Intent.WATCH,.36+.34*patience+.18*curiosity+.12*(1-age)-.22*near-.28*danger-(c.visible()?0:.20));
        put(Intent.SHADOW,.35+.32*obsession+.20*curiosity+.18*(1-near)-.22*danger-(c.watched()?.12:0)+(c.visible()?0:.15)-(c.blocked()?.18:0));
        if(c.watched() && c.visible()) put(Intent.FREEZE,.62+.24*patience+.13*caution-.22*aggression-.18*danger);
        put(Intent.REPOSITION,.20+.26*caution+.43*danger+.19*(c.watched()?1:0)+.16*(c.companions()>0?1:0)+(c.visible()?0:.12)-(c.blocked()?.15:0));
        if(c.remembered() && !c.visible()) put(Intent.SEARCH,.60+.25*obsession+.17*curiosity-.23*danger-.18*exhaustion);
        if(c.remembered() && !c.blocked() && c.hunting()) {
            put(Intent.AMBUSH,.36+.27*patience+.24*caution+.17*isolated-.22*danger+(c.moving()?.14:0));
            if(c.moving()) put(Intent.INTERCEPT,.38+.32*aggression+.21*confidence+.13*isolated-.30*danger);
        }
        if(c.hunting() && !c.blocked() && c.visible()) {
            Intent attack=c.revealed()?Intent.CHASE:Intent.REVEAL;
            put(attack,.12+.38*aggression+.20*confidence+.19*isolated+.14*near+.18*irritation
                    +.18*age-.38*danger-.28*exhaustion-.10*Math.min(3,c.companions()));
        }
        put(Intent.WITHDRAW,.04+.42*danger+.32*exhaustion+.27*age+.13*caution-.15*obsession+(c.blocked()?.35:0));
        double uncanny=profile==Archetype.MANIPULATOR?.18:profile==Archetype.GHOST?.15:0;
        if(available.contains(Intent.PHASE)) put(Intent.PHASE,.42+.23*caution+.19*patience+uncanny-.32*danger);
        if(available.contains(Intent.SHIFT)) put(Intent.SHIFT,.40+.23*curiosity+.20*obsession+uncanny+(c.blocked()?.18:0)-.30*danger);
        if(available.contains(Intent.DOUBLE)) put(Intent.DOUBLE,.45+.25*curiosity+.18*patience+uncanny-.22*danger);
        if(available.contains(Intent.FEINT)) put(Intent.FEINT,.46+.24*caution+.20*irritation+uncanny-.23*danger);
        if(available.contains(Intent.ECHO)) put(Intent.ECHO,.39+.28*curiosity+.22*obsession+uncanny-.22*danger);
        // Bounded random ranking, inertia and novelty: no deterministic action from a single threshold.
        double highest=scores.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
        // Sample only plausible near-best tactics. Poor options cannot win by pure luck.
        double total=0;
        for(double score:scores.values()) if(score>=highest-.28) total+=Math.exp((score-highest)/.09);
        double roll=random.nextDouble()*total;
        Intent fallback=Intent.WATCH;
        for(var entry:scores.entrySet()) {
            if(entry.getValue()<highest-.28) continue;
            fallback=entry.getKey();roll-=Math.exp((entry.getValue()-highest)/.09);
            if(roll<=0) return entry.getKey();
        }
        return fallback;
    }
    private void put(Intent action,double value) {
        scores.put(action,value+(action==intent?.075:0)-Math.min(.20,visits.getOrDefault(action,0)*.035)+random.nextDouble()*.24);
    }
    public String status() {
        return String.format(Locale.ROOT,"archetype=%s intent=%s aggression=%.2f curiosity=%.2f patience=%.2f caution=%.2f obsession=%.2f confidence=%.2f irritation=%.2f exhaustion=%.2f scores=%s",
                profile,intent,aggression,curiosity,patience,caution,obsession,confidence,irritation,exhaustion,scores);
    }
}
