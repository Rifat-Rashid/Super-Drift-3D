package com.genius.superdrift3d;

import org.junit.Test;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Random;

import static java.lang.Math.*;
import static org.junit.Assert.*;

/** Exercises real meshes, recorded attract data and button input without a graphics context. */
public class RaceTest {
    private static InputStream asset(String path) {
        File base=new File("src/main/assets");
        if (!base.isDirectory()) base=new File("app/src/main/assets");
        try { return new FileInputStream(new File(base,path)); }
        catch (IOException e) { throw new IllegalArgumentException(path,e); }
    }

    private static Race race(int track,String car,boolean arcade,boolean expert) {
        return new Race(track,car,arcade,expert,RaceTest::asset,new Random(42));
    }

    private static void press(Race race,int bits) {
        race.tick((bits&1)!=0,(bits&2)!=0,(bits&4)!=0,(bits&8)!=0,(bits&16)!=0);
    }

    private static void countdown(Race race,int bits) {
        for (int t=0;t<500;t++) press(race,bits);
        assertEquals(0,race.timeMs);
        assertEquals(0,race.player.gear);
        race.start();
    }

    @Test public void framePacerLimitsFasterDisplaysAndDropsMissedFrames() {
        for(int display:new int[]{90,120,144,165}) {
            for(int fps:new int[]{60,120}) {
                FramePacer pace=new FramePacer();
                int count=0;
                for(int i=0;i<display*5;i++)
                    if(pace.due(i*1_000_000_000L/display,fps)) count++;
                assertEquals(5*Math.min(display,fps),count);
                assertTrue(pace.due(8_000_000_000L,fps));
                assertFalse(pace.due(8_000_000_001L,fps));
                pace.reset();
                assertTrue(pace.due(8_000_000_002L,fps));
            }
        }
    }

    @Test public void smoothPlaybackAdvancesBetweenTicksWithoutAffectingTheRace() {
        Race r=race(1,"FC",true,false);
        r.attract();
        Race.Pose pose=new Race.Pose();
        ChaseCamera camera=new ChaseCamera();
        float z=0,eyeZ=0;
        int intermediate=0;
        for(int i=0;i<240;i++) {
            int ticks=r.frameTicks(1f/120);
            for(int n=0;n<ticks;n++)press(r,0);
            float original=r.player.z;
            pose.sample(r.player,r.fraction());
            camera.update(r,pose,0,1f/120,2f,true);
            if(i>30 && ticks==0) {
                assertNotEquals(z,pose.z,.001);
                assertNotEquals(eyeZ,camera.eye.z,.001);
                intermediate++;
            }
            z=pose.z;
            eyeZ=camera.eye.z;
            assertEquals(original,r.player.z,0f);
        }
        assertTrue(intermediate>30);
        assertEquals(2000,r.replayMs);
        r.replay();
        pose.sample(r.player,.5f);
        assertEquals(r.player.z,pose.z,0f);
    }

    @Test public void samplingWrapsAnglesAndSnapsToResetPositions() {
        Race r=race(0,"Skyline",true,false);
        Race.Pose p=new Race.Pose();
        r.player.previous.yaw=3.1f;
        r.player.yaw=-3.1f;
        r.player.previous.wheelTurn=6.2f;
        r.player.wheelTurn=.1f;
        p.sample(r.player,.5f);
        assertEquals(Math.PI,p.yaw,.001);
        assertEquals(2*Math.PI,p.wheelTurn,.01);
        r.start();
        for(int i=0;i<320;i++)press(r,1);
        r.resetVehicle();
        p.sample(r.player,0);
        assertEquals(r.player.x,p.x,0f);
        assertEquals(r.player.z,p.z,0f);
        r.restart();
        p.sample(r.player,.5f);
        assertEquals(r.player.wheelTurn,p.wheelTurn,0f);
    }

