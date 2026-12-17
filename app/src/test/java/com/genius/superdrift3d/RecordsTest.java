package com.genius.superdrift3d;

import com.badlogic.gdx.Preferences;
import java.io.*;
import java.util.Properties;
import java.lang.reflect.Proxy;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class RecordsTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    // Each new board sees only data explicitly flushed by the previous instance.
    private Records open() throws IOException {
        File save=new File(temp.getRoot(),"SuperDrift.properties");
        Properties data=new Properties();
        if (save.exists()) try (InputStream in=new FileInputStream(save)) { data.load(in); }
        Preferences prefs=(Preferences)Proxy.newProxyInstance(Preferences.class.getClassLoader(),
                new Class<?>[]{Preferences.class}, (proxy,method,args) -> {
                    String name=method.getName();
                    if (name.equals("flush")) {
                        try (OutputStream out=new FileOutputStream(save)) { data.store(out,null); }
                        return null;
                    }
                    if (name.startsWith("put")) {
                        data.setProperty((String)args[0],String.valueOf(args[1]));
                        return proxy;
                    }
                    if (name.startsWith("get")) {
                        String value=data.getProperty((String)args[0]);
                        if (value==null) return args[1];
                        if (name.equals("getBoolean")) return Boolean.valueOf(value);
                        if (name.equals("getInteger")) return Integer.valueOf(value);
                        if (name.equals("getString")) return value;
                    }
                    throw new UnsupportedOperationException(name);
                });
        return new Records(prefs);
    }

    @Test public void frameRateDefaultsTo60AndSurvivesRelaunch() throws IOException {
        assertEquals(60,open().fps());
        open().setFps(120);
        assertEquals(120,open().fps());
        open().setFps(60);
        assertEquals(60,open().fps());
        open().setFps(0);
        assertEquals(60,open().fps());
    }

    @Test public void automaticThrottleIsOptInAndSurvivesRelaunch() throws IOException {
        open().setFps(120);
        assertFalse(open().autoThrottle());
        open().setAutoThrottle(true);
        assertTrue(open().autoThrottle());
        open().setAutoThrottle(false);
        assertFalse(open().autoThrottle());
        assertEquals(120,open().fps());
    }

    @Test public void ferrariRequiresNeonArcadeVictoryAndStaysUnlocked() throws IOException {
        Records records=open();
        assertFalse(records.unlocked());
        records.result(0,true,1,120000,"Skyline");
        records.result(2,true,2,120000,"FC");
        records.result(2,false,1,115000,"HachiRoku");
        assertFalse(open().unlocked());
        records.result(2,true,1,114990,"LanEvo");
        assertTrue(open().unlocked());
        open().result(1,true,2,83000,"Ferrari");
        assertTrue(open().unlocked());
    }

    @Test public void courseScoresKeepTheirCarAndStrictMedalThresholds() throws IOException {
        open().result(1,true,1,80000,"FC");
        assertEquals(1,open().medals(1));
        open().result(1,true,1,72000,"LanEvo");
        assertEquals(2,open().medals(1));
        open().result(1,true,1,70000,"Skyline");
        assertEquals(3,open().medals(1));
        open().result(1,true,1,69990,"HachiRoku");
        open().result(1,true,1,85000,"FC");
        Records board=open();
        assertEquals(4,board.medals(1));
        assertEquals("HachiRoku",board.car(1,0));
        assertEquals(69990,board.time(1,0));
        assertEquals("LanEvo",board.car(1,2));
        assertEquals(72000,board.time(1,2));
        assertEquals(0,board.time(2,0));
        assertEquals(0,board.medals(0));
    }
    @Test public void slowestRunDropsOffAfterFiftyResults() throws IOException {
        Records board=open();
        for(int i=51;i>0;i--)board.result(0,false,1,i*1000,"FC");
        Records reloaded=open();
        assertEquals(1000,reloaded.time(0,0));
        assertEquals(50000,reloaded.time(0,49));
        assertEquals(0,reloaded.time(0,50));
    }
}
