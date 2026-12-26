package com.makar.leshy.ai;

import java.util.ArrayList;
import java.util.List;

/** Pure geometry; collision and world permission checks belong to the caller. */
public final class TraversalGeometry {
    private TraversalGeometry() {}
    public record Point(double x,double y,double z) {
        public Point add(double dx,double dy,double dz) {return new Point(x+dx,y+dy,z+dz);}
        public Point lerp(Point b,double t) {return new Point(x+(b.x-x)*t,y+(b.y-y)*t,z+(b.z-z)*t);}
        public double distance(Point b) {return Math.sqrt((x-b.x)*(x-b.x)+(y-b.y)*(y-b.y)+(z-b.z)*(z-b.z));}
    }
    public static List<Point> arc(Point start,Point end,double apex,double speed) {
        if(!Double.isFinite(apex) || apex<0 || speed<=0 || !Double.isFinite(speed)) throw new IllegalArgumentException();
        int n=Math.max(2,(int)Math.ceil((start.distance(end)+2*apex)/speed));
        if(n>100) throw new IllegalArgumentException("arc too long");
        var out=new ArrayList<Point>(n);
        for(int i=1;i<=n;i++) {double t=(double)i/n;out.add(start.lerp(end,t).add(0,4*apex*t*(1-t),0));}
        return List.copyOf(out);
    }
    public static List<Point> mantle(Point start,Point end,double riseSpeed,double crossSpeed) {
        if(riseSpeed<=0 || crossSpeed<=0) throw new IllegalArgumentException();
        return vault(start,end,Math.max(start.y,end.y)+.08,riseSpeed,crossSpeed);
    }
    public static List<Point> vault(Point start,Point end,double top,double riseSpeed,double crossSpeed) {
        if(!Double.isFinite(top)||top<Math.max(start.y,end.y)||riseSpeed<=0||crossSpeed<=0)throw new IllegalArgumentException();
        var out=new ArrayList<Point>();
        Point high=new Point(start.x,top,start.z), over=new Point(end.x,top,end.z);
        line(out,start,high,riseSpeed);line(out,high,over,crossSpeed);line(out,over,end,riseSpeed);
        return List.copyOf(out);
    }
    private static void line(List<Point> out,Point a,Point b,double speed) {
        int n=Math.max(1,(int)Math.ceil(a.distance(b)/speed));
        if(n>100)throw new IllegalArgumentException("segment too long");
        for(int i=1;i<=n;i++)out.add(a.lerp(b,(double)i/n));
    }
}