    @Test public void recordedDeveloperRunAndLiveCpuAgreeOnOpeningDescent() {
        Race demo=race(1,"FC",true,false);
        demo.attract();
        assertTrue(demo.attractMode);
        assertEquals(-2178,demo.player.x,2);
        assertEquals(34054,demo.player.y,2);
        assertEquals(-252459,demo.player.z,2);
        assertEquals(2810,demo.player.rpm,0);
        Race live=race(1,"FC",true,false);
        countdown(live,0);
        for (int i=1;i<=1695*5;i++) {
            press(demo,0);
            if (i>1000) continue;
            press(live,0);
            if (i%100==0) {
                assertEquals(demo.cpu.mph,live.cpu.mph,4);
                assertEquals(demo.cpu.x,live.cpu.x,650);
                assertEquals(demo.cpu.y,live.cpu.y,160);
                assertEquals(demo.cpu.z,live.cpu.z,650);
            }
        }
        assertEquals(0,demo.replayMs);
        assertEquals(-2178,demo.player.x,2);
        demo.restart();
        assertFalse(demo.attractMode);
        assertFalse(demo.replaying);
    }

    @Test public void elapsedTimeAndDrivingAreIndependentOfDisplayRate() {
        Race r=race(1,"HachiRoku",false,false);
        float z=0;
        for (int hz:new int[]{30,60,90,120,144}) {
            r.restart();
            countdown(r,1);
            for (int frame=0;frame<5*hz;frame++) {
                int ticks=r.frameTicks(1f/hz);
                for (int i=0;i<ticks;i++) press(r,1);
            }
            assertEquals(5000,r.timeMs);
            if(hz==30) z=r.player.z;
            else assertEquals(z,r.player.z,.01);
        }
        int ticks=r.frameTicks(.75f);
        assertEquals(5,ticks);
        for(int i=0;i<ticks;i++)press(r,1);
        assertEquals(5750,r.timeMs);
        assertEquals(5750,r.lapMs);
        // An attract-mode stall must not accrue race time.
        r.restart();
        r.attract();
        ticks=r.frameTicks(1f);
        for(int i=0;i<ticks;i++)press(r,1);
        assertEquals(0,r.timeMs);
    }

    @Test public void brakingWaitsForTheStartOnEveryCourse() {
        for(int track=0;track<3;track++) {
            Race r=race(track,"Skyline",false,false);
            for(int tick=0;tick<500;tick++) {
                press(r,2);
                assertEquals(0,r.player.gear);
                assertFalse(r.player.braking);
            }
            assertEquals(0,r.timeMs);
            r.start();
            for(int tick=0;tick<150;tick++)press(r,2);
            assertEquals(-1,r.player.gear);
            assertTrue(r.player.mph>5);
        }
    }

    @Test public void lineCrossingKeepsThePreviousDisplayRank() {
        Race r=race(1,"Skyline",true,false);
        countdown(r,1);
        press(r,1);
        assertEquals(2,r.position);
        // Move the player into the goal while both cars are still racing.
        CourseMesh goal=CourseMesh.read(asset("mesh/T2Goal.bin"))[0];
        Race.Car p=r.player;
        p.gate=3;
        for(int i=0;i<4;i++){
            Road.Wheel w=p.wheel(i);
            w.x+=goal.x-p.x;
            w.y+=goal.y-p.y;
            w.z+=goal.z-p.z;
        }
        press(r,1);
        assertTrue(r.finished);
        assertFalse(r.cpu.finished);
        assertEquals(2,r.position);
    }

    @Test public void overturnedRecoveryCountsStageFramesAtBothRates() {
        for(int rate:new int[]{60,120}) {
            Race r=race(1,"Skyline",false,false);
            countdown(r,1);
            for(int i=0;i<2;i++) {
                Road.Wheel a=r.player.wheel(2*i), b=r.player.wheel(2*i+1);
                Road.V tmp=new Road.V().set(a);
                a.set(b);
                b.set(tmp);
            }
            press(r,1);
            float y=r.player.y;
            for(int n=0;n<2*rate;n++) r.rendered(1f/rate);
            assertEquals(y,r.player.y,0);
            for(int n=0;n<rate/60;n++) r.rendered(1f/rate);
            assertNotEquals(y,r.player.y,1);
        }
    }

