package com.genius.superdrift3d;

import com.badlogic.gdx.Gdx;
import com.genius.superdrift3d.Road.V;
import com.genius.superdrift3d.Road.Wheel;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Random;
import static java.lang.StrictMath.*;

/** Fixed step game simulation. Call tick once per 10 ms, including during the countdown. */
final class Race {
    interface Source { InputStream open(String path); }

    private final Source source;
    private final Random random;
    private final Road road=new Road();
    private final V[] spline, gates;
    private final int startIndex, length;
    final int course, laps;
    final int[] lapTimes;
    final boolean arcade, expert;
    final Car player, cpu;
    int lap, position, score, timeMs, lapMs;
    boolean started, finished, replaying, attractMode;
    boolean checkpoint, crash, greatDrift, amazingDrift, donuts;
    private int frame, playback;
    private double pendingTicks;
    private int ticksLeft;
    private double skippedMs, displayPhase;
    int replayMs;

    Race(int course, String car, boolean arcade, boolean expert) {
        this(course,car,arcade,expert,path -> Gdx.files.internal(path).read(),new Random());
    }
    private CourseMesh[] parts(String name) {
        return CourseMesh.read(source.open("mesh/"+name+".bin"));
    }

    Race(int course, String car, boolean arcade, boolean expert, Source source, Random random) {
        this.source=source;
        this.random=random;
        this.course=course;
        this.arcade=arcade;
        this.expert=expert;
        startIndex=course==1 ? 4 : 0;
        laps=course==2 ? 2 : 1;
        length=(course==0 ? 122114 : course==1 ? 77180 : 54618)*laps;
        lapTimes=new int[laps];
        String id="T"+(course+1);
        // CarController reads spline.vertices directly, without applying the model pivot.
        float[] xyz=parts(id+"Spline")[0].xyz;
        spline=new V[xyz.length/3];
        for (int i=0,j=0;i<spline.length;i++,j+=3) spline[i]=new V(xyz[j],xyz[j+1],xyz[j+2]);
        gates=new V[5-course];
        for (int i=0;i<gates.length;i++) {
            CourseMesh g=parts(id+(i==gates.length-1 ? "Goal" : "Checkpoint"+(i+1)))[0];
            gates[i]=new V(g.x,g.y,g.z);
        }
        if (course==2) {
            for (CourseMesh m:parts("T3City")) if (m.collision) road.include(m);
            for (CourseMesh m:parts("T3TunnelRoad")) road.include(m);
        }
        for (CourseMesh m:parts(course==0 ? "Track01Collision" : id+"Collision")) road.include(m);
        player=new Car(car,false);
        cpu=arcade ? new Car(course==0 ? "LanEvo" : course==1 ? "HachiRoku" : "Ferrari",true) : null;
        restart();
    }

    void moveCamera(float[] from,float[] to,float radius) { road.clip(from,to,radius); }

    void restart() {
        pendingTicks=skippedMs=displayPhase=0;
        ticksLeft=0;
        lap=1;
        // CarStats starts in first. The first racing step compares the splines.
        position=1;
        score=timeMs=lapMs=frame=replayMs=0;
        started=finished=replaying=attractMode=false;
        checkpoint=crash=greatDrift=amazingDrift=donuts=false;
        java.util.Arrays.fill(lapTimes,0);
        player.restart();
        if (cpu!=null) cpu.restart();
    }
    void start() { started=true; }

