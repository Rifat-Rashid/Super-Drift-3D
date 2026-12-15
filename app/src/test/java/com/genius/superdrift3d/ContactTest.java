package com.genius.superdrift3d;

import com.genius.superdrift3d.Road.V;
import com.genius.superdrift3d.Road.Wheel;
import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Random;
import static org.junit.Assert.*;

public class ContactTest {
    private static Road road(float... xyz) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try (DataOutputStream out=new DataOutputStream(bytes)) {
            out.writeShort(1);
            out.writeUTF("contact");
            for (int i=0;i<3;i++) out.writeInt(0);
            out.writeBoolean(true);
            out.writeBoolean(false);
            out.writeByte(0);
            out.writeShort(xyz.length/3);
            out.writeShort(0);
            out.writeShort(xyz.length/9);
            for (float v:xyz) out.writeFloat(v);
            for (int i=0;i<xyz.length/3;i++) out.writeByte(i);
        }
        Road road=new Road();
        road.include(CourseMesh.read(new ByteArrayInputStream(bytes.toByteArray()))[0]);
        return road;
    }

    @Test public void directSlopeHitWinsOverEarlierGlancingFloor() throws IOException {
        Road road=road(0,0,0, 0,0,1000, 1000,0,0,
                       0,0,0, 0,0,1000, 800,-600,0);
        Wheel w=new Wheel();
        w.set(100,60,300);
        w.vel.set(-60,-80,0);
        road.move(w);
        // The incline's normal is (0.6,0.8,0). No motion remains after projection.
        assertEquals(65.206,w.x,1e-6);
        assertEquals(13.608,w.y,1e-6);
        assertTrue(w.road);
        assertFalse(w.wall);
    }

    @Test public void edgeContactSlidesAndGlancingMissPasses() throws IOException {
        Road road=road(100,0,0, 100,0,1000, 1100,0,0);
        Wheel w=new Wheel();
        w.set(70,60,300);
        w.vel.set(0,-60,0);
        road.move(w);
        assertTrue(w.road);
        assertEquals(50.01,(100-w.x+2*w.y)/Math.sqrt(5),1e-6);
        assertTrue(w.x<70);
        w.set(55,60,300);
        w.vel.set(0,-60,0);
        road.move(w);
        assertFalse(w.road);
        assertEquals(0,w.y,0);
    }

    @Test public void wheelUsesStartCellAndCameraUsesDestinationCell() throws IOException {
        Road road=road(4510,0,0, 4510,0,1000, 5510,0,0,
                       0,0,0, 0,0,1000, 1000,0,0);
        Wheel w=new Wheel();
        w.set(4400,80,300);
        w.vel.set(240,-40,0);
        road.move(w);
        assertFalse(w.road);
        assertEquals(40,w.y,0);
        float[] to={4640,40,300};
        road.clip(new float[]{4400,80,300},to,50);
        assertEquals(50.01,to[1],.0001);
    }

    @Test public void floorRayReturnsFirstTriangleInMeshOrder() throws IOException {
        Road road=road(0,0,0, 0,0,1000, 1000,0,0,
                       0,80,0, 0,80,1000, 1000,80,0);
        float[] floor={300,-500,300};
        road.clip(new float[]{300,200,300},floor,1);
        assertEquals(0,floor[1],0);
    }

    @Test public void rivalGridSearchIsDirectionalAtTheWestSeam() {
        V cpu=new V(1,10,10),player=new V(-1,10,10);
        assertEquals(false,Road.checksNeighbor(cpu,player));
        assertEquals(true,Road.checksNeighbor(player,cpu));
        player.z=-1;
        assertEquals(true,Road.checksNeighbor(cpu,player));
        player.z=-4500;
        assertEquals(false,Road.checksNeighbor(cpu,player));
    }

    @Test public void rivalRaysIncludeSharedDiagonalButStopAtWheel() {
        Road.Ray ray=new Road.Ray();
        V a=new V(0,0,0),b=new V(100,0,0),c=new V(0,100,0),n=new V(0,0,1);
        V from=new V(50,50,-80),to=new V(50,50,0);
        assertTrue(ray.intersects(a,b,c,n,from,to));
        assertTrue(ray.intersects(a,b,c,n,to,from));
        to.z=-1;
        assertFalse(ray.intersects(a,b,c,n,from,to));
        to.set(55,55,80);
        assertFalse(ray.intersects(a,b,c,n,from,to));
    }

    @Test public void eachHalfOfRivalFacePushesBothCars() throws Exception {
        Race r=new Race(1,"Skyline",true,false,path -> {
            File base=new File("src/main/assets");
            if (!base.isDirectory()) base=new File("app/src/main/assets");
            try { return new FileInputStream(new File(base,path)); }
            catch (IOException e) { throw new IllegalArgumentException(e); }
        },new Random(42));
        // Set up a perpendicular approach through opposite halves of the
        // player's front-facing (+Z) wall. Only the CPU's rays are cast.
        Method transform=Race.Car.class.getDeclaredMethod("transformBox");
        transform.setAccessible(true);
        transform.invoke(r.player);
        java.lang.reflect.Field corners=Race.Car.class.getDeclaredField("corners");
        corners.setAccessible(true);
        V[] box=(V[])corners.get(r.player);
        V n=new V().sub(box[4],box[0]).unit();
        V middle=new V().set(box[4]).add(box[7],1).mul(.5);
        V before=new V().set(r.player.wheel(0));
        for (int i=0;i<4;i++) {
            r.cpu.wheel(i).set(middle).mul(.5).add(box[4+3*(i%2)],.5).add(n,i<2 ? -100 : 200);
        }
        Method collide=Race.Car.class.getDeclaredMethod("collide",Race.Car.class);
        collide.setAccessible(true);
        assertEquals(true,collide.invoke(r.cpu,r.player));
        // The first 2-unit impulse shortens the second penetration to 98.
        for (int i=0;i<4;i++) {
            assertEquals(3.96,r.cpu.wheel(i).vel.dot(n),1e-6);
            assertEquals(-3.96,r.player.wheel(i).vel.dot(n),1e-6);
        }
        assertEquals(-3.96,new V().sub(r.player.wheel(0),before).dot(n),1e-6);
    }
}
