package com.genius.superdrift3d;

import com.badlogic.gdx.math.Vector3;
import org.junit.Test;
import java.io.*;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import static org.junit.Assert.*;

/** No GL required. Exercise every compiled constructor, then drive the real camera. */
public class SceneTest {
    private final File assets = new File(new File("src/main/assets").isDirectory()
            ? "src/main/assets" : "app/src/main/assets");

    private InputStream open(String path) {
        try { return new FileInputStream(new File(assets,path)); }
        catch (IOException e) { throw new IllegalArgumentException(path,e); }
    }

    @Test public void coastalScreensFaceTheApproachingDriver() {
        // The outside of the wall is a different mesh. With back-face culling
        // these triangles alone close the gap between the road and the sea.
        for (String name:new String[]{"RSscreen1","SD3Dscreen2"}) {
            CourseMesh wall=CourseMesh.read(open("mesh/"+name+".bin"))[0];
            Vector3 eye=name.equals("RSscreen1") ? new Vector3(-11804,-2063,66238)
                    : new Vector3(-18000,-15000,107000);
            assertTrue(wall.indices.length>0);
            for (int i=0;i<wall.indices.length;i+=3) {
                Vector3 a=vertex(wall,i),b=vertex(wall,i+1),c=vertex(wall,i+2);
                Vector3 normal=b.sub(a).crs(c.sub(a));
                assertTrue(name+" face "+i/3,normal.dot(new Vector3(eye).sub(a))>0);
            }
        }
    }

    private static Vector3 vertex(CourseMesh mesh,int corner) {
        int j=mesh.indices[corner]*3;
        return new Vector3(mesh.xyz[j]+mesh.x,mesh.xyz[j+1]+mesh.y,mesh.xyz[j+2]+mesh.z);
    }

    @Test public void coastalDecksStayCloseToTheWheelSurface() {
        Race race=new Race(0,"HachiRoku",false,false,this::open,new Random(42));
        // Probe the two downhill joins where the pavement covered the chassis.
        checkDeck(race,"T1Overpasses",-57621.53f,-1989.2f,39723.48f);
        checkDeck(race,"T1City",-6474.87f,-18172.55f,111462.84f);
    }

    private void checkDeck(Race race,String name,float x,float y,float z) {
        Road deck=new Road();
        for (CourseMesh mesh:CourseMesh.read(open("mesh/"+name+".bin"))) deck.include(mesh);
        float[] from={x,y,z}, visible={x,y-500,z}, collision=visible.clone();
        race.moveCamera(from,collision,1);
        deck.clip(from,visible,1);
        assertTrue(name,collision[1]>y-500);
        // Half a tyre diameter is enough to hide the wheel centre.
        assertEquals(name,collision[1],visible[1],50f);
    }

    @Test public void overturnedCarShowsItsRoofOnTheRoadUntilRecovery() {
        Race race=new Race(0,"HachiRoku",false,false,this::open,new Random(42));
        Race.Car c=race.player;
        for (int i=0;i<500;i++) race.tick(false,false,false,false,false);
        race.start();
        // Exchange both wheel pairs. Their heights are nearly equal whether
        // the roof or the tyres are facing the pavement.
        for (int i=0;i<4;i+=2) {
            Road.V left=new Road.V().set(c.wheel(i));
            c.wheel(i).set(c.wheel(i+1));
            c.wheel(i+1).set(left);
        }
        race.tick(false,false,false,false,false);
        float bodyY=c.y;
        float[] from={c.x,c.y,c.z},to={c.x,c.y-300,c.z};
        race.moveCamera(from,to,1);
        float surface=to[1];
        assertTrue(bodyY<surface);
        Race.Pose pose=new Race.Pose();
        pose.sample(c,1);
        assertTrue(Math.cos(pose.roll)<-.99);
        Scene.keepRoofAboveRoad(pose,125,surface,25);
        assertTrue(pose.y-125>=surface+22);
        assertEquals(bodyY,c.y,0);
        ChaseCamera camera=new ChaseCamera();
        camera.update(race,pose,2,1/60f,2f,false);
        assertTrue(camera.eye.y>surface);
        pose.y=surface+600;
        Scene.keepRoofAboveRoad(pose,125,surface,25);
        assertEquals(surface+600,pose.y,0);
        for (int i=0;i<120;i++) race.rendered(1/60f);
        assertEquals(bodyY,c.y,0);
        race.rendered(1/60f);
        pose.sample(c,.5f);
        assertTrue(pose.y>surface);
        assertTrue(Math.cos(pose.roll)>.99);
    }

