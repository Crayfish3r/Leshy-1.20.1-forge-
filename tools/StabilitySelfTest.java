import com.makar.leshy.ai.*;
import com.makar.leshy.ai.UtilityBrain.*;
import com.makar.leshy.resistance.*;
import com.makar.leshy.director.*;
import java.util.*;

public class StabilitySelfTest {
    private static int checks;
    private static void check(boolean ok,String label) {checks++; if(!ok)throw new AssertionError(label);}
    public static void main(String[] args) {
        check(StabilityPolicy.movementSamples(Double.NaN,0,0)==0,"nonfinite motion");
        check(StabilityPolicy.movementSamples(0,Double.POSITIVE_INFINITY,0)==0,"nonfinite motion");
        check(StabilityPolicy.movementSamples(13,0,0)==0,"oversized movement");
        check(StabilityPolicy.movementSamples(12,0,0)==24,"max movement probes");
        check(StabilityPolicy.movementSamples(0,0,0)==1,"stationary movement");
        check(!StabilityPolicy.reuseRoute(0,35),"stale progress");
        check(!StabilityPolicy.reuseRoute(3,0),"goal changed");
        check(!StabilityPolicy.reuseRoute(0,-1),"clock rewind");
        check(StabilityPolicy.reuseRoute(2,34),"valid route reuse");
        check(StabilityPolicy.segmentSamples(1.21)==0,"oversized traversal step");
        check(StabilityPolicy.segmentSamples(Double.NaN)==0,"invalid traversal step");
        check(StabilityPolicy.segmentSamples(1.2)==10,"maximum traversal step");
        Random rng=new Random(570);
        for(int i=0;i<20000;i++) {
            double x=rng.nextDouble()*30-15,y=rng.nextDouble()*30-15,z=rng.nextDouble()*30-15;
            double length=Math.sqrt(x*x+y*y+z*z);int n=StabilityPolicy.movementSamples(x,y,z);
            check(length>12?n==0:n>=1&&n<=24&&length/n<=.500000001,"bounded swept probes");
            double step=rng.nextDouble()*1.5;int probes=StabilityPolicy.segmentSamples(step);
            check(step>1.2?probes==0:probes>=1&&probes<=10&&step/probes<=.120000001,"bounded traversal probes");
            double goal=rng.nextDouble()*5;long ago=rng.nextInt(60)-5;
            check(StabilityPolicy.reuseRoute(goal,ago)==(goal<=2&&ago>=0&&ago<35),"reuse gates");
        }
        for(var archetype:Archetype.values()) {
            UtilityBrain brain=new UtilityBrain(archetype,rng);
            for(int i=0;i<3000;i++) {
                boolean hunt=rng.nextBoolean(),visible=rng.nextBoolean(),blocked=rng.nextBoolean(),remembered=rng.nextBoolean(),moving=rng.nextBoolean(),watched=rng.nextBoolean();
                Context c=new Context(rng.nextDouble()*64,visible,watched,rng.nextInt(5),rng.nextDouble(),rng.nextDouble(),rng.nextDouble(),hunt,rng.nextBoolean(),rng.nextDouble(),blocked,remembered,moving);
                brain.update(c,2,brain.intent()==Intent.CHASE);
                Intent result=brain.choose(c,Set.of());
                check(result!=Intent.CHASE&&result!=Intent.REVEAL||hunt&&visible&&!blocked,"no forbidden aggression");
                check(result!=Intent.AMBUSH&&result!=Intent.INTERCEPT||hunt&&remembered&&!blocked,"no forbidden ambush");
                check(result!=Intent.SEARCH||remembered&&!visible,"search requires clue");
                check(result!=Intent.PHASE&&result!=Intent.SHIFT&&result!=Intent.DOUBLE&&result!=Intent.FEINT&&result!=Intent.ECHO,"no unavailable abilities");
                brain.commit(result);
            }
        }
        ResistanceMeter meter=new ResistanceMeter();
        for(int i=0;i<10000;i++) {
            meter.advance(.25,rng.nextDouble()*3,rng.nextDouble()*3,rng.nextBoolean(),14,18,8,1.6);
            check(meter.pressure()>=0&&meter.pressure()<=100,"bounded pressure");
            if(i%20==0)meter.clear();
        }
        check(BeamGeometry.strength(3,-1,24,25,2)==0,"no backward beam");
        check(BeamGeometry.strength(24,1,24,25,2)==0,"no out-of-range beam");
        check(NightPhase.at(23999).permitsHunt()&&!NightPhase.at(24000).permitsHunt(),"dawn ends hunt");
        System.out.println("PASS "+checks+" stability assertions (pure Java, not Minecraft runtime)");
    }
}
