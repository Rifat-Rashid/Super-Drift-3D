package com.genius.superdrift3d;

import static java.lang.StrictMath.*;

/** Single-sided swept spheres over the actual collision meshes. World units are the
 * model coordinates after the source's 12x scale. All queries reuse scratch space. */
final class Road {
    static class V {
        double x, y, z;
        V() {}
        V(double x, double y, double z) { set(x,y,z); }
        V set(double x, double y, double z) { this.x=x; this.y=y; this.z=z; return this; }
        V set(V a) { return set(a.x,a.y,a.z); }
        V sub(V a,V b) { return set(a.x-b.x,a.y-b.y,a.z-b.z); }
        V add(V a,double s) { return set(x+a.x*s,y+a.y*s,z+a.z*s); }
        V mul(double s) { return set(x*s,y*s,z*s); }
        double dot(V v) { return x*v.x+y*v.y+z*v.z; }
        double length() { return sqrt(dot(this)); }
        V unit() { double len=length(); return len>1e-9 ? mul(1/len) : this; }
        V cross(V a,V b) { return set(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x); }
        double distance2(V v) {
            double a=x-v.x,b=y-v.y,c=z-v.z;
            return a*a+b*b+c*c;
        }
    }

    static final class Wheel extends V {
        final V vel = new V();
        boolean road, wall;
        double sideForce;
    }

    private static final class Face {
        final V a,b,c,n;
        final double d;
        int visited;
        Face(V a,V b,V c) {
            this.a=a; this.b=b; this.c=c;
            n=new V().cross(new V().sub(b,a),new V().sub(c,a)).unit();
            d=n.dot(a);
        }
    }
    private static final class Cell {
        final Cell next;
        final Face f;
        Cell(Face face, Cell next) { f=face; this.next=next; }
    }
    private static final int STRIDE=160;
    private final Cell[] grid=new Cell[STRIDE*STRIDE];
    private int stamp;
    private static int cell(double p) {
        return max(0,min(STRIDE-1,STRIDE/2+(int)floor(p/4500)));
    }

    void include(CourseMesh mesh) {
        float[] xyz=mesh.xyz;
        V[] v=new V[xyz.length/3];
        for (int i=0,j=0;i<v.length;i++,j+=3)
            v[i]=new V(mesh.x+xyz[j],mesh.y+xyz[j+1],mesh.z+xyz[j+2]);
        int[] indices=mesh.indices;
        for (int i=0;i<indices.length;i+=3) {
            V a=v[indices[i]], b=v[indices[i+1]], c=v[indices[i+2]];
            Face f=new Face(a,b,c);
            if (f.n.dot(f.n)<0.5) continue;
            int xmin=cell(min(a.x,min(b.x,c.x))), xmax=cell(max(a.x,max(b.x,c.x)));
            int zmin=cell(min(a.z,min(b.z,c.z))), zmax=cell(max(a.z,max(b.z,c.z)));
            for (int x=xmin;x<=xmax;x++) for (int z=zmin;z<=zmax;z++) {
                int k=x*STRIDE+z;
                grid[k]=new Cell(f, grid[k]);
            }
        }
    }

    private final V start=new V(), delta=new V(), dest=new V(), normal=new V(), plane=new V(),
            edge=new V(), offset=new V(), candidate=new V(), nearest=new V();
    private double edgeDistance, hitTime, hitPlane;

    private boolean outside(V a,V b,V n) {
        edge.sub(b,a);
        offset.sub(plane,a);
        if (candidate.cross(offset,edge).dot(n)<=0) return false;
        double t=min(1,max(0,offset.dot(edge)/edge.dot(edge)));
        candidate.set(a).add(edge,t);
        double d=candidate.distance2(plane);
        if (d<edgeDistance) { edgeDistance=d; nearest.set(candidate); }
        return true;
    }

    private void intersect(Face f,double radius) {
        double dist=start.dot(f.n)-f.d, approach=delta.dot(f.n);
        if (dist<=0 || dist+approach>radius) return;
        double t=dist>radius ? (radius-dist)/approach : 0;
        if (t>=hitTime) return;
        plane.set(start).add(delta,t).add(f.n,-min(dist,radius));
        edgeDistance=Double.MAX_VALUE;
        // All three edges contribute to the nearest point test.
        if (outside(f.a,f.b,f.n) | outside(f.b,f.c,f.n) | outside(f.c,f.a,f.n)) {
            offset.sub(start,nearest);
            double along=-offset.dot(delta);
            if (along<0) return;
            double speed=delta.length();
            if (speed<1e-9) return;
            along/=speed;
            double disc=radius*radius-offset.dot(offset)+along*along;
            if (disc<=radius*12) return;
            t=max(0,(along-sqrt(disc))/speed);
            if (t>=hitTime || t>1) return;
            normal.set(offset).unit();
            hitPlane=normal.dot(nearest);
        } else {
            normal.set(f.n);
            hitPlane=f.d;
        }
        hitTime=t;
    }

    private boolean sweep(double radius) {
        delta.sub(dest,start);
        hitTime=2;
        int xmin=cell(min(start.x,dest.x)-radius), xmax=cell(max(start.x,dest.x)+radius);
        int zmin=cell(min(start.z,dest.z)-radius), zmax=cell(max(start.z,dest.z)+radius);
        ++stamp;
        for (int x=xmin;x<=xmax;x++) for (int z=zmin;z<=zmax;z++) {
            for (Cell c=grid[x*STRIDE+z]; c!=null; c=c.next) {
                if (c.f.visited==stamp) continue;
                c.f.visited=stamp;
                intersect(c.f,radius);
            }
        }
        return hitTime<=1;
    }

    void move(Wheel w) {
        w.road=w.wall=false;
        start.set(w);
        dest.set(w).add(w.vel,1);
        for (int i=0;i<5 && sweep(50);i++) {
            if (normal.y>0.5) w.road=true; else w.wall=true;
            start.add(delta,hitTime);
            start.add(normal,50.01+hitPlane-start.dot(normal));
            dest.add(normal,50.01+hitPlane-dest.dot(normal));
        }
        w.vel.sub(dest,w);
        w.set(dest);
    }

    void clip(float[] from,float[] to,float radius) {
        start.set(from[0],from[1],from[2]);
        dest.set(to[0],to[1],to[2]);
        // A floor query for a shadow or a petal is a vertical ray, with no slide.
        if (radius<=1) {
            start.y+=100;
            if (sweep(0)) to[1]=(float)(start.y+delta.y*hitTime);
            return;
        }
        // Project the remaining displacement along the contacted surface. Merely
        // stopping at the first impact can pin a moving chase camera to a wall.
        for (int i=0;i<5 && sweep(radius);i++) {
            start.add(delta,hitTime);
            start.add(normal,radius+.01+hitPlane-start.dot(normal));
            dest.add(normal,radius+.01+hitPlane-dest.dot(normal));
        }
        to[0]=(float)dest.x; to[1]=(float)dest.y; to[2]=(float)dest.z;
    }
}
