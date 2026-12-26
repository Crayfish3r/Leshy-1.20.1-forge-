import com.makar.leshy.ai.TraversalGeometry;
import com.makar.leshy.ai.TraversalGeometry.Point;
import java.util.List;
public class TraversalSelfTest {
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void check(Point a,Point b,List<Point> route,double maxStep){
        require(!route.isEmpty()&&route.size()<100,"bounded route");
        require(route.get(route.size()-1).distance(b)<1e-8,"exact landing");
        for(Point p:route){require(a.distance(p)<=maxStep,"bounded step");a=p;}
    }
    public static void main(String[] args){
        int checks=0;
        for(int x=-5;x<=5;x++)for(int z=-5;z<=5;z++)for(int dy=-4;dy<=6;dy++){
            Point a=new Point(.5,64,.5),b=new Point(.5+x,64+dy,.5+z);
            if(a.distance(b)==0)continue;
            for(double apex:new double[]{1.1,1.8,2.5}){check(a,b,TraversalGeometry.arc(a,b,apex,.39),.90);checks++;}
            if(dy>=1){var mantle=TraversalGeometry.mantle(a,b,.24,.26);check(a,b,mantle,.261);
                for(Point point:mantle)if(point.x()!=a.x()||point.z()!=a.z())require(point.y()>=b.y()-.001,"mantle must clear lip before crossing");checks++;}
            if(dy==0){var fence=TraversalGeometry.vault(a,b,65.85,.29,.32);check(a,b,fence,.321);require(fence.stream().anyMatch(p->p.y()>=65.84),"clear fence");checks++;}
        }
        System.out.println("PASS "+checks+" trajectory cases: landing, bounded per-tick displacement, mantle and fence clearance");
    }
}
