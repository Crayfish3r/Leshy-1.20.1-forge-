import com.makar.leshy.ai.SweptCollision;
import com.makar.leshy.ai.PursuitPolicy;

/** Fast geometry regressions for door lanes, ceiling clearance and real slab heights. */
public final class SweptCollisionSelfTest {
    private record Box(double x0,double y0,double z0,double x1,double y1,double z1) {}
    private static final double HALF=.325;

    private static boolean hit(double x,double y,double z,double dx,double dy,double dz,double height,Box shape) {
        return SweptCollision.hits(x,y,z,dx,dy,dz,shape.x0-HALF,shape.y0-height,shape.z0-HALF,
                shape.x1+HALF,shape.y1,shape.z1+HALF);
    }

    private static void check(boolean value,String name) {
        if(!value) throw new AssertionError(name);
    }

    public static void main(String[] args) {
        Box closed=new Box(0,0,.8125,1,2,1);
        Box left=new Box(0,0,0,.1875,2,1);
        Box right=new Box(.8125,0,2,1,2,3);
        check(hit(.5,0,-.5,0,0,2,1.95,closed),"closed door blocks any centerline");
        check(hit(.5,0,-.5,0,0,2,1.95,left),"centerline clips the 3/16 open leaf");
        check(!hit(.65,0,-.5,0,0,1.83,1.95,left),"offset lane fits first open leaf");
        check(!hit(.65,0,1.34,-.30,0,.32,1.95,left)
                && !hit(.65,0,1.34,-.30,0,.32,1.95,right),"room between doors permits lateral realignment");
        check(!hit(.35,0,1.66,0,0,1.85,1.95,right),"opposite offset fits the second door");

        Box ceiling=new Box(0,1,0,1,2,1);
        check(hit(.5,0,-.4,0,0,1.8,1.95,ceiling),"standing body hits a one-block ceiling");
        check(!hit(.5,0,-.4,0,0,1.8,.80,ceiling),"existing crawl height clears the same ceiling");
        Box slab=new Box(0,0,0,1,.5,1);
        check(!hit(.5,.5,-.4,0,0,1.8,1.95,slab),"surface contact on a slab is allowed");
        check(hit(.5,.49,-.4,0,0,1.8,1.95,slab),"a sweep below the actual slab surface collides");
        check(hit(.5,0,-1,0,0,3,1.95,new Box(0,0,.501,1,2,.503)),"a continuous sweep catches a thin obstacle");
        check(PursuitPolicy.floorError(67,64,true)>0,"stacked rooms cannot share an exact goal");
        check(PursuitPolicy.floorError(64.5,64,true)>0,"a lower half slab is not the observed surface");
        check(!PursuitPolicy.partialFloorProgress(67,67,64,true),"a partial route cannot abandon a confirmed floor");
        check(PursuitPolicy.partialFloorProgress(67,64,65.5,true),"a partial route can make real vertical progress");
        System.out.println("PASS: 14 door, crawl, slab, sweep and goal floor checks");
    }
}
