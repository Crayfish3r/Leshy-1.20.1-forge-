package com.makar.leshy.ai;

/** Continuous intersection of a moving body with a static collision box. */
public final class SweptCollision {
    private static final double EPSILON=1e-7;
    private SweptCollision() {}

    public static boolean hits(double x,double y,double z,double dx,double dy,double dz,
                               double minX,double minY,double minZ,double maxX,double maxY,double maxZ) {
        double enter=0, exit=1;
        if(Math.abs(dx)<EPSILON) {
            if(x<=minX+EPSILON || x>=maxX-EPSILON) return false;
        } else {
            double a=(minX+EPSILON-x)/dx, b=(maxX-EPSILON-x)/dx;
            enter=Math.max(enter,Math.min(a,b)); exit=Math.min(exit,Math.max(a,b));
        }
        if(Math.abs(dy)<EPSILON) {
            if(y<=minY+EPSILON || y>=maxY-EPSILON) return false;
        } else {
            double a=(minY+EPSILON-y)/dy, b=(maxY-EPSILON-y)/dy;
            enter=Math.max(enter,Math.min(a,b)); exit=Math.min(exit,Math.max(a,b));
        }
        if(Math.abs(dz)<EPSILON) {
            if(z<=minZ+EPSILON || z>=maxZ-EPSILON) return false;
        } else {
            double a=(minZ+EPSILON-z)/dz, b=(maxZ-EPSILON-z)/dz;
            enter=Math.max(enter,Math.min(a,b)); exit=Math.min(exit,Math.max(a,b));
        }
        return enter<exit;
    }
}