    // SushiTimer measures elapsed play time independently of physics. Limit the
    // work on a slow frame without giving a faster finish time for dropped ticks.
    int frameTicks(float seconds) {
        // Rumblesushi3D.processFrame caps the incoming interval, before accumulation.
        double simulated=Math.min(.05,seconds);
        pendingTicks+=simulated*100;
        int due=(int)(pendingTicks+1e-6);
        pendingTicks-=due;
        if (seconds>simulated && started && !finished && !replaying) {
            skippedMs+=(seconds-simulated)*1000;
            int skipped=(int)(skippedMs+1e-4);
            skippedMs-=skipped;
            timeMs+=skipped;
            lapMs+=skipped;
        }
        ticksLeft=due;
        return due;
    }
    // CarController02 counts interpolations, not physics steps. Count at most
    // once per rendered frame and never faster than the original 60 Hz stage.
    void rendered(float seconds) {
        if (replaying) return;
        displayPhase+=seconds*60.0;
        if(displayPhase+1e-6<1) return;
        displayPhase-=floor(displayPhase+1e-6);
        player.checkFlip();
        if(cpu!=null) cpu.checkFlip();
    }
    float fraction() { return (float)max(0,pendingTicks); }
    void resetVehicle() {
        if (started && !finished && !replaying) player.resetNearest();
    }
    void attract() {
        try (DataInputStream in=new DataInputStream(new BufferedInputStream(source.open("data/demo.bin")))) {
            player.tape.read(in);
            if (cpu!=null) cpu.tape.read(in);
        } catch (IOException ex) { throw new IllegalStateException("Cherry Mountain demo",ex); }
        attractMode=true;
        replay();
    }

    void replay() {
        if (player.tape.size==0) return;
        replaying=started=true;
        playback=replayMs=0;
        player.tape.play(player,0);
        if (cpu!=null) cpu.tape.play(cpu,0);
        syncPoses();
    }
    private void syncPoses() {
        player.snapshot();
        if (cpu!=null) cpu.snapshot();
    }
    void tick(boolean up,boolean down,boolean left,boolean right,boolean shift) {
        if (ticksLeft>0) ticksLeft--;
        syncPoses();
        checkpoint=crash=greatDrift=amazingDrift=donuts=false;
        if (replaying) {
            if (++playback>=player.tape.size*5) playback=0;
            replayMs=playback*10;
            player.tape.play(player,playback);
            if (cpu!=null) cpu.tape.play(cpu,playback);
            if (playback==0) syncPoses();
            return;
        }
        if (started && !finished) {
            timeMs+=10;
            lapMs+=10;
        }
        player.up=up; player.down=down; player.left=left; player.right=right;
        player.step(shift);
        if (cpu!=null) {
            cpu.step(false);
            // calculatePosition runs after the frame's complete batch. CarStats
            // has already frozen the previously displayed rank at the line.
            if (started && !finished && ticksLeft==0) {
                position=player.progress>cpu.progress ? 1 :
                        player.progress<cpu.progress || cpu.finished || player.aheadDistance>cpu.aheadDistance ? 2 : 1;
            }
        }
        // CarReplay tests its interval counter before incrementing it, so the
        // initial five ticks build up to the first sample on tick six.
        if (started && ++frame>5 && frame%5==1 && frame<=60000 && timeMs<600000) {
            player.tape.record(player);
            if (cpu!=null && (!cpu.finished || cpu.velocity>=2)) cpu.tape.record(cpu);
        }
        // CarController02.slowCar uses front wheel speed in model units, before
        // the conversion to mph. Let the vehicle coast past the line first.
        if (finished && player.velocity<2) replay();
    }

