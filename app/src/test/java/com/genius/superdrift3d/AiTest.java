package com.genius.superdrift3d;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

/** Live opponents on the original splines, with no attract-mode inputs. */
public class AiTest {
    private static InputStream asset(String path) {
        File base=new File("src/main/assets");
        if (!base.isDirectory()) base=new File("app/src/main/assets");
        try { return new FileInputStream(new File(base,path)); }
        catch (IOException e) { throw new IllegalArgumentException(path,e); }
    }

    private static void idle(Race r) { r.tick(false,false,false,false,false); }

    private static Race start(int course) {
        Race r=new Race(course,"FC",true,false,AiTest::asset,new Random(42));
        for (int i=0;i<500;i++) idle(r);
        r.start();
        return r;
    }

    @Test public void countdownTogglesThrottleAndRestartReleasesIt() {
        Random revs=new Random() {
            int i;
            @Override public double nextDouble() { return ++i==2 ? .91 : .90; }
        };
        Race r=new Race(1,"FC",true,false,AiTest::asset,revs);
        idle(r);
        assertFalse(r.cpu.up);
        idle(r);
        assertTrue(r.cpu.up);
        idle(r);
        assertTrue(r.cpu.up);
        r.restart();
        idle(r);
        assertFalse(r.cpu.up);
        assertFalse(r.cpu.down);
        assertEquals(0,r.cpu.gear);
        assertEquals(0,r.cpu.rpm,0);
    }

    @Test public void firstSegmentIsComparedTwiceAfterPlacement() {
        String[] rivals={"LanEvo","HachiRoku","Ferrari"};
        for (int course=0;course<3;course++) {
            Race r=start(course);
            Race.Car c=r.cpu;
            assertEquals(rivals[course],c.name);
            int first=course==1 ? 4 : 0;
            assertEquals(first,c.index);
            assertEquals(0,c.progress);
            for (int i=0;i<300 && c.progress==0;i++) idle(r);
            assertEquals(first+1,c.progress);
            assertEquals(first,c.index);
            idle(r);
            assertEquals(first+2,c.progress);
            assertEquals(first+1,c.index);
        }
    }

    @Test public void firstBendUsesStrictCourseSpeedLimit() {
        for (int course=0;course<3;course++) {
            Race reference=start(course);
            int tick=0;
            while (!reference.cpu.braking && tick<3000) {
                idle(reference);
                tick++;
            }
            assertTrue(reference.cpu.braking);
            // Revisit the same bend on each side of the speed comparison.
            float limit=course==2 ? 105 : 75;
            for (boolean over:new boolean[]{false,true}) {
                Race r=start(course);
                for (int i=1;i<tick;i++) idle(r);
                r.cpu.mph=over ? limit+.01f : limit;
                idle(r);
                assertEquals(over,r.cpu.braking);
                assertEquals(!over,r.cpu.up);
            }
        }
    }

    @Test public void rivalRecoversAfterSixSecondsEvenInADrift() {
        Race r=start(0);
        r.cpu.stuck=599;
        idle(r);
        assertEquals(600,r.cpu.stuck);
        r.cpu.drift=true;
        idle(r);
        assertEquals(0,r.cpu.stuck);
        assertFalse(r.cpu.up);
    }
}
