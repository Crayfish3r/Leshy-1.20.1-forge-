package com.makar.leshy.director;

import com.makar.leshy.horror.CueKind;
import java.util.*;

/** Pure planning rules. No world access, clocks, or network. */
public final class NightmarePolicy {
    public enum Story { VISITOR, COLUMN, PARANOIA, FALSE_CALM, WATCHER, SILENT_NIGHT }
    public enum Act { LEAD, BUILD, CLIMAX, ECHO }
    public record Beat(Act act, int minSeconds, int maxSeconds, List<CueKind> cues) {
        public Beat { cues=List.copyOf(cues); }
    }
    private static Beat beat(Act act,int lo,int hi,CueKind... cues) {return new Beat(act,lo,hi,List.of(cues));}
    public static List<Beat> beats(Story story) {
        return switch(story) {
            case VISITOR -> List.of(beat(Act.LEAD,0,0,CueKind.KNOCK,CueKind.FOOTSTEPS),beat(Act.BUILD,8,17,CueKind.SILHOUETTE,CueKind.WHISPER,CueKind.SILENCE),beat(Act.CLIMAX,10,24,CueKind.BREATH,CueKind.ECHO),beat(Act.ECHO,15,28,CueKind.KNOCK,CueKind.WHISPER));
            case COLUMN -> List.of(beat(Act.LEAD,0,0,CueKind.MIRROR,CueKind.FOOTSTEPS),beat(Act.BUILD,9,20,CueKind.ALLY,CueKind.PERIPHERAL,CueKind.WHISPER),beat(Act.CLIMAX,10,22,CueKind.ECHO,CueKind.SILHOUETTE),beat(Act.ECHO,15,30,CueKind.FOOTSTEPS,CueKind.BREATH));
            case PARANOIA -> List.of(beat(Act.LEAD,0,0,CueKind.WHISPER,CueKind.MIRROR),beat(Act.BUILD,9,19,CueKind.PERIPHERAL,CueKind.ALLY,CueKind.FLICKER),beat(Act.CLIMAX,12,24,CueKind.DOUBLE,CueKind.SILENCE,CueKind.SILHOUETTE),beat(Act.ECHO,15,30,CueKind.BREATH,CueKind.FOOTSTEPS));
            case FALSE_CALM -> List.of(beat(Act.LEAD,0,0,CueKind.ECHO,CueKind.BREATH),beat(Act.BUILD,12,22,CueKind.SILENCE,CueKind.FLICKER),beat(Act.CLIMAX,18,32,CueKind.PERIPHERAL,CueKind.FOOTSTEPS),beat(Act.ECHO,20,35,CueKind.WHISPER,CueKind.KNOCK));
            case WATCHER -> List.of(beat(Act.LEAD,0,0,CueKind.SILHOUETTE,CueKind.PERIPHERAL),beat(Act.BUILD,12,22,CueKind.FOOTSTEPS,CueKind.BREATH),beat(Act.CLIMAX,12,24,CueKind.SILHOUETTE,CueKind.MIRROR));
            case SILENT_NIGHT -> List.of(beat(Act.LEAD,0,0,CueKind.SILENCE,CueKind.WHISPER),beat(Act.BUILD,15,35,CueKind.KNOCK,CueKind.PERIPHERAL));
        };
    }
    public static boolean physical(Story story) {return story==Story.VISITOR||story==Story.COLUMN||story==Story.FALSE_CALM||story==Story.WATCHER;}
    public static boolean shared(CueKind cue) {return cue==CueKind.KNOCK||cue==CueKind.FOOTSTEPS||cue==CueKind.WHISPER||cue==CueKind.BREATH||cue==CueKind.ECHO;}
    public static double tension(double old,double pressure,boolean engaged) {
        return DirectorPolicy.approach(old,DirectorPolicy.clamp(pressure*.62+(engaged?24:0)),1.0,2.4);
    }
    public static double fatigue(double old,boolean engaged) {return Math.max(0,old-(engaged?.10:.55));}
    public static double weight(double base,double tension,double fatigue) {return base*(.65+tension/140)*Math.max(.15,1-fatigue/100);}
    public static Story choose(Random rng,double tension,double fatigue,int group,DirectorPolicy.Mood mood,Collection<Story> personal,Collection<Story> global) {
        Story[] all=Story.values();double[] weights=new double[all.length];double sum=0;
        for(int i=0;i<all.length;i++) {
            Story s=all[i];double w=switch(s) {
                case VISITOR -> 1.15+tension/85;
                case COLUMN -> group>=2?2.8:.0;
                case PARANOIA -> 1.2+tension/130;
                case FALSE_CALM -> .5+tension/75;
                case WATCHER -> 1.5;
                case SILENT_NIGHT -> .8+fatigue/23+(mood==DirectorPolicy.Mood.QUIET?2.0:0);
            };
            if(personal.contains(s)) w*=.08;
            if(global.contains(s)) w*=.32;
            if(mood==DirectorPolicy.Mood.QUIET && physical(s)) w*=.45;
            weights[i]=w;sum+=w;
        }
        double roll=rng.nextDouble()*sum;
        for(int i=0;i<all.length;i++) {roll-=weights[i];if(roll<0)return all[i];}
        return Story.SILENT_NIGHT;
    }
    public static List<CueKind> order(Random rng,List<CueKind> options,Collection<CueKind> recent) {
        ArrayList<CueKind> result=new ArrayList<>(options);Collections.shuffle(result,rng);
        result.sort(Comparator.comparing(recent::contains));return result;
    }
    public static boolean escalate(Story s,Random rng,DirectorPolicy.Kind planned,double tension,double fatigue) {
        return physical(s)&&planned!=DirectorPolicy.Kind.ATMOSPHERE&&rng.nextDouble()<Math.max(.12,Math.min(.85,.43+tension/180-fatigue/210));
    }
    public static int delay(Random rng,Beat beat) {return 20*(beat.minSeconds()+rng.nextInt(beat.maxSeconds()-beat.minSeconds()+1));}
    public static <T> void remember(Deque<T> history,T value,int limit) {history.remove(value);history.addLast(value);while(history.size()>limit)history.removeFirst();}
    private NightmarePolicy() {}
}