    private static final double[] RATIOS={0,3.587,2.022,1.384,1,0.861};
    /** The renderer samples the last two fixed steps without changing the simulation. */
    static class Pose {
        float x,y,z,yaw,pitch,roll,steer,wheelTurn;
        void set(Pose p) {
            x=p.x; y=p.y; z=p.z;
            yaw=p.yaw; pitch=p.pitch; roll=p.roll; steer=p.steer; wheelTurn=p.wheelTurn;
        }
        private static float turn(float a,float b,float t) {
            float delta=b-a;
            if (delta>PI) delta-=2*PI;
            if (delta<-PI) delta+=2*PI;
            return a+t*delta;
        }
        void sample(Car c,float t) {
            if (t>=1) { set(c); return; }
            Pose p=c.previous;
            x=p.x+(c.x-p.x)*t;
            y=p.y+(c.y-p.y)*t;
            z=p.z+(c.z-p.z)*t;
            yaw=turn(p.yaw,c.yaw,t);
            pitch=turn(p.pitch,c.pitch,t);
            roll=turn(p.roll,c.roll,t);
            steer=p.steer+(c.steer-p.steer)*t;
            wheelTurn=turn(p.wheelTurn,c.wheelTurn,t);
        }
    }
    final class Car extends Pose {
        final Pose previous=new Pose();
        final String name;
        final boolean robot;
        float mph,rpm;
        int gear,boost,skid;
        boolean frontSkid,rearSkid;
        boolean drift,finished,braking;
        boolean up,down,left,right;
        int gate,progress,index,stuck,completed,resetCount;
        private int flipped,collision;
        private final double width,height,depth,axle,wheelbase,diagonal,torque,driftForce;
        private double aheadDistance,velocity,forwardForce,driveForce,acceleration,engineSpeed,rotation;
        private double steerAngle,steering,driftAngle,throttle;
        private float wheelTilt;
        private boolean reversing,forward,wall,roadContact,countering,great,amazing,spinning;
        private int gripCount,driftCount,holdL,holdR,tapL,tapR,wallCount;
        private int splineIndex;

        private final Wheel[] wheels={new Wheel(),new Wheel(),new Wheel(),new Wheel()};
        final V[] previousWheels={new V(),new V(),new V(),new V()};
        Wheel wheel(int index) { return wheels[index]; }
        private void snapshot() {
            previous.set(this);
            for(int i=0;i<4;i++) previousWheels[i].set(wheels[i]);
        }
        private final V center=new V(),rightAxis=new V(),upAxis=new V(),frontAxis=new V();
        private final V gridVelocity=new V(),targetPosition=new V();
        private final V v=new V(),u=new V(),side=new V();
        private final Tape tape=new Tape();

        Car(String name,boolean robot) {
            this.name=name; this.robot=robot;
            CourseMesh[] body=parts(name);
            width=span(body,0); height=span(body,1); depth=span(body,2);
            axle=width-75; wheelbase=depth-100;
            // SBCar.createWheel truncates particle coordinates before measuring constraints.
            diagonal=hypot(2*(int)(axle*.5),2*(int)(wheelbase*.5));
            torque=9.807*(name.equals("HachiRoku") ? 22.2 : name.equals("FC") ? 23.2 :
                    name.equals("Ferrari") ? 30.2 : 25.2);
            driftForce=name.equals("HachiRoku") ? .45 :
                    name.equals("FC") || name.equals("Ferrari") ? .39 : .3;
        }

        private void restart() {
            tape.size=completed=cpuLaps=gate=progress=flipped=collision=boost=skid=0;
            tape.cuts.clear();
            gripCount=driftCount=holdL=holdR=tapL=tapR=wallCount=0;
            steering=steerAngle=driftAngle=throttle=0;
            steer=mph=rpm=wheelTurn=0;
            wall=roadContact=countering=great=amazing=spinning=false;
            drift=finished=braking=frontSkid=rearSkid=false;
            place(startIndex,robot ? 1000 : 0,true);
        }

        private void resetNearest() {
            int closest=0;
            double best=Double.MAX_VALUE;
            for (int i=0;i<spline.length;i++) {
                double d=spline[i].distance2(wheels[0]);
                if (d<best) { best=d; closest=i; }
            }
            // resetVehicle keeps momentum in AS3, only restart resets velocity.
            // Discard runaway downward velocity after falling entirely off the mesh.
            place(closest,0,velocity>240);
            double lift=0;
            for (Wheel w:wheels) lift=max(lift,road.resetLift(w));
            if (lift>0) {
                for (Wheel w:wheels) w.y+=lift;
                orient();
                snapshot();
            }
            if (tape.size>0) tape.cuts.set(tape.size);
            resetCount++;
        }