    @Test public void loadingFadeStartsFromCurrentMusicGain() {
        assertEquals(0,Audio.fadedGain(0,.04f),0f);
        assertEquals(.23f,Audio.fadedGain(.25f,.034f),.0001f);
        assertEquals(.11f,Audio.fadedGain(.75f,1.08f),.0001f);
        assertEquals(.09f,Audio.fadedGain(.75f,1.10f),.0001f);
    }

    @Test public void uphillResetsClearTheRoadAtAllFourWheels() {
        for (int track:new int[]{0,2}) {
            Race r=race(track,"HachiRoku",false,false);
            float[] spline=CourseMesh.read(asset("mesh/T"+(track+1)+"Spline.bin"))[0].xyz;
            r.start();
            for (int i:track==0 ? new int[]{73,74,75,76,240} : new int[]{19,63,92}) {
                r.player.wheel(0).set(spline[3*i],spline[3*i+1],spline[3*i+2]);
                r.resetVehicle();
                assertEquals(i,r.player.index);
                for (int j=0;j<4;j++) {
                    Road.Wheel w=r.player.wheel(j);
                    float[] at={(float)w.x,(float)w.y,(float)w.z};
                    float[] below={at[0],at[1]-1000,at[2]};
                    r.moveCamera(at,below,1);
                    assertTrue(below[1]>at[1]-1000);
                    assertTrue("wheel "+j+" at "+i,w.y-below[1]>=50);
                }
            }
        }
    }

    @Test public void replayDoesNotInterpolateAcrossRespawns() {
        Race r=race(1,"HachiRoku",false,false);
        countdown(r,0);
        for (int t=0;t<6;t++) press(r,0);
        float y=r.player.y;
        r.resetVehicle();
        for (int t=0;t<5;t++) press(r,0);
        float landed=r.player.y;
        assertTrue(landed>y+100);
        r.replay();
        for (int i=0;i<4;i++) {
            press(r,0);
            assertEquals(y,r.player.y,2);
        }
        press(r,0);
        Race.Pose pose=new Race.Pose();
        pose.sample(r.player,.1f);
        assertEquals(landed,pose.y,2);
        assertEquals(50,r.replayMs);
    }

    @Test public void replayRestoresRecordedInstrumentsAndKeepsTheFinalTime() {
        Race r=race(1,"Skyline",true,false);
        countdown(r,1);
        assertEquals(1,r.position);
        press(r,1);
        assertEquals(2,r.position);
        for(int i=1;i<506;i++)press(r,1);
        int rpm=(int)r.player.rpm, mph=(int)r.player.mph, gear=r.player.gear;
        assertTrue(mph>80 && gear>1);
        for(int i=506;!r.finished && i<20000;i++)press(r,1);
        assertTrue(r.finished);
        int finish=r.timeMs;
        for(int i=0;!r.replaying && i<2000;i++)press(r,0);
        assertTrue("After coasting, the result menu should show a replay",r.replaying);
        for(int i=0;i<500;i++)press(r,0);
        assertEquals(rpm,(int)r.player.rpm);
        assertEquals(mph,(int)r.player.mph);
        assertEquals(gear,r.player.gear);
        assertEquals(finish,r.timeMs);
    }

