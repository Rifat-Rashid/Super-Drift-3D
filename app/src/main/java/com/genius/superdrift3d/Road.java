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
        double from, to;
        boolean processed;
        Face(V a,V b,V c) {
            this.a=a; this.b=b; this.c=c;
            n=new V().cross(new V().sub(b,a),new V().sub(c,b)).unit();
            d=n.dot(a);
        }

        // SAT in XZ. Cell bounds test the two grid axes, then the triangle edges.
        boolean overlaps(double x,double z) {
            return max(a.x,max(b.x,c.x))>=x && min(a.x,min(b.x,c.x))<=x+SIZE &&
                    max(a.z,max(b.z,c.z))>=z && min(a.z,min(b.z,c.z))<=z+SIZE &&
                    onAxis(a,b,c,x,z) && onAxis(b,c,a,x,z) && onAxis(c,a,b,x,z);
        }
        private static boolean onAxis(V a,V b,V c,double x,double z) {
            double nx=a.z-b.z,nz=b.x-a.x;
            double tip=nx*(c.x-a.x)+nz*(c.z-a.z);
            double middle=nx*(x+SIZE*.5-a.x)+nz*(z+SIZE*.5-a.z);
            double span=(abs(nx)+abs(nz))*SIZE*.5;
            return middle-span<=max(0,tip) && middle+span>=min(0,tip);
        }
    }
    private static final int SIZE=4500, STRIDE=160;
    private static final class Cell {
        final java.util.ArrayList<Face> faces=new java.util.ArrayList<>();
    }
    private final Cell[] grid=new Cell[STRIDE*STRIDE], nodes=new Cell[4];
    private Face[] pending=new Face[0];
    private int count;
    // The ninth grid query revisits south instead of west. Object timestamps
    // prevent a second impact when both queries reach the same car.
    static boolean checksNeighbor(V current,V other) {
        int dx=cell(other.x)-cell(current.x),dz=cell(other.z)-cell(current.z);
        return abs(dx)<=1 && abs(dz)<=1 && !(dx==-1 && dz==0);
    }

    private static int cell(double p) {
        // AS3 truncates toward zero and decrements even exact negative multiples.
        return STRIDE/2+(int)(p/SIZE)-(p<0 ? 1 : 0);
    }
    private Cell lookup(int x,int z) {
        return x<0 || z<0 || x>=STRIDE || z>=STRIDE ? null : grid[x*STRIDE+z];
    }

    void include(CourseMesh mesh) {
        float[] xyz=mesh.xyz;
        V[] v=new V[xyz.length/3];
        for (int i=0,j=0;i<v.length;i++,j+=3)
            v[i]=new V((double)mesh.x+xyz[j],(double)mesh.y+xyz[j+1],(double)mesh.z+xyz[j+2]);
        int[] indices=mesh.indices;
        int capacity=pending.length;
        for (int i=0;i<indices.length;i+=3) {
            V a=v[indices[i]], b=v[indices[i+1]], c=v[indices[i+2]];
            Face f=new Face(a,b,c);
            if (f.n.dot(f.n)<0.5) continue;
            int xmin=cell((int)min(a.x,min(b.x,c.x))), xmax=STRIDE/2+(int)max(a.x,max(b.x,c.x))/SIZE;
            int zmin=cell((int)min(a.z,min(b.z,c.z))), zmax=STRIDE/2+(int)max(a.z,max(b.z,c.z))/SIZE;
            for (int x=xmin;x<=xmax;x++) for (int z=zmin;z<=zmax;z++) {
                if (!f.overlaps((x-STRIDE/2)*SIZE,(z-STRIDE/2)*SIZE)) continue;
                int k=x*STRIDE+z;
                if (grid[k]==null) grid[k]=new Cell();
                grid[k].faces.add(f);
                capacity=max(capacity,4*(grid[k].faces.size()+1));
            }
        }
        if (capacity>pending.length) pending=new Face[capacity];
    }

    /** RayPolygon.polygonIntersect, including both endpoints and either winding. */
    static final class Ray {
        final V hit=new V();
        private final V dir=new V(),offset=new V(),edge=new V(),cross=new V();

        boolean intersects(V a,V b,V c,V n,V from,V to) {
            double approach=dir.sub(to,from).dot(n);
            if (abs(approach)<1e-8) return false;
            double t=-offset.sub(from,a).dot(n)/approach;
            if (t<0) return false;
            hit.set(from).add(dir,t);
            return hit.distance2(from)<=dir.dot(dir) &&
                    inside(a,b,n) && inside(b,c,n) && inside(c,a,n);
        }
        private boolean inside(V a,V b,V n) {
            return cross.cross(offset.sub(hit,a),edge.sub(b,a)).dot(n)<=0;
        }
    }

    private final V start=new V(), delta=new V(), dest=new V(), normal=new V(), plane=new V(),
            edge=new V(), offset=new V(), candidate=new V(), nearest=new V();
    private final Ray ray=new Ray();
    private double edgeDistance,hitPlane;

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

    private boolean intersect(Face f,double radius) {
        // Fast mode keeps the initial plane distances across all slide iterations.
        if (f.from<=radius) plane.set(start).add(f.n,-f.from);
        else plane.set(start).add(delta,(f.from-radius)/(f.from-f.to)).add(f.n,-radius);
        edgeDistance=Double.MAX_VALUE;
        if (outside(f.a,f.b,f.n) | outside(f.b,f.c,f.n) | outside(f.c,f.a,f.n)) {
            offset.sub(start,nearest);
            double along=-offset.dot(delta);
            if (along<0) return false;
            double speed=delta.length();
            along/=speed;
            double disc=radius*radius-offset.dot(offset)+along*along;
            if (disc<=radius*12 || along-sqrt(disc)>=speed) return false;
            normal.set(offset).unit();
            plane.set(nearest);
            hitPlane=normal.dot(nearest);
        } else {
            normal.set(f.n);
            hitPlane=f.d;
        }
        return true;
    }

    private boolean still() {
        return abs(delta.x)<.01 && abs(delta.y)<.01 && abs(delta.z)<.01;
    }

    // SphereCollider.compilePolygons promotes the most negative facing value,
    // appending that winner after each node. collisionGet consumes in reverse.
    private void compile(V at,double radius) {
        int n=0;
        for (int x=cell(at.x-radius),endX=cell(at.x+radius);x<=endX;x++)
            for (int z=cell(at.z-radius),endZ=cell(at.z+radius);z<=endZ;z++) {
                Cell node=lookup(x,z);
                if (node!=null) n++;
                if (n>0) nodes[n-1]=node; // updateSoftWheel assigns even for empty nodes
            }
        count=0;
        Face best=null;
        double facing=Double.MAX_VALUE;
        for (int i=0;i<n;i++) {
            Cell node=nodes[i];
            if (node!=null) for (int j=0;j<node.faces.size();j++) {
                Face f=node.faces.get(j);
                f.from=start.dot(f.n)-f.d;
                f.to=dest.dot(f.n)-f.d;
                if (f.from<=0 || f.to>radius) continue;
                f.processed=false;
                double approach=delta.dot(f.n);
                if (approach<facing) {
                    if (best!=null) pending[count++]=best;
                    best=f;
                    facing=approach;
                } else pending[count++]=f;
            }
            if (best!=null) pending[count++]=best;
        }
    }

    private void slide(V at,double radius,Wheel wheel) {
        compile(at,radius);
        int hits=0;
        while (count>0 && hits<5) {
            Face f=pending[--count];
            if (f.processed) continue;
            f.processed=true;
            if (!intersect(f,radius)) continue;
            hits++;
            if (wheel!=null) {
                if (normal.y>.5) wheel.road=true; else wheel.wall=true;
            }
            // applyWallFriction changes the old velocity, which Flash replaces
            // with target minus position once the slide is complete.
            dest.add(normal,radius+.01+hitPlane-dest.x*normal.x-dest.y*normal.y-dest.z*normal.z);
            start.set(plane).add(normal,radius+.01);
            delta.sub(dest,start);
            if (still()) break;
        }
    }

    void move(Wheel w) {
        if (lookup(cell(w.x),cell(w.z))==null) return;
        w.road=w.wall=false;
        start.set(w);
        delta.set(w.vel);
        if (still()) return;
        dest.set(w).add(delta,1);
        slide(start,50,w);
        w.vel.sub(dest,w);
        w.set(dest);
    }

    // A few uphill reset points place a horizontal axle inside the pavement.
    // Search only one tyre diameter either side, so a bridge above the road
    // cannot pull the car onto another level.
    double resetLift(Wheel w) {
        Cell cell=lookup(cell(w.x),cell(w.z));
        if (cell==null) return 0;
        start.set(w.x,w.y+100,w.z);
        dest.set(w.x,w.y-100,w.z);
        double lift=0;
        for (Face f:cell.faces) {
            if (f.n.y>.5 && ray.intersects(f.a,f.b,f.c,f.n,start,dest))
                lift=max(lift,ray.hit.y+50.01/f.n.y-w.y);
        }
        return lift;
    }

    void clip(float[] from,float[] to,float radius) {
        start.set(from[0],from[1],from[2]);
        dest.set(to[0],to[1],to[2]);
        if (radius<=1) {
            Cell cell=lookup(cell(start.x),cell(start.z));
            if (cell==null) return;
            start.y+=100;
            for (int i=0;i<cell.faces.size();i++) {
                Face f=cell.faces.get(i);
                // Floor probes are for drawing. A projecting wall edge can pull
                // one corner of a car's shadow up above the guardrail.
                if (f.n.y<=.5) continue;
                if (ray.intersects(f.a,f.b,f.c,f.n,start,dest)) {
                    to[1]=(float)ray.hit.y;
                    return;
                }
            }
            return;
        }
        // Camera models query destination cells, wheels query their start cells.
        if (lookup(cell(dest.x),cell(dest.z))==null) return;
        delta.sub(dest,start);
        if (still()) dest.set(start);
        else slide(dest,radius,null);
        to[0]=(float)dest.x; to[1]=(float)dest.y; to[2]=(float)dest.z;
    }
}