        private void place(int i,int advance,boolean stop) {
            // resetVehicle seeds prevVertex and splineIndex together. Only a
            // successful distance comparison updates totalSplineIndex (progress).
            index=splineIndex=i;
            stuck=0;
            V at=spline[i];
            frontAxis.sub(spline[(i+1)%spline.length],at).unit();
            rightAxis.set(frontAxis.z,0,-frontAxis.x).unit();
            for (int k=0;k<4;k++) {
                Wheel w=wheels[k];
                w.set(at).add(rightAxis,k%2==0 ? -axle/2 : axle/2)
                        .add(frontAxis,(k<2 ? wheelbase/2 : -wheelbase/2)+advance);
                w.y=at.y;
                if (stop) w.vel.set(0,0,0);
                w.wall=w.road=false;
                w.sideForce=0;
            }
            up=down=left=right=false;
            if (stop) driveForce=acceleration=velocity=forwardForce=engineSpeed=rotation=0;
            if (stop) gridVelocity.set(0,0,0);
            reversing=false; forward=true; gear=0;
            orient();
            snapshot();
        }

        private void checkFlip() {
            if (upAxis.y<0 && ++flipped>120) {
                resetNearest();
                flipped=0;
            }
        }

        private void orient() {
            Wheel a=wheels[0], b=wheels[1], c=wheels[2], d=wheels[3];
            frontAxis.set(a).add(b,1).add(c,-1).add(d,-1).unit();
            upAxis.cross(v.sub(b,a),u.sub(c,a)).unit();
            rightAxis.cross(upAxis,frontAxis).unit();
            center.set(a).add(b,1).add(c,1).add(d,1).mul(.25).add(upAxis,height*.5-50);
            x=(float)center.x; y=(float)center.y; z=(float)center.z;
            yaw=(float)atan2(frontAxis.x,frontAxis.z);
            pitch=(float)atan2(frontAxis.y,hypot(frontAxis.x,frontAxis.z));
            // The suspension uses the front axle's slope, which folds at 90 degrees.
            // The body rotates through a full turn about the forward axis. Project
            // the wheel plane normal onto the unbanked right and up axes.
            wheelTilt=(float)atan2(a.y-b.y,hypot(a.x-b.x,a.z-b.z));
            roll=(float)atan2(upAxis.x*frontAxis.z-upAxis.z*frontAxis.x,
                    upAxis.y-frontAxis.y*upAxis.dot(frontAxis));
        }

        private double angleTo(V direction) {
            double angle=atan2(u.cross(direction,frontAxis).length(),direction.dot(frontAxis));
            return u.y<0 ? -angle : angle;
        }

        private void followSpline() {
            if (!started) {
                if (robot && random.nextDouble()>.9) up=!up;
                return;
            }
            if (finished) return;
            int next=(index+1)%spline.length;
            v.sub(spline[next],center);
            if (v.dot(v)<center.distance2(spline[index])) {
                // The first advance retains the initial vertex pair for one
                // more comparison. Subsequent advances move both ends.
                index=splineIndex;
                if (++splineIndex==spline.length) { splineIndex=0; completed++; }
                progress=completed*spline.length+splineIndex;
                stuck=0;
            }
            // cpuSteering uses the old direction for steering and the updated
            // splineIndex for braking. Overflow selects vertex zero.
            double angle=robot ? angleTo(v) : 0;
            int ahead=splineIndex+2;
            v.sub(spline[ahead>=spline.length ? 0 : ahead],center);
            aheadDistance=v.dot(v);
            if (robot) {
                steerAngle=steering=-angle*.2*(abs(angle)<.1 ? .33 : 1);
                down=abs(angleTo(v))>.5 && mph>(course==2 ? 105 : 75) && forward;
                up=!down;
            }
            if (++stuck>600 && (robot || !drift)) resetNearest();
        }

        private void checkGates() {
            if (!started || finished) return;
            boolean goal=gate==gates.length-1;
            double radius=course==0 ? (goal ? 2300 : 4000) : (goal ? 3600 : 4500);
            if (center.distance2(gates[gate])>=radius*radius) return;
            if (!goal) {
                gate++;
                if (!robot) checkpoint=true;
                return;
            }
            gate=0;
            if (!robot) {
                lapTimes[lap-1]=lapMs;
                if (lap==laps) {
                    Race.this.finished=finished=true;
                    score=(int)(length*10000.0/timeMs);
                } else {
                    lap++;
                    lapMs=0;
                }
            } else if (++cpuLaps>=laps) finished=true;
        }
        private int cpuLaps;

