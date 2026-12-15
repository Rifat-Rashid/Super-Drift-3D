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
    private float fixedYaw, fixedPitch, hoverSkyYaw, hoverSkyPitch;
    float skyYaw, skyPitch, aspect;
    private int lastMode = -1, lastReset;

    private static float angle(float radians) {
        return (float)atan2(sin(radians),cos(radians));
    }

    void reset(){ lastMode=-1;dist=3000;clock=fixedYaw=fixedPitch=skyYaw=skyPitch=0; }

    float depth(float x,float y,float z) {
        return (x-eye.x)*forward.x+(y-eye.y)*forward.y+(z-eye.z)*forward.z;
    }

    void update(Race race, int mode, float dt, float aspect) {
        update(race,race.player,mode,dt,aspect,false);
    }

    void update(Race race, Race.Pose car, int mode, float dt, float aspect, boolean smooth) {
        this.aspect=aspect;
        target.set(car.x, car.y, car.z);
        float cp = (float)cos(car.pitch);
        forward.set((float)sin(car.yaw)*cp,(float)sin(car.pitch),(float)cos(car.yaw)*cp);
        float tilt=race.attractMode ? 0 : car.pitch*.5f;
        // A reset can move the car right through the old camera position.
        // Start the chase behind the new heading before applying follow lag.
        boolean recovered=lastMode>=0 && mode==0 && lastReset!=race.player.resetCount;
        lastReset=race.player.resetCount;
        // Keep the fixed chase pose when switching back to hover, as in changeCamType.
        if (recovered || lastMode<0 || eye.dst2(target) > 10000f*10000f || (lastMode==1 && mode==0)) {
            eye.set(target).mulAdd(forward, -1000);
            skyYaw = yaw = car.yaw;
            skyPitch = pitch = car.pitch;
            if (recovered) {
                eye.y+=400;
                skyPitch=pitch=(float)atan2(target.y-eye.y,1000*cp);
            }
            if (lastMode != -1) dist = 1000;
        }
        if (mode==1 && lastMode!=1) {
            hoverSkyYaw=skyYaw; hoverSkyPitch=skyPitch;
            skyPitch+=.5f;
        }
        if (lastMode==1 && mode==2) {
            skyYaw=hoverSkyYaw; skyPitch=hoverSkyPitch;
        }
        lastMode=mode;
        if (mode == 1) {
            eye.set(target).add(0,100,0);
        } else if (mode == 2) {
            // Hover.fixedChase2 lifts only world Y, by target.yAxis.y * 250.
            eye.set(target).mulAdd(forward,-1000).add(0,250*cp*abs((float)cos(car.roll)),0);
            yaw = car.yaw;
            pitch = (float)atan2(target.y-eye.y,1000*cp) + tilt;
        }
        clock += dt * 60;
        while (clock >= 1 || (smooth && clock>0)) {
            float step=min(1,clock);
            clock-=step;
            if (mode == 0) {
                float oldYaw=yaw,oldPitch=pitch;
                hover(race,car.pitch,step);
                skyYaw+=angle(yaw-oldYaw);
                skyPitch+=pitch-oldPitch;
            } else if (mode == 1) {
                // Camera3D.inside adds the change in camera angles to the
                // panorama. Its existing offset survives a change of view.
                float turn=angle(car.yaw-yaw)*gain(.3f,step);
                float rise=(car.pitch+tilt-pitch)*gain(.1f,step);
                yaw+=turn; pitch+=rise;
                skyYaw+=turn; skyPitch+=rise;
            } else {
                float limit=.12f*step;
                float turn=max(-limit,min(limit,angle(yaw-fixedYaw)*gain(.5f,step)));
                float rise=(pitch-fixedPitch)*gain(.1f,step);
                fixedYaw+=turn; fixedPitch+=rise;
                skyYaw+=turn; skyPitch+=rise;
            }
        }
        if (mode==0) {
            // Leave extra room below the target for the rear bumper on steep
            // climbs, particularly the glass ramp above Coastal City.
            float dx=target.x-eye.x, dz=target.z-eye.z;
            float centre=(float)atan2(target.y-eye.y,hypot(dx,dz));
            float turn=angle((float)atan2(dx,dz)-yaw);
            float correction=turn-max(-.42f,min(.42f,turn));
            float rise=max(centre-.245f,min(centre+.10f,pitch))-pitch;
            yaw+=correction; skyYaw+=correction;
            pitch+=rise; skyPitch+=rise;
        }
        // The inside view uses the car's axes immediately, even while the sky eases.
        float viewYaw=mode==1 ? car.yaw : yaw;
        if (mode!=1) {
            cp = (float)cos(pitch);
            forward.set((float)sin(yaw)*cp, (float)sin(pitch), (float)cos(yaw)*cp);
        }
        right.set((float)cos(viewYaw),0,(float)-sin(viewYaw));
        up.set(forward).crs(right);
        if (mode == 1) {
            right.rotateRad(forward,-car.roll);
            up.set(forward).crs(right);
        }
        view.setToLookAt(forward, up).translate(-eye.x, -eye.y, -eye.z);
        projection.setToProjection(100,50000,50,aspect);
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
