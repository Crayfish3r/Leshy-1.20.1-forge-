import com.makar.leshy.ai.PursuitPolicy;
import com.makar.leshy.horror.CueKind;
import java.util.Random;

public final class PursuitSelfTest {
    static int checks;
    static void check(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
    public static void main(String[] args) {
        long lost=1000;
        for(int i=0;i<1200;i++) check(!PursuitPolicy.lossExpired(false,lost,lost+i,60),"minute of search");
        check(PursuitPolicy.lossExpired(false,lost,lost+1200,60),"minute expires");
        check(!PursuitPolicy.lossExpired(true,lost,lost+5000,60),"reacquired target");
        check(!PursuitPolicy.lossExpired(false,-1,5000,60),"no lost tick");
        for(int i=0;i<1361;i++)check(PursuitPolicy.retainClue(lost,lost+i,60),"retain evidence");
        check(!PursuitPolicy.retainClue(lost,lost+1361,60),"bounded retention");
        check(!PursuitPolicy.totalExpired(lost,lost+4199,120,60),"bounded total duration");
        check(PursuitPolicy.totalExpired(lost,lost+4200,120,60),"hard encounter limit");
        check(!PursuitPolicy.escaped(72*72,72),"escape boundary inclusive");
        check(PursuitPolicy.escaped(72*72+.01,72),"escape beyond range");
        check(PursuitPolicy.escaped(Double.NaN,72),"invalid distance");
        Random r=new Random(600);
        for(int i=0;i<10000;i++) {
            double radius=PursuitPolicy.searchRadius(i);
            check(radius>=0&&radius<=16,"search radius");
            int delay=PursuitPolicy.roarDelay(r);
            check(delay>=280&&delay<=440,"roar cooldown");
        }
        check(CueKind.byId(21)==CueKind.CREATURE_BREATH,"positional breath cue ID");
        check(CueKind.byId(22)==CueKind.CREATURE_CRAWL && CueKind.byId(23)==CueKind.CREATURE_CLIMB,"traversal cue IDs");
        check(CueKind.CREATURE_BREATH.creature() && CueKind.CREATURE_CRAWL.creature() && CueKind.CREATURE_CLIMB.creature(),"creature cues");
        for(int i=0;i<20;i++)check(CueKind.byId(i).id==i,"unchanged old ID");
        System.out.println("PASS "+checks+" pursuit checks");
    }
}