        private void stopDrift() {
            if (great || amazing) {
                if (!robot && random.nextBoolean()) {
                    if (amazing) amazingDrift=true; else greatDrift=true;
                }
                if (name.equals("HachiRoku")) {
                    for (Wheel w:wheels) w.vel.mul((amazing ? 1.3 : 1.1)+(expert ? .1 : 0));
                    boost=amazing ? 200 : 30;
                }
            }
            drift=great=amazing=spinning=false;
            driftAngle=0; driftCount=0;
        }

        // A release can happen entirely between two simulation steps.
        void releaseSteering(boolean leftSide) {
            if (leftSide) { tapL+=20; holdL=0; }
            else { tapR+=20; holdR=0; }
        }

        private void turn(boolean shift) {
            double turnRate=up ? .06 : .063;
            if (left) { steerAngle-=turnRate; holdL++; }
            else if (holdL>0) releaseSteering(true);
            if (right && !left) { steerAngle+=turnRate; holdR++; }
            else if (!right && holdR>0) releaseSteering(false);
            steerAngle=max(-PI/4,min(PI/4,steerAngle*(left||right ? .92 : .9)));
            steering=steerAngle*max(.1,min(1-mph/100.0,mph>30 ? .2 : .45));
            if (drift && !countering) steering*=.85;
            followSpline();
            throttle=max(0,throttle);
            if (!drift && up && (expert ? throttle<.5 && abs(steerAngle)>toRadians(22) && mph>60
                    : shift && !wall && (left || right))) {
                drift=true;
                throttle=1;
                gripCount=0;
                driftAngle=(steerAngle<0 ? -1 : 1)*(mph<50 ? 1 : .65)*PI/2;
            }
            if (throttle<.75 || mph<5) stopDrift();
            if (wall) { if (++wallCount>10) stopDrift(); } else wallCount=0;
            if (tapL>0) tapL--;
            if (tapR>0) tapR--;
            countering=driftAngle>0 && holdL>0 || driftAngle<0 && holdR>0;
            if (drift) {
                steering*=1.5;
                driftCount++;
                if (driftAngle>0 && tapL>5 && holdL>5 || driftAngle<0 && tapR>5 && holdR>5) {
                    driftAngle=-driftAngle;
                    tapL=tapR=0;
                }
                if (wheels[3].sideForce<6 && ++gripCount>10) stopDrift();
                if (driftCount>130 && mph>75) { great=true; boost=30; }
                if (driftCount>250 && mph>95 && !spinning) amazing=true;
                if (driftCount>300 && mph<30 && !spinning) { spinning=true; donuts=true; }
            }
            if (boost>0) boost--;
            steer=(float)-steerAngle;
        }

        // CarEngineSimple updates driveForce for the next tick. Its internal 15 ms
        // wheel-speed conversion is independent of the outer 10 ms integration.
        private void engine() {
            forward=forwardForce>0;
            double force=driveForce;
            if (braking && (gear==0 || gear==1) && forwardForce<5 && !reversing) {
                reversing=true;
                gear=-1;
            } else if (!braking && !up) {
                reversing=false;
                force=-.025*velocity*velocity-.5*engineSpeed;
            }
            if (gear==0 && !reversing || gear==1 && velocity<40) {
                if (up) rotation+=100;
                if (rotation>7700) rotation=7650;
                rotation*=.992;
                if (gear==0) {
                    acceleration=0;
                    if (rotation>5000 && started && (robot || up || forward)) gear=1;
                    rpm=(float)rotation;
                    return;
                }
            } else rotation=velocity*.015/(.34*2*PI)*30*60*ratio()*4.3;
            double scale=1;
            if (rotation>=7700) {
                rotation=7650;
                if (mph>=30 && (gear!=1 || forward)) scale=1.5;
            }
            double r=max(500,rotation*scale);
            double k=r<=5200 ? (r-500)/5200-1 : (r-5200)/2500;
            double t=torque+(r<=5200 ? torque*.25 : mph>30 ? -torque*.4 : -torque*.25-5)*k*k*k;
            driveForce=max(t,0)*ratio()*4.3*.7/.34;
            acceleration=force/950;
            engineSpeed+=.015*acceleration;
            boolean first=gear==1 && velocity<25 && up;
            if (started && rotation>=7700*.79 && (robot || !first && !reversing && (up || braking || forward))) {
                gear=min(gear+1,forward ? 5 : 1);
            } else if (started && rotation<=7700*.45 && !first && !reversing && !(gear==1 && rotation>500)) {
                gear=max(0,gear-1);
            }
            rpm=(float)rotation;
        }
        private double ratio() { return gear<0 ? 3.48 : RATIOS[gear]; }

