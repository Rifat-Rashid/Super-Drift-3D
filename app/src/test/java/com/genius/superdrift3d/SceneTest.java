package com.genius.superdrift3d;

import com.badlogic.gdx.math.Vector3;
import org.junit.Test;
import java.io.*;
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
