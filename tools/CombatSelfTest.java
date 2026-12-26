import com.makar.leshy.ai.CombatPolicy;
import com.makar.leshy.ai.CombatPolicy.Attack;
import java.util.Random;
import java.util.EnumMap;
public class CombatSelfTest {
    private static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    public static void main(String[] args) {
        var rng=new Random(537);int n=0;
        var counts=new EnumMap<Attack,Integer>(Attack.class);
        for(Attack a:Attack.values()) {
            check(a.first>0 && a.first<a.duration,"first strike");
            check(a.second==0 || a.second>=a.first+10 && a.second<a.duration,"combo timing");
            check(a.startRange>=a.hitRange && a.recovery>0,"attack range/recovery");
            check(!CombatPolicy.canStart(a,1,false,false,true),"no occluded attack");
            check(!CombatPolicy.canStart(a,1,true,true,true),"no suppressed attack");
            check(!CombatPolicy.canStart(a,Double.NaN,true,false,true),"nonfinite distance");
        }
        for(int i=0;i<20000;i++) {
            double d=rng.nextDouble()*9;boolean mobile=rng.nextBoolean();
            Attack prev=Attack.values()[rng.nextInt(4)];
            Attack a=CombatPolicy.choose(d,mobile,rng.nextBoolean(),rng.nextBoolean(),prev,rng);
            if(a!=null){check(CombatPolicy.canStart(a,d,true,false,mobile),"invalid selection");counts.merge(a,1,Integer::sum);}
            else {for(Attack candidate:Attack.values())check(!CombatPolicy.canStart(candidate,d,true,false,mobile),"missed available action");}
            check(CombatPolicy.speed(1.6875,.5,1.35,true)<CombatPolicy.speed(1.6875,1,1.35,true),"light slowdown");
            check(CombatPolicy.speed(1.6875,1,1.35,true)>CombatPolicy.speed(1.6875,1,1.35,false),"burst speed");n++;
        }
        check(counts.size()==4,"all attacks exercised");
        System.out.println("PASS "+n+" seeded attack decisions / range & suppression / burst speed: "+counts);
    }
}
