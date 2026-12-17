package com.genius.superdrift3d;

import com.badlogic.gdx.Preferences;

/** SuperDriftSave plus an on-device replacement for the Newgrounds board. */
final class Records {
    static final String[] TRACKS={"COASTAL CITY","CHERRY MOUNTAIN","NEON GOOD TIMES"};
    static final String[] MEDALS={"BRONZE","SILVER","GOLD","TAKUMI SPECIAL"};
    private static final int[][] LIMITS={{140,130},{80,72,70},{115,110}};
    private final Preferences prefs;
    Records(Preferences prefs){this.prefs=prefs;}
    int fps(){return prefs.getInteger("target_fps",60)==120?120:60;}
    void setFps(int fps){
        prefs.putInteger("target_fps",fps==120?120:60);
        prefs.flush();
    }
    boolean autoThrottle(){return prefs.getBoolean("auto_throttle",false);}
    void setAutoThrottle(boolean enabled){
        prefs.putBoolean("auto_throttle",enabled);
        prefs.flush();
    }
    boolean unlocked(){return prefs.getBoolean("ferrari_unlocked",false);}
    int medals(int track){return prefs.getInteger("medals"+track,0);}
    int time(int track,int index){return prefs.getInteger("time"+track+"."+index,0);}
    String car(int track,int index){return prefs.getString("car"+track+"."+index,"");}
    void result(int track, boolean arcade, int position, int ms, String car){
        if(position!=1 || ms<=0)return;
        if(track==2 && arcade)prefs.putBoolean("ferrari_unlocked",true);
        int m=1;
        for(int seconds:LIMITS[track])if(ms<seconds*1000)m++;
        prefs.putInteger("medals"+track,Math.max(m,medals(track)));
        for(int i=0;i<50;i++){
            int old=time(track,i);
            if(old!=0 && old<=ms)continue;
            String previous=car(track,i);
            prefs.putInteger("time"+track+"."+i,ms);
            prefs.putString("car"+track+"."+i,car);
            if(old==0)break;
            ms=old;car=previous;
        }
        prefs.flush();
    }
    static String clock(int t){
        return (t>=3600000 ? pair(t/3600000)+":" : "")+pair(t/60000%60)+":"+pair(t/1000%60)+":"+pair(t/10%100);
    }
    private static String pair(int n){return n<10?"0"+n:Integer.toString(n);}
}