        private void stabilize(int count) {
            boolean front=pitch>.2, back=pitch<-.2;
            if ((front && !(wheels[0].road && wheels[1].road)) ||
                    (back && !(wheels[2].road && wheels[3].road))) {
                for (int i=0;i<4;i++) {
                    V vel=wheels[i].vel;
                    vel.y+=(i<2)==front ? -1.43 : count==0 ? .715 : 0;
                    if (count<=2 && i>=2) {
                        vel.x*=front ? .97 : .997;
                        vel.z*=front ? .97 : .997;
                    }
                }
            }
            if (abs(wheelTilt)>.2) {
                for (int i=0;i<4;i++)
                    wheels[i].vel.y+=((i&1)==0)==(wheelTilt>0) ? -1.43 : count==0 ? 1.43 : 0;
            }
        }

        private void step(boolean shift) {
            if (finished) {
                up=down=left=right=false;
                for (Wheel w:wheels) { w.vel.x*=.992; w.vel.z*=.992; }
            }
            turn(shift);
            braking=started && !finished && down && !up;
            int count=0;
            boolean wasWall=wall;
            wall=false;
            for (Wheel w:wheels) {
                if (w.road) count++;
                if (w.wall) wall=true;
            }
            if (wall && !wasWall && !robot) crash=true;
            roadContact=count!=0;
            stabilize(count);
            double frontSin=sin(yaw+steering),frontCos=cos(yaw+steering);
            double backSin=sin(yaw-driftAngle),backCos=cos(yaw-driftAngle);
            for (int i=0;i<4;i++) {
                Wheel w=wheels[i];
                V vel=w.vel;
                boolean front=i<2 && w.road;
                if (!started || mph>200) { vel.x*=.95; vel.z*=.95; }
                double push=0;
                if (up) {
                    if (roadContact) {
                        push=acceleration*.09;
                        if (drift) push+=driftForce*(expert ? 1 : .6)*(mph<50 ? (i<2 ? 0 : 3.6) : 1);
                        if (pitch>.1) push+=.075+pitch*.1;
                    }
                    throttle=1;
                } else {
                    if (down) {
                        push=reversing ? -acceleration*.09 : started ? -.18 : 0;
                    } else {
                        if (velocity<6) { vel.x*=.992; vel.z*=.992; }
                        if (!forward) { vel.x*=.99; vel.z*=.99; }
                    }
                    throttle-=.0025;
                }
                vel.x+=push*(front ? frontSin : backSin);
                vel.z+=push*(front ? frontCos : backCos);
                vel.y-=roadContact ? .286 : 1.43;
                if (!drift) { vel.x*=.9992; vel.z*=.9992; }
                if (!roadContact && !wall) vel.y*=.995;
            }
            engine();
            forwardForce=wheels[0].vel.dot(frontAxis);
            wheelTurn=(float)((wheelTurn+forwardForce*.0075)%(2*PI));
            // updateSoftBody sees only earlier cars in this tick's grid.
            // UPDATE2 clears colliding just before that query on each car.
            targetPosition.set(center).add(gridVelocity,1);
            boolean contact=robot && carContact();
            for (Wheel w:wheels) road.move(w);
            if (contact) {
                if (collision==0) crash=true;
                collision=100;
            } else if (collision>0) collision--;
            velocity=wheels[0].vel.length();
            gridVelocity.set(wheels[0].vel);
            mph=(float)(velocity*.9801);
            if (wheels[0].road || wheels[1].road) {
                // Source axisRotation passes yAxis.y as both the Y and Z component.
                v.set(upAxis.x,upAxis.y,upAxis.y);
                double cs=cos(steering);
                side.set(rightAxis).mul(cs).add(u.cross(v,rightAxis),sin(steering))
                        .add(v,(1-cs)*v.dot(rightAxis));
                double grip=drift || collision>1 ? .05 : max(.1,min(mph>30 ? .22 : .75,1-mph/100.0));
                for (int i=0;i<4;i++) {
                    Wheel w=wheels[i];
                    V axis=i<2 ? side : rightAxis;
                    double lateral=w.vel.dot(axis)/max(1e-8,axis.dot(axis));
                    w.sideForce=abs(lateral);
                    w.vel.add(axis,-grip*lateral);
                }
            }
            // SBEntity.constrain2 visits the six all-pairs constraints in reverse.
            for (int i=2;i>=0;i--) for (int j=3;j>i;j--) {
                Wheel a=wheels[i],b=wheels[j];
                v.sub(b,a).add(b.vel,1).add(a.vel,-1);
                double d=v.length();
                double rest=(i^j)==3 ? diagonal : 2*(int)(((i^j)==1 ? axle : wheelbase)*.5);
                if (d>1e-6) {
                    v.mul(.3*(d-rest)/d);
                    a.vel.add(v,1); b.vel.add(v,-1);
                }
            }
            orient();
            boolean sliding=roadContact && (drift || boost>30);
            frontSkid=sliding && wheels[0].sideForce>10;
            rearSkid=sliding && wheels[2].sideForce>10;
            skid=frontSkid ? 2 : rearSkid ? 1 : 0;
            checkGates();
        }

