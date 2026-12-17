package com.genius.superdrift3d;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import static com.genius.superdrift3d.Art.*;
import static java.lang.Math.*;

/** Touch zones live in extended stage space, including the extra width on phones. */
final class Hud {
    static final int UP=1, DOWN=2, LEFT=4, RIGHT=8, SHIFT=16;
    private final Art a;
    private final Texture dial;
    private final DrivePad pad=new DrivePad();
    private final boolean[] gasStart=new boolean[Gdx.input.getMaxPointers()];
    private final Pixmap circle;
    private static final String[] DIGITS={"0","1","2","3","4","5","6","7","8","9"};
    private float needle;
    int held;
    Hud(Art a){
        this.a=a;
        circle=new Pixmap(320,320,Pixmap.Format.RGBA8888);
        circle.setBlending(Pixmap.Blending.None);
        circle.setColor(0x000000ff);circle.fillCircle(160,160,154);
        circle.setColor(0x9999996b);circle.fillCircle(160,160,150);
        circle.setColor(0x000000dc);circle.fillCircle(160,160,132);
        circle.setColor(0xb9b9b9a9);circle.fillCircle(160,160,130);
        circle.setColor(0x000000ff);circle.fillCircle(160,160,20);
        dial=new Texture(new PixmapTextureData(circle,circle.getFormat(),false,false,true));
        dial.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
    }
    void dispose(){dial.dispose();circle.dispose();pad.dispose();}
    private boolean key(int code){return Gdx.input.isKeyPressed(code);}
    int steeringZone(float x,float y){
        return DrivePad.steering(x-a.safeLeft,a.bottom-y);
    }
    void touch(int pointer,float x,float y,boolean start){
        int pedal=DrivePad.pedal(a.safeRight-x,a.bottom-y,false);
        gasStart[pointer]=start?pedal==UP:gasStart[pointer] && (pedal==UP || pedal==SHIFT);
    }
    void release(int pointer){gasStart[pointer]=false;}
    void resetTouches(){java.util.Arrays.fill(gasStart,false);held=0;}

    // Only a continuous slide starting on Gas can carry throttle into Drift.
    static int pedalInput(int pedal,boolean startedOnGas){
        return pedal==SHIFT && startedOnGas?UP|SHIFT:pedal;
    }
    static int driveInput(int bits,boolean autoThrottle,Race.Car car){
        if(!autoThrottle)return bits;
        // Brake needs Gas released. After reversing, the engine also needs
        // one update with both pedals released to leave reverse gear.
        if((bits&DOWN)!=0 || car.braking && car.gear<0)return bits&~UP;
        return bits|UP;
    }
    int input(Race race,boolean autoThrottle){
        int bits=0;
        if(key(Keys.UP)||key(Keys.W))bits|=UP;
        if(key(Keys.DOWN)||key(Keys.S))bits|=DOWN;
        if(key(Keys.LEFT)||key(Keys.A))bits|=LEFT;
        if(key(Keys.RIGHT)||key(Keys.D))bits|=RIGHT;
        if(key(Keys.SHIFT_LEFT)||key(Keys.SHIFT_RIGHT))bits|=SHIFT;
        for(int i=0;i<Gdx.input.getMaxPointers();i++)if(Gdx.input.isTouched(i)){
            float x=a.x(Gdx.input.getX(i)),y=a.y(Gdx.input.getY(i));
            bits|=steeringZone(x,y);
            bits|=pedalInput(DrivePad.pedal(a.safeRight-x,a.bottom-y,race.expert),gasStart[i]);
        }
        held=driveInput(bits,autoThrottle,race.player);
        return held;
    }
    void render(Race race,float elapsed,float dt,boolean demo){
        Race.Car car=race.player;
        float x=a.safeLeft+4;
        if(race.replaying){
            a.rect(a.left,a.top,a.right-a.left,42,BLACK,.65f);
            a.rect(a.left,a.bottom-42,a.right-a.left,42,BLACK,.65f);
            a.txt(demo?"DEVELOPER REPLAY":"REPLAY",375,a.top+20,3,24);
            a.text(Records.clock(race.replayMs),x,a.top+20,3,14,WHITE,false);
        }
        // The original only hides the timing fields at the finish. CarReplay
        // continues feeding the tachometer while the result menu is open.
        if(race.replaying || race.finished){
            gauge(a.safeRight-79,a.bottom-79,car,dt,1);
            return;
        }
        a.rect(a.left,a.top,x-a.left+222,43+16*race.laps,0x081429,.45f);
        a.text("POSITION: "+race.position,x,a.top+14,3,14,WHITE,false);
        a.text(race.started?"TOTAL: "+Records.clock(race.timeMs):"TOTAL TIME: ",x,a.top+30,3,14,WHITE,false);
        for(int i=0;i<race.laps;i++){
            int time=race.lapTimes[i];
            a.text("LAP "+(i+1)+":"+(time>0?" "+Records.clock(time):""),x,a.top+46+16*i,3,14,WHITE,false);
        }
        if(!race.started){
            String word=elapsed<2?"3":elapsed<3?"2":elapsed<4?"1":"GO";
            a.box(375,178,word.length()*64+4,60,BLACK,1);
            a.txt(word,375,178,4,64);
        }
        if(demo)gauge(a.safeRight-79,a.bottom-180,car,dt,1);
        else{
            gauge(a.safeRight-170,a.bottom-50,car,dt,.59f);
            pad.draw(a,held,race.expert,race.started);
        }
    }
    private void gauge(float x,float y,Race.Car car,float dt,float scale){
        a.tint(WHITE,1);
        a.batch.draw(dial,x-80*scale,422-y-80*scale,160*scale,160*scale);
        for(int i=0;i<=45;i++){
            float angle=-230+280*i/45f;
            float u=(float)cos(toRadians(angle)),v=(float)sin(toRadians(angle));
            boolean major=i%5==0;
            a.line(x+u*69*scale,y+v*69*scale,6*scale,(major?3:1)*scale,angle,i>=35?0xcc0000:0,1);
        }
        for(int i=0;i<=9;i++){
            double angle=toRadians(-230+280*i/9f);
            a.txt(DIGITS[i],x+(float)cos(angle)*55*scale,y+(float)sin(angle)*55*scale,2,12*scale);
        }
        a.box(x,y-35*scale,14*scale,14*scale,0,1);
        a.pic("logo02a.png",x,y-16*scale,86*scale,22*scale,1);
        a.txt(car.gear<0?"R":car.gear==0?"N":DIGITS[car.gear],x,y-35*scale,2,12*scale);
        float speedSize=Math.max(15,20*scale);
        a.box(x,y+25*scale,2.3f*speedSize,speedSize,0,1);
        a.text(Integer.toString((int)abs(car.mph)),x,y+25*scale,2,speedSize,0xffcc33,true);
        a.txt("MPH",x,y+45*scale,2,12*scale);
        if(scale==1)a.txt("RPM",x,y+55,2,12);
        needle+=(-230+car.rpm*(280f/7700)-needle)*(1-(float)pow(.9,dt*60));
        a.line(x,y,63*scale,3*scale,needle,0xcc0000,1);
    }
}
