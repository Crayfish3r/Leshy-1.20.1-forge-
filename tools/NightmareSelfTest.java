import com.makar.leshy.director.*;
import com.makar.leshy.horror.CueKind;
import java.util.*;

/** Run with javac --release 17 (see NIGHTMARE-0.5.6.md). */
public class NightmareSelfTest {
    private static int checks;
    private static void check(boolean ok,String msg) {checks++;if(!ok)throw new AssertionError(msg);}
    public static void main(String[] args) {
        Random rng=new Random(5637);
        for(var story:NightmarePolicy.Story.values()) {
            var beats=NightmarePolicy.beats(story);
            check(beats.size()>=2 && beats.size()<=4,"size");
            check(beats.get(0).act()==NightmarePolicy.Act.LEAD,"first act");
            check(beats.stream().anyMatch(b->b.act()==NightmarePolicy.Act.CLIMAX) || !NightmarePolicy.physical(story),"physical climax");
            for(var beat:beats) for(int i=0;i<200;i++) {
                int delay=NightmarePolicy.delay(rng,beat);
                check(delay>=20*beat.minSeconds() && delay<=20*beat.maxSeconds(),"delay range");
                check(beat.cues().stream().noneMatch(k->k==CueKind.CLEAR || k==CueKind.STING || k.creature()),"only atmospheric cues");
                var order=NightmarePolicy.order(rng,beat.cues(),List.of(beat.cues().get(0)));
                check(new HashSet<>(order).equals(new HashSet<>(beat.cues())),"no lost options");
                if(order.size()>1)check(order.get(order.size()-1)==beat.cues().get(0),"recent cue sorted last");
            }
        }
        for(int i=0;i<20000;i++) {
            double p=rng.nextDouble()*100, old=rng.nextDouble()*100;
            double t=NightmarePolicy.tension(old,p,rng.nextBoolean());
            double f=NightmarePolicy.fatigue(old,rng.nextBoolean());
            check(t>=0&&t<=100&&f>=0&&f<=old,"bounded tension and fatigue");
            check(NightmarePolicy.weight(10,p,old)>0,"positive weight");
            var mood=DirectorPolicy.Mood.values()[i%3];
            var solo=NightmarePolicy.choose(rng,p,old,1,mood,List.of(),List.of());
            check(solo!=NightmarePolicy.Story.COLUMN,"no solo column");
            check(!NightmarePolicy.escalate(solo,rng,DirectorPolicy.Kind.ATMOSPHERE,p,old),"no invented physical climax");
            check(!NightmarePolicy.escalate(NightmarePolicy.Story.PARANOIA,rng,DirectorPolicy.Kind.HUNT,p,old),"nonphysical story cannot hunt");
        }
        int a=0,b=0;
        Random x=new Random(1),y=new Random(1);
        for(int i=0;i<15000;i++) {
            if(NightmarePolicy.choose(x,60,10,3,DirectorPolicy.Mood.NORMAL,List.of(),List.of())==NightmarePolicy.Story.COLUMN)a++;
            if(NightmarePolicy.choose(y,60,10,3,DirectorPolicy.Mood.NORMAL,List.of(NightmarePolicy.Story.COLUMN),List.of(NightmarePolicy.Story.COLUMN))==NightmarePolicy.Story.COLUMN)b++;
        }
        check(b<a/10,"novelty penalty: "+a+" vs "+b);
        var deque=new ArrayDeque<Integer>();for(int i=0;i<500;i++) {NightmarePolicy.remember(deque,i%17,4);check(deque.size()<=4&&new HashSet<>(deque).size()==deque.size(),"bounded unique history");}
        check(NightmarePolicy.tension(80,0,false)<80,"release");
        check(NightmarePolicy.fatigue(80,false)<NightmarePolicy.fatigue(80,true),"recovery during rest");
        System.out.println("PASS "+checks+" assertions; novelty sample "+a+" -> "+b+" / 15000");
    }
}
