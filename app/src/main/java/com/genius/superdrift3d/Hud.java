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
    void dispose(){dial.dispose();circle.dispose();}
    private boolean key(int code){return Gdx.input.isKeyPressed(code);}
    int steeringZone(float x,float y){
        if(y<a.bottom-115 || x>=a.safeLeft+192)return 0;
        return x<a.safeLeft+86?LEFT:RIGHT;
    }
    static int pedalZone(float fromRight,boolean expert){
        if(fromRight<92)return UP;
        if(fromRight<177)return DOWN;
        if(!expert && fromRight<266)return SHIFT;
        return 0;
    }
    int input(boolean expert){
        int bits=0;
        if(key(Keys.UP)||key(Keys.W))bits|=UP;
        if(key(Keys.DOWN)||key(Keys.S))bits|=DOWN;
        if(key(Keys.LEFT)||key(Keys.A))bits|=LEFT;
        if(key(Keys.RIGHT)||key(Keys.D))bits|=RIGHT;
        if(key(Keys.SHIFT_LEFT)||key(Keys.SHIFT_RIGHT))bits|=SHIFT;
        for(int i=0;i<Gdx.input.getMaxPointers();i++)if(Gdx.input.isTouched(i)){
            float x=a.x(Gdx.input.getX(i)),y=a.y(Gdx.input.getY(i));
            if(y<a.bottom-115)continue;
            bits|=steeringZone(x,y);
            bits|=pedalZone(a.safeRight-x,expert);
        }
        held=bits;
        return bits;
    }
    private void control(int bit,float x,String label){
        float y=a.bottom-58;
        boolean on=(held&bit)!=0;
        a.box(x,y,76,66,on?ICE:WHITE,on?.96f:.48f);
        a.box(x,y,73,63,on?0x003757:BLACK,on?.86f:.63f);
        if(bit==LEFT||bit==RIGHT)a.pic(bit==LEFT?"left_arrow.png":"right_arrow.png",x,y,35,35,1);
        else a.txt(label,x,y,0,17);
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
            gauge(a.safeRight-79,a.bottom-79,car,dt);
            return;
        }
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
        float gx=a.safeRight-79,gy=a.bottom-180;
        gauge(gx,gy,car,dt);
        if(demo)return;
        control(LEFT,a.safeLeft+44,"");
        control(RIGHT,a.safeLeft+128,"");
        control(UP,a.safeRight-46,"GAS");
        control(DOWN,a.safeRight-130,"BRAKE");
        if(!race.expert)control(SHIFT,a.safeRight-214,"DRIFT");
    }
    private void gauge(float x,float y,Race.Car car,float dt){
        a.tint(WHITE,1);
        a.batch.draw(dial,x-80,422-y-80,160,160);
        for(int i=0;i<=45;i++){
            float angle=-230+280*i/45f;
            float u=(float)cos(toRadians(angle)),v=(float)sin(toRadians(angle));
            boolean major=i%5==0;
            a.line(x+u*69,y+v*69,6,major?3:1,angle,i>=35?0xcc0000:0,1);
        }
        for(int i=0;i<=9;i++){
            double angle=toRadians(-230+280*i/9f);
            a.txt(DIGITS[i],x+(float)cos(angle)*55,y+(float)sin(angle)*55,2,12);
        }
        a.box(x,y-35,14,14,0,1);a.box(x,y+25,46,20,0,1);
        a.pic("logo02a.png",x,y-16,86,22,1);
        a.txt(car.gear<0?"R":car.gear==0?"N":DIGITS[car.gear],x,y-35,2,12);
        a.text(Integer.toString((int)abs(car.mph)),x-21,y+25,2,20,0xffcc33,false);
        a.txt("MPH",x,y+43,2,12);a.txt("RPM",x,y+55,2,12);
        needle+=(-230+car.rpm*(280f/7700)-needle)*(1-(float)pow(.9,dt*60));
        a.line(x,y,63,3,needle,0xcc0000,1);
    }
}