    @Test public void allMeshReferencesResolve() {
        String[] files = new File(assets,"mesh").list((dir,name) -> name.endsWith(".bin"));
        assertNotNull(files);
        assertEquals(49,files.length);
        for (String file:files) {
            for (CourseMesh p:CourseMesh.read(open("mesh/"+file))) {
                for (String texture:p.materials) {
                    if (new File(assets,"img/"+texture).isFile()) continue;
                    String stem="img/"+texture.substring(0,texture.lastIndexOf('.'));
                    assertTrue(texture,new File(assets,stem+".jpg").isFile());
                    assertTrue(texture,new File(assets,stem+".alpha").isFile());
                }
                for (int i:p.indices) assertTrue(file,i<p.xyz.length/3);
                if (file.contains("Collision")) continue;
                assertEquals(file,p.indices.length,p.uvIndices.length);
                for (int i:p.uvIndices) assertTrue(file,i<p.uv.length/2);
                if (p.faceMaterials!=null) {
                    for (int m:p.faceMaterials) assertTrue(file,m<p.materials.length);
                }
            }
        }
    }

    private void checkVertex(Scene.IndexedBatch batch, CourseMesh part, int corner, boolean world) {
        int slot=batch.indices.size;
        batch.append(part,corner,world);
        int offset=(batch.indices.get(slot)&0xffff)*6;
        int v=part.indices[corner]*3, uv=part.uvIndices[corner]*2;
        assertEquals(part.xyz[v]+(world?part.x:0),batch.vertices.get(offset),0f);
        assertEquals(part.xyz[v+1]+(world?part.y:0),batch.vertices.get(offset+1),0f);
        assertEquals(part.xyz[v+2]+(world?part.z:0),batch.vertices.get(offset+2),0f);
        assertEquals(part.uv[uv],batch.vertices.get(offset+3),0f);
        assertEquals(part.uv[uv+1],batch.vertices.get(offset+4),0f);
    }

    @Test public void indexedTracksPreserveTriangleOrderAndTextureSeams() {
        boolean unsignedIndex=false;
        for (String[] course:Scene.LEVELS) {
            Map<String,Scene.IndexedBatch> batches=new HashMap<>();
            for (String model:course) {
                for (CourseMesh p:CourseMesh.read(open("mesh/"+model+".bin"))) {
                    for (int i=0;i<p.indices.length;i++) {
                        String texture=p.materials[p.faceMaterials==null?0:p.faceMaterials[i/3]];
                        checkVertex(batches.computeIfAbsent(texture,k->new Scene.IndexedBatch()),p,i,true);
                    }
                }
            }
            int indexed=0, expanded=0;
            for (Scene.IndexedBatch batch:batches.values()) {
                unsignedIndex |= batch.vertices.size/6>32768;
                indexed+=batch.vertices.size*4+batch.indices.size*2;
                expanded+=batch.indices.size*24;
            }
            assertTrue(indexed<expanded);
        }
        assertTrue("Exercise indices above the signed short range",unsignedIndex);
    }

    @Test public void indexedCarsKeepPositionsLocalToTheirPivots() {
        for (String car:new String[]{"HachiRoku","FC","LanEvo","Skyline","Ferrari"}) {
            for (CourseMesh p:CourseMesh.read(open("mesh/"+car+".bin"))) {
                Scene.IndexedBatch batch=new Scene.IndexedBatch();
                for (int i=0;i<p.indices.length;i++) checkVertex(batch,p,i,false);
            }
        }
    }

    @Test public void onlyFourWheelsSpinOnEveryCar() {
        // The AE86 names its body "chassis". The other four name it "car".
        for (String car:new String[]{"HachiRoku","FC","LanEvo","Skyline","Ferrari"}) {
            int wheels=0, bodies=0;
            for (CourseMesh p:CourseMesh.read(open("mesh/"+car+".bin"))) {
                if (p.isWheel()) {
                    assertTrue(car,p.y<0);
                    wheels++;
                } else {
                    assertTrue(car,p.y>0);
                    bodies++;
                }
            }
            assertEquals(car,4,wheels);
            assertEquals(car,1,bodies);
        }
    }