        // Building.init / Wall.init: front, back, right, left, ceiling, floor.
        // Vertex bits select the positive X, Y and Z half extents respectively.
        private final int[] triangles={
                1,0,3, 2,3,0,   4,5,6, 7,6,5,   0,4,2, 6,2,4,
                5,1,7, 3,7,1,   5,4,1, 0,1,4,   3,2,7, 6,7,2
        };
        private final V[] corners={new V(),new V(),new V(),new V(),new V(),new V(),new V(),new V()};
        private final Road.Ray ray=new Road.Ray();
        private final V faceNormal=new V();

        private double bodyRadius() {
            return .5*sqrt(width*width+height*height+depth*depth);
        }

        private void transformBox() {
            // Building and Wall take int arguments, as does Model3D.moveTo.
            int dx=(int)(width*.5),dy=(int)(height*.5),dz=(int)(depth*.5);
            v.set((int)center.x,(int)center.y,(int)center.z);
            for (int i=0;i<8;i++)
                corners[i].set(0,0,0).add(rightAxis,(i&1)==0 ? -dx : dx)
                        .add(upAxis,(i&2)==0 ? -dy : dy).add(frontAxis,(i&4)==0 ? -dz : dz)
                        .add(v,1);
        }

        private boolean carContact() {
            double range=bodyRadius()+player.bodyRadius();
            if (targetPosition.distance2(player.targetPosition)>=range*range ||
                    !Road.checksNeighbor(targetPosition,player.targetPosition)) return false;
            transformBox();
            player.transformBox();
            // Both boxes stay fixed while the segment endpoints receive impulses.
            return collide(player) | player.collide(this);
        }

