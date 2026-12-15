package com.genius.superdrift3d;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import static java.lang.Math.*;

/** Hover.hover, fixedChase2 and Camera3D.inside in the game's +Z-forward space. */
final class ChaseCamera {
    final Vector3 eye = new Vector3(), right = new Vector3(), up = new Vector3();
    final Matrix4 projection = new Matrix4();
    private final Matrix4 view = new Matrix4();
    private final Vector3 target = new Vector3(), forward = new Vector3();
    private final float[] from = new float[3], to = new float[3];
    private float dist = 3000, clock, yaw, pitch;
    float skyYaw, skyPitch;
    private int lastMode = -1;

    private static float angle(float radians) {
        return (float)atan2(sin(radians),cos(radians));
    }

    void reset(){ lastMode=-1;dist=3000;clock=0; }

    void update(Race race, int mode, float dt, float aspect) {
        update(race,race.player,mode,dt,aspect,false);
    }

    void update(Race race, Race.Pose car, int mode, float dt, float aspect, boolean smooth) {
        target.set(car.x, car.y, car.z);
        float cp = (float)cos(car.pitch);
        forward.set((float)sin(car.yaw)*cp,(float)sin(car.pitch),(float)cos(car.yaw)*cp);
        boolean change = lastMode != mode;
        if (change || eye.dst2(target) > 10000f*10000f) {
            eye.set(target).mulAdd(forward, -1000);
            yaw = car.yaw;
            pitch = car.pitch;
            if (lastMode != -1) dist = 1000;
            lastMode = mode;
        }
        clock += dt * 60;
        while (clock >= 1 || (smooth && clock>0)) {
            float step=min(1,clock);
            clock-=step;
            if (mode == 0) hover(race,car.pitch,step);
        }
        if (mode == 1) {
            eye.set(target).add(0,100,0);
            yaw = car.yaw;
            pitch = car.pitch;
        } else if (mode == 2) {
            eye.set(target).mulAdd(forward,-1000).add(0,250 * cp,0);
            yaw = car.yaw;
            pitch = (float)atan2(target.y-eye.y,1000*cp) + (race.attractMode ? 0 : car.pitch*.5f);
        }
        if (mode!=1) {
            // Extreme grades otherwise put the roof at the bottom of the viewport.
            // Retain the original follow dynamics within this framing limit.
            float dx=target.x-eye.x, dz=target.z-eye.z;
            float centre=(float)atan2(target.y-eye.y,hypot(dx,dz));
            pitch=max(centre-.16f,min(centre+.05f,pitch));
            float heading=angle((float)atan2(dx,dz)-yaw);
            yaw+=heading-max(-.28f,min(.28f,heading));
        }
        skyYaw += angle(yaw-skyYaw);
        skyPitch = pitch + (mode == 1 ? .5f : 0);
        cp = (float)cos(pitch);
        forward.set((float)sin(yaw)*cp, (float)sin(pitch), (float)cos(yaw)*cp);
        right.set((float)cos(yaw),0,(float)-sin(yaw));
        up.set(forward).crs(right);
        if (mode == 1) {
            right.rotateRad(forward,-car.roll);
            up.set(forward).crs(right);
        }
        view.setToLookAt(forward, up).translate(-eye.x, -eye.y, -eye.z);
        projection.setToProjection(30,50000,50,aspect);
        // libGDX's -Z-forward camera flips X when looking along positive Z.
        projection.val[Matrix4.M00] *= -1;
        projection.mul(view);
    }

    // Convert a 60 Hz follow gain into its equivalent over a fractional frame.
    private static float gain(float amount,float step) {
        return step==1?amount:1-(float)pow(1-amount,step);
    }
    private void hover(Race race,float carPitch,float step) {
        dist += (1000-dist)*gain(.05f,step);
        float dx = target.x-eye.x, dy = target.y-eye.y, dz = target.z-eye.z;
        float horizontal = max(.01f,(float)sqrt(dx*dx+dz*dz));
        float aim = (float)atan2(dy,horizontal) + (race.attractMode ? 0 : carPitch*.5f);
        float limit=.12f*step;
        yaw += max(-limit,min(limit,gain(.3f,step)*angle((float)atan2(dx,dz)-yaw)));
        pitch += (aim-pitch)*gain(.1f,step);
        float follow=gain(.97f,step);
        float vx = (dx-dx*dist/horizontal)*follow;
        float vz = (dz-dz*dist/horizontal)*follow;
        float vy = (dy-dy*dist/(float)sqrt(dy*dy+horizontal*horizontal)+45)*gain(.485f,step);
        float k = min(1,900*step/(float)sqrt(vx*vx+vy*vy+vz*vz));
        from[0]=eye.x; from[1]=eye.y; from[2]=eye.z;
        to[0]=eye.x+vx*k; to[1]=eye.y+vy*k; to[2]=eye.z+vz*k;
        race.moveCamera(from,to,100);
        eye.set(to[0],max(target.y,to[1]),to[2]);
    }
}