    @Test public void smokeUsesLiveContactsAndReplayWheelDisplacement() {
        Race race=new Race(1,"HachiRoku",true,false,this::open,new Random(421));
        Race.Car c=race.player;
        c.yaw=c.pitch=0;
        c.mph=90;
        c.drift=true;
        Scene.SmokePool pool=new Scene.SmokePool(250,false,new Random(10));
        pool.emit(c,c,1,false,0);
        assertEquals("Drift without tire contact",0,pool.next);
        for(int i=0;i<4;i++) {
            c.previousWheels[i].set(i,10,i<2?300:0);
            c.wheel(i).set(i,10,i<2?320:20);
            c.wheel(i).vel.set(5,2,19);
        }
        c.frontSkid=true;
        pool.emit(c,c,.5f,false,1);
        assertEquals(2,pool.next);
        assertEquals(160,pool.pool[0].z,0);
        c.rearSkid=true;
        pool.clear();
        pool.emit(c,c,1,false,2);
        assertEquals(6,pool.next);
        assertEquals(70,pool.pool[0].z,0);
        assertEquals(89,pool.pool[2].z,0);
        assertEquals(7,pool.pool[2].x,0);
        assertEquals(170,pool.pool[4].z,0);
        pool.clear();
        pool.emit(c,c,1,true,3);
        assertEquals(6,pool.next);
        assertEquals(170,pool.pool[2].z,0);
        assertEquals(90,pool.pool[4].z,0);
        assertEquals(2,pool.pool[4].x,0);
        c.mph=75;
        pool.emit(c,c,1,true,4);
        assertEquals(10,pool.next);
        c.boost=31;
        assertFalse(Scene.useBoost(c));
        c.boost=30;
        assertTrue(Scene.useBoost(c));
    }

    @Test public void smokeBlurPreservesSeparateAlphaAndGreyChannels() {
        int[] src=new int[49],tmp=new int[49];
        src[24]=90<<16|117;
        Scene.SmokeAtlas.blur(src,tmp,7,1);
        Scene.SmokeAtlas.blur(tmp,src,7,1);
        for(int i=0;i<49;i++) {
            boolean covered=Math.abs(i%7-3)<=1 && Math.abs(i/7-3)<=1;
            assertEquals(covered?10<<16|13:0,src[i]);
        }
        assertEquals(0,Scene.smokeFrame(0));
        assertEquals(0,Scene.smokeFrame(6));
        assertEquals(1,Scene.smokeFrame(7));
        assertEquals(3,Scene.smokeFrame(20));
    }

    @Test public void returningInsideKeepsTheNeonSkylineAligned() {
        for (int hz:new int[]{60,120}) {
            Race race=new Race(2,"HachiRoku",true,false,this::open,new Random(42));
            ChaseCamera camera=new ChaseCamera();
            Race.Pose car=new Race.Pose();
            float dt=1f/hz;
            boolean smooth=hz==120;
            // On the starting straight, cycle through all three cameras as
            // in the recording. The first fixed chase pans the original sky.
            int mode=0;
            for (int frame=-5*hz;frame<3*hz;frame++) {
                if (frame==0) race.start();
                if (frame==2*hz) mode=1;
                if (frame==2*hz+hz/3) mode=2;
                if (frame==2*hz+2*hz/3) mode=0;
                for (int n=race.frameTicks(dt);n>0;n--) race.tick(true,false,false,false,true);
                race.rendered(dt);
                car.sample(race.player,smooth ? race.fraction() : 1);
                camera.update(race,car,mode,dt,800f/360,smooth);
            }
            float heading=car.yaw,sky=camera.skyYaw;
            assertTrue(Math.abs(sky-heading)>1);
            for (int i=0;i<hz/2;i++) {
                camera.update(race,car,1,dt,800f/360,smooth);
                assertEquals("second inside view at "+hz+" Hz",sky,camera.skyYaw,.001f);
            }
            // The road turns immediately. The sky eases through the same angle.
            car.yaw+=.25f;
            camera.update(race,car,1,dt,800f/360,smooth);
            assertEquals(Math.cos(car.yaw),camera.right.x,.001);
            assertTrue(camera.skyYaw>sky && camera.skyYaw<sky+.25f);
            for (int i=1;i<hz/2;i++) camera.update(race,car,1,dt,800f/360,smooth);
            assertEquals(sky+.25f,camera.skyYaw,.001f);
        }
    }