        private boolean collide(Car other) {
            boolean hit=false;
            for (int j=0;j<triangles.length;j+=3) {
                V a=other.corners[triangles[j]],b=other.corners[triangles[j+1]],c=other.corners[triangles[j+2]];
                V n=faceNormal.cross(v.sub(b,a),u.sub(c,b)).unit();
                for (int i=0;i<4;i++) {
                    // Left and right rear-to-front, then both reversed.
                    V from=wheels[i^2],to=wheels[i];
                    if (!ray.intersects(a,b,c,n,from,to)) continue;
                    double distance=sqrt(min(ray.hit.distance2(to),ray.hit.distance2(from)));
                    double impulse=min(20,distance*.02);
                    for (Wheel w:wheels) { w.vel.add(n,impulse); w.add(n,impulse); }
                    for (Wheel w:other.wheels) { w.vel.add(n,-impulse); w.add(n,-impulse); }
                    hit=true;
                    break;
                }
            }
            return hit;
        }
    }

    private static double span(CourseMesh[] parts,int axis) {
        double lo=Double.MAX_VALUE, hi=-Double.MAX_VALUE;
        for (CourseMesh m:parts) {
            double small=Double.MAX_VALUE,big=-Double.MAX_VALUE;
            for (int i=axis;i<m.xyz.length;i+=3) {
                small=min(small,m.xyz[i]);
                big=max(big,m.xyz[i]);
            }
            double p=axis==0 ? m.x : axis==1 ? m.y : m.z;
            lo=min(lo,p-(big-small)/2);
            hi=max(hi,p+(big-small)/2);
        }
        return hi-lo;
    }

    /** Four wheel positions plus gauges and effects, sampled every five physics steps. */
    private static final class Tape {
        static final int FIELDS=18;
        int[] data=new int[2048*FIELDS];
        final java.util.BitSet cuts=new java.util.BitSet();
        int size;
        void record(Car car) {
            int p=size++*FIELDS;
            if (p==data.length) data=java.util.Arrays.copyOf(data,data.length*2);
            for (Wheel w:car.wheels) {
                data[p++]=(int)w.x;
                data[p++]=(int)w.y;
                data[p++]=(int)w.z;
            }
            data[p++]=(int)car.rpm;
            data[p++]=car.gear;
            data[p++]=(int)car.mph;
            data[p++]=(int)(car.steer*100000);
            data[p++]=(int)(car.forwardForce*750);
            data[p]=car.skid;
        }

        void read(DataInputStream in) throws IOException {
            cuts.clear();
            size=in.readUnsignedShort();
            if (size*FIELDS>data.length) data=new int[size*FIELDS];
            for (int k=0;k<FIELDS;k++) {
                int value=0,speed=0;
                for (int i=0;i<size;i++) {
                    int diff=0,shift=0,b;
                    do {
                        b=in.readUnsignedByte();
                        diff|=(b&127)<<shift;
                        shift+=7;
                    } while ((b&128)!=0);
                    speed+=(diff>>>1)^-(diff&1);
                    value+=speed;
                    data[i*FIELDS+k]=value;
                }
            }
        }

        void play(Car car,int frame) {
            if (size==0) return;
            int i=min(frame/5,size-1),p=i*FIELDS,q=min(i+1,size-1)*FIELDS;
            // Never blend wheel positions through the terrain across a reset.
            double t=cuts.get(i+1) ? 0 : frame%5*.2;
            for (Wheel w:car.wheels) {
                w.set(data[p]+(data[q]-data[p])*t,
                        data[p+1]+(data[q+1]-data[p+1])*t,
                        data[p+2]+(data[q+2]-data[p+2])*t);
                p+=3; q+=3;
            }
            car.rpm=data[p++];
            car.gear=data[p++];
            car.mph=data[p++];
            car.steer=data[p++]*.00001f;
            car.forwardForce=data[p++]/750.0;
            car.wheelTurn=(float)((car.wheelTurn+car.forwardForce*.0075)%(2*PI));
            car.skid=data[p];
            car.frontSkid=car.skid==2;
            car.rearSkid=car.skid>0;
            car.boost=0;
            car.drift=car.skid>0;
            car.orient();
            if (frame==i*5 && cuts.get(i)) {
                car.snapshot();
                car.resetCount++;
            }
        }
    }
}