    @Test public void quickReleaseBetweenTicksAllowsCounterDrift() throws ReflectiveOperationException {
        java.lang.reflect.Field angle=Race.Car.class.getDeclaredField("driftAngle");
        angle.setAccessible(true);
        for(boolean quickTap:new boolean[]{false,true}) {
            Race r=race(2,"HachiRoku",false,false);
            countdown(r,1);
            for(int i=0;i<=305;i++)press(r,1|(i>285?4:0)|(i==305?16:0));
            assertTrue(angle.getDouble(r.player)<0);
            if(quickTap)r.player.releaseSteering(false);
            for(int i=0;i<5;i++)press(r,1|8);
            assertTrue(angle.getDouble(r.player)<0);
            press(r,1|8);
            assertTrue(r.player.drift);
            assertEquals(quickTap,angle.getDouble(r.player)>0);
        }
    }

    @Test public void touchDriftRequiresSeparateGasAndSteering() {
        int drift=DrivePad.pedal(61,56,false);
        int gas=DrivePad.pedal(94,146,false);
        int brake=DrivePad.pedal(170,143,false);
        assertEquals(Hud.SHIFT,Hud.pedalInput(drift,false));
        assertEquals(Hud.UP|Hud.SHIFT,Hud.pedalInput(drift,true));
        assertEquals(Hud.DOWN,Hud.pedalInput(brake,true));
        assertEquals(0,DrivePad.pedal(61,56,true));
        assertEquals(0,DrivePad.pedal(170,56,false));
        assertEquals(0,DrivePad.pedal(94,280,false));
        assertEquals(Hud.LEFT,DrivePad.steering(57,143));
        assertEquals(Hud.RIGHT,DrivePad.steering(151,143));
        assertEquals(0,DrivePad.steering(151,28));
        Race r=race(2,"HachiRoku",false,false);
        countdown(r,drift);
        for(int i=0;i<200;i++)press(r,drift);
        assertEquals(0,r.player.mph,.1);
        for(int i=0;i<200;i++)press(r,gas);
        assertTrue(r.player.mph>5);
        press(r,drift|Hud.LEFT);
        assertFalse(r.player.drift);
        press(r,drift|gas);
        assertFalse(r.player.drift);
        press(r,drift|gas|Hud.LEFT);
        assertTrue(r.player.drift);
        press(r,drift|brake);
        assertTrue(r.player.braking);
    }

    @Test public void automaticThrottleMatchesHoldingGasAndLetsBrakeOverrideIt() {
        Race auto=race(2,"HachiRoku",false,false);
        Race manual=race(2,"HachiRoku",false,false);
        for(int i=-500;i<=305;i++){
            if(i==0){
                assertEquals(0,auto.player.gear);
                auto.start();
                manual.start();
            }
            int keys=(i>285?Hud.LEFT:0)|(i==305?Hud.SHIFT:0);
            press(auto,Hud.driveInput(keys,true,auto.player));
            press(manual,Hud.driveInput(keys|Hud.UP,false,manual.player));
        }
        assertTrue(auto.player.drift);
        assertEquals(manual.player.z,auto.player.z,0);
        assertEquals(manual.player.mph,auto.player.mph,0);
        press(auto,Hud.driveInput(Hud.UP|Hud.DOWN,true,auto.player));
        assertTrue(auto.player.braking);
        press(auto,Hud.driveInput(0,true,auto.player));
        assertFalse(auto.player.braking);
        assertTrue(auto.player.up);
        press(auto,Hud.driveInput(0,false,auto.player));
        assertFalse(auto.player.up);
    }

    @Test public void releasingBrakeCanStartAnExpertDriftWithAutomaticThrottle() {
        Race r=race(2,"HachiRoku",false,true);
        countdown(r,Hud.UP);
        for(int i=0;i<305;i++){
            int keys=(i>=245?Hud.DOWN:0)|(i>285?Hud.LEFT:0);
            press(r,Hud.driveInput(keys,true,r.player));
        }
        assertFalse(r.player.drift);
        assertTrue(r.player.mph>60);
        press(r,Hud.driveInput(Hud.LEFT,true,r.player));
        assertTrue(r.player.drift);
    }