    @Test public void bankedChaseAndInsideCameraUseTheVehicleAxes() {
        Race race=new Race(1,"FC",true,false,this::open,new Random(22));
        Race.Car c=race.player;
        c.x=c.y=c.z=c.yaw=0;
        c.pitch=.25f;
        c.roll=.6f;
        ChaseCamera camera=new ChaseCamera();
        camera.update(race,2,1/60f,750f/422);
        assertEquals(-1000*Math.sin(.25)+250*Math.cos(.25)*Math.cos(.6),camera.eye.y,.001);
        assertEquals(-1000*Math.cos(.25),camera.eye.z,.001);
        camera.update(race,1,1/60f,750f/422);
        assertEquals(100,camera.eye.y,0);
        assertEquals(Math.cos(.25)*Math.cos(.6),camera.up.y,.001);
        assertEquals(100,camera.depth(0,100+100*(float)Math.sin(.25),100*(float)Math.cos(.25)),.001);
        Vector3 near=new Vector3(0,100+100*(float)Math.sin(.25),100*(float)Math.cos(.25));
        assertEquals(-1,near.prj(camera.projection).z,.001);
    }

    @Test public void chaseFramesTheWholeCarOnTheFirstFrameAfterReset() {
        Race race=new Race(0,"HachiRoku",false,false,this::open,new Random(42));
        Race.Car car=race.player;
        ChaseCamera camera=new ChaseCamera();
        race.start();
        // The car is pointing across the road just before the reset. The old
        // camera can be less than a car length from the new grid position.
        Race.Pose old=new Race.Pose();
        old.set(car);
        old.yaw+=(float)Math.PI/2;
        old.x+=850*(float)Math.sin(old.yaw);
        old.z+=850*(float)Math.cos(old.yaw);
        camera.update(race,old,2,1/120f,16f/9,true);
        race.resetVehicle();
        camera.update(race,car,0,1/120f,16f/9,true);
        Vector3 point=new Vector3();
        for (CourseMesh mesh:CourseMesh.read(open("mesh/HachiRoku.bin"))) {
            for (int i=0;i<mesh.xyz.length;i+=3) {
                point.set(mesh.xyz[i]+mesh.x,mesh.xyz[i+1]+mesh.y,mesh.xyz[i+2]+mesh.z)
                        .rotateRad(Vector3.Y,car.yaw).add(car.x,car.y,car.z).prj(camera.projection);
                assertTrue(Math.abs(point.x)<1 && Math.abs(point.y)<1 && Math.abs(point.z)<1);
            }
        }
    }

    @Test public void introLightGradientUsesTheThreeAuthoredStops() {
        float[] gold=Intro.ramp(0xffb50e,90,81);
        // Packed vertex colours are ABGR. libGDX reserves the low alpha bit.
        assertEquals(0xfe022230,Float.floatToRawIntBits(gold[0]));
        assertEquals(0xfe0eb5ff,Float.floatToRawIntBits(gold[223]));
        assertEquals(0xfee6f7ff,Float.floatToRawIntBits(gold[255]));
    }

    @Test public void framingSurvivesHillsAndWideViewport() {
        Vector3 v=new Vector3();
        for (int course=0; course<3; course++) {
            Race race=new Race(course,"LanEvo",true,false,this::open,new Random(421));
            Race.Car c=race.player;
            ChaseCamera wide=new ChaseCamera(), original=new ChaseCamera();
            for (int t=-500;t<3600;t++) {
                if (t==0) race.start();
                race.tick(true,false,false,false,false);
                if ((t+500)%5==1 || (t+500)%5==3) continue;
                float aspect=750f/422f;
                wide.update(race,0,1/60f,2.2f);
                original.update(race,0,1/60f,aspect);
                v.set(c.x,c.y,c.z).prj(wide.projection);
                assertTrue(Math.abs(v.x)<.6 && Math.abs(v.y)<.6 && v.z>-1 && v.z<1);
                float x=v.x*2.2f,y=v.y;
                v.set(c.x,c.y,c.z).prj(original.projection);
                assertEquals(y,v.y,.001f);
                assertEquals(x,v.x*aspect,.001f);
            }
        }
    }
}
