import com.makar.leshy.horror.*;
import java.util.HashSet;
public class ParanoiaSelfTest {
    public static void main(String[] args) {
        var ids=new HashSet<Integer>();
        for(var k:CueKind.values()) {
            if(!ids.add(k.id) || CueKind.byId(k.id)!=k) throw new AssertionError(k);
            if(k.paranoia() && (k.duration<=0 || k.creature())) throw new AssertionError(k);
        }
        if(ParanoiaPolicy.dread(.9,6000,0)>.101 || ParanoiaPolicy.dread(.9,0,100)!=1) throw new AssertionError("dread");
        int checks=0;
        for(int tick=0;tick<2000;tick++) for(int i=0;i<=100;i++) {
            double p=i/100.0;
            double d=ParanoiaPolicy.dread(p,tick,p*100);
            float f=ParanoiaPolicy.beamFactor(tick,(float)p);
            if(d<0 || d>1 || f<.37999 || f>1 || ParanoiaPolicy.probability(.48,d)>.48 || ParanoiaPolicy.strength(d)<.4499 || ParanoiaPolicy.strength(d)>.8501) throw new AssertionError(tick+" "+i);
            checks++;
        }
        System.out.println("PASS "+checks+" bounds checks; "+ids.size()+" unique cue IDs");
    }
}