    @Test public void automaticThrottleCanDriveForwardAfterReversing() {
        Race r=race(1,"Skyline",true,true);
        countdown(r,0);
        for(int i=0;i<150;i++)press(r,Hud.driveInput(Hud.DOWN,true,r.player));
        assertEquals(-1,r.player.gear);
        for(int i=0;i<250;i++)press(r,Hud.driveInput(0,true,r.player));
        assertTrue(r.player.gear>0);
        assertTrue(r.player.mph>5);
    }

    @Test public void timedThrottleLiftAndManualDriftAreDifferent() {
        for (int mode=0;mode<3;mode++) {
            Race r=race(2,"HachiRoku",false,mode!=0);
            assertNull(r.cpu);
            countdown(r,1);
            boolean smoke=false;
            for (int i=0;i<=350;i++) {
                int gas=mode==1 && i>=240 && i<305 ? 0 : 1;
                int turn=i>285 ? i<330 ? 4 : 8 : 0;
                press(r,gas|turn|(i==305 ? 16 : 0));
                if (i==304) assertFalse(r.player.drift);
                if (i==310) assertTrue(r.player.steer>0);
                smoke|=r.player.skid>0;
            }
            assertTrue(r.player.steer<0);
            assertEquals(mode!=2,r.player.drift);
            assertEquals(mode!=2,smoke);
        }
    }

    @Test public void hachiRokuGetsBoostOnExitFromLongCountersteeredSlide() {
        Race r=race(1,"HachiRoku",false,false);
        Race.Car p=r.player;
        float[] spline=CourseMesh.read(asset("mesh/T2Spline.bin"))[0].xyz;
        Random button=new Random(1);
        double oldYaw=p.yaw;
        int ticks=0, longest=0;
        for (int i=-500;i<1500;i++) {
            if (i==0) r.start();
            int j=3*((p.index+1)%(spline.length/3));
            double heading=atan2(spline[j]-p.x,spline[j+2]-p.z)-p.yaw;
            double rate=atan2(sin(p.yaw-oldYaw),cos(p.yaw-oldYaw));
            double turn=2*atan2(sin(heading),cos(heading))+p.steer-2*rate;
            oldYaw=p.yaw;
            boolean shift=p.mph>90 && button.nextDouble()<.02;
            float prior=p.mph;
            r.tick(true,false,i>=0 && turn<-.02,i>=0 && turn>.02,shift);
            ticks=p.drift ? ticks+1 : 0;
            longest=max(longest,ticks);
            if (p.boost>30 && !p.drift) {
                assertTrue(longest>250);
                assertTrue(p.mph>prior*1.15);
                return;
            }
        }
        fail("No Amazing Drift boost on the first fast Cherry Mountain bend");
    }

    @Test public void crossingFinishEarlyAndResetCannotSkipGates() {
        Race r=race(2,"Ferrari",false,false);
        countdown(r,1);
        CourseMesh goal=CourseMesh.read(asset("mesh/T3Goal.bin"))[0];
        boolean crossed=false;
        for (int i=0;i<240;i++) {
            press(r,1);
            if (hypot(r.player.x-goal.x,r.player.z-goal.z)<1000) crossed=true;
        }
        assertTrue(crossed);
        assertEquals(1,r.lap);
        assertEquals(0,r.player.gate);
        r.restart();
        countdown(r,0);
        float startX=r.player.x;
        for (int i=0;i<180;i++) press(r,2);
        assertEquals(-1,r.player.gear);
        assertTrue(r.player.x>startX+3500);
        for (int i=0;i<10;i++) {
            r.resetVehicle();
            press(r,0);
            assertFalse(r.finished || r.checkpoint);
            assertEquals(1,r.lap);
        }
        assertEquals(1900,r.timeMs);
        r.restart();
        assertEquals(0,r.timeMs);
        assertEquals(0,r.player.gear);
        assertEquals(startX,r.player.x,30);
    }

    @Test public void wheelsSettleAboveGroundAndCameraSlidesAlongIt() {
        Race r=race(0,"LanEvo",false,false);
        countdown(r,0);
        float[] start={r.player.x,r.player.y,r.player.z};
        float[] floor={start[0],start[1]-8000,start[2]};
        r.moveCamera(start,floor,1);
        assertTrue(start[1]-floor[1]>100 && start[1]-floor[1]<180);
        float[] end={start[0]+300,start[1]-300,start[2]};
        r.moveCamera(start,end,50);
        assertTrue(end[1]>floor[1]+35);
        assertTrue(end[0]>start[0]+250);
    }

    // A test driver steers towards the next spline segment. It only issues button
    // presses. Neither the route, the AI, nor the player's pose is patched for tests.
    private static byte[] drive(int track,boolean steer) {
        Race r=race(track,"Skyline",true,false);
        Race.Car p=r.player;
        float[] spline=CourseMesh.read(asset("mesh/T"+(track+1)+"Spline.bin"))[0].xyz;
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        double oldYaw=p.yaw, gain=track==0 ? .15 : .25, look=.30;
        int checkpoints=0, contacts=0;
        for (int t=-500;t<26000 && !r.finished;t++) {
            if (t==0) r.start();
            int count=spline.length/3;
            int next=(p.index+1)%count;
            int ahead=(next+1)%count;
            double tx=spline[3*next]*(1-look)+spline[3*ahead]*look;
            double tz=spline[3*next+2]*(1-look)+spline[3*ahead+2]*look;
            double angle=atan2(tx-p.x,tz-p.z)-p.yaw;
            angle=atan2(sin(angle),cos(angle));
            double rate=atan2(sin(p.yaw-oldYaw),cos(p.yaw-oldYaw));
            oldYaw=p.yaw;
            double wheel=max(.1,min(1-p.mph/100.0,p.mph>30 ? .2 : .45));
            double error=angle*gain/wheel+p.steer-rate*2;
            int bits=1;
            if (steer && t>=0) bits|=error>.02 ? 8 : error<-.02 ? 4 : 0;
            out.write(bits);
            press(r,bits);
            assertTrue(Float.isFinite(p.x) && Float.isFinite(p.y) && Float.isFinite(p.z));
            if (r.crash) contacts++;
            if (r.checkpoint) checkpoints++;
        }
        assertTrue("Course "+track+" finish",r.finished);
        assertEquals(steer ? 1 : 2,r.position);
        assertEquals((4-track)*r.laps,checkpoints);
        assertEquals(r.laps,r.lap);
        assertEquals(r.timeMs,r.lapTimes[0]+(r.laps==2 ? r.lapTimes[1] : 0));
        assertTrue(r.score>0);
        assertTrue(contacts>0);
        assertEquals((out.size()-500)*10,r.timeMs);
        int time=r.timeMs;
        r.replay();
        for (int t=0;t<100;t++) press(r,2);
        assertTrue(r.replaying);
        assertEquals(time,r.timeMs);
        assertEquals(1000,r.replayMs);
        assertTrue(p.mph>30);
        r.restart();
        assertFalse(r.finished || r.replaying || r.started);
        assertEquals(1,r.lap);
        return out.toByteArray();
    }

    @Test public void allArcadeCoursesCanBeWonOrLost() {
        for (int i=0;i<3;i++) {
            drive(i,true);
            drive(i,false);
        }
    }

    /** Optional CLI. Write controls for an external emulator harness, never app assets. */
    public static void main(String[] args) throws IOException {
        File base=new File(args[0]);
        if (!base.isDirectory() && !base.mkdirs()) throw new IOException("Cannot create "+base);
        for (int i=0;i<3;i++) for (boolean win:new boolean[]{true,false}) {
            byte[] input=drive(i,win);
            File output=new File(base,"track"+i+(win?"win":"loss")+".bin");
            try (FileOutputStream stream=new FileOutputStream(output)) { stream.write(input); }
            System.out.println(output+" "+(input.length-500)*10+" ms");
        }
    }
}
