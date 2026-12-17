package com.genius.superdrift3d;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.GL20;
import com.genius.superdrift3d.Menus.Action;
import static com.genius.superdrift3d.DriftGame.State.*;
import static com.genius.superdrift3d.Hud.*;

/** Native state transitions corresponding to RS_3D_19_sd3d_newgrounds and SuperDriftMenu. */
public final class DriftGame extends ApplicationAdapter {
    enum State { INTRO, SPONSOR, MAIN, SCORES, HELP, OPTIONS, CREDITS, COURSES, CARS, MODES,
                 LOADING, COUNTDOWN, RACING, PAUSED, RESULT, REPLAY }
    private static final String[] SONG={"rainbow","sugar","pleasures"};
    State state=INTRO;
    Art art;
    Audio audio;
    Records records;
    GlobalTimes globalTimes;
    Race race;
    private Scene scene;
    private Intro intro;
    private Menus ui;
    private Hud hud;
    private State beforePause;
    private String car="FC";
    int track=1;
    int fps;
    private int camera, countdown;
    boolean arcade=true,expert,demo,autoThrottle;
    float elapsed,time,hint,pulse;
    Action pending;
    private boolean resetClock, askedForName;
    private long loaded;
    @Override public void create(){
        art=new Art();ui=new Menus(this);hud=new Hud(art);
        records=new Records(Gdx.app.getPreferences("SuperDrift"));
        autoThrottle=records.autoThrottle();
        globalTimes=new GlobalTimes(BuildConfig.LEADERBOARD_URL,
                ((MainActivity)Gdx.app).getSharedPreferences("GlobalTimes",0));
        applyFps();
        intro=new Intro(art);audio=new Audio();
        Gdx.input.setInputProcessor(new Controls());
        resetClock=true;
    }
    @Override public void resize(int w,int h){if(w>0 && h>0)art.resize();}
    private void applyFps(){
        fps=records.fps();
        ((MainActivity)Gdx.app).requestFps(fps);
    }
    private void change(State target){
        if(state==SCORES || state==RESULT)globalTimes.close();
        state=target;elapsed=0;pending=null;ui.clear();
        Gdx.app.log("SuperDrift","Entered "+target);
    }
    private void home(){
        if(scene!=null){scene.dispose();scene=null;race=null;}
        if(demo || state==LOADING || state==PAUSED || state==RESULT || state==REPLAY || state==SPONSOR || state==RACING || state==COUNTDOWN){
            audio.stopCars();audio.stop("s321b");audio.volume(.75f);audio.music("eb01");
        }
        demo=false;camera=0;change(MAIN);
    }
    private void load(){
        audio.play("startup");audio.beginFade();change(LOADING);loaded=System.nanoTime();
    }
    private void start(){
        race=new Race(track,car,arcade,expert);
        scene=new Scene(race);
        beginCountdown();
        Gdx.app.log("SuperDrift","Course "+track+" ready after "+(System.nanoTime()-loaded)/1000000+"ms incl music fade");
    }
    private void restart(){
        if(state==COUNTDOWN)return;
        if(demo){home();return;}
        race.restart();scene.resetCamera();
        audio.stopCars();audio.stop("s321b");
        beginCountdown();
    }
    private void beginCountdown(){
        hud.resetTouches();
        camera=0;
        countdown=0;resetClock=true;
        audio.volume(.15f);audio.music(SONG[track]);
        change(COUNTDOWN);
    }
    private void pauseGame(){
        if(state==PAUSED){
            state=beforePause;
            ui.clear();pending=null;resetClock=true;
        }else if(state==RACING || state==REPLAY && !demo){
            hud.resetTouches();
            beforePause=state;state=PAUSED;ui.clear();pending=null;audio.stopCars();
        }
    }
    @Override public void pause(){
        globalTimes.scores.pause();
        if(state==COUNTDOWN)audio.pauseCountdown(true);
        if(state!=PAUSED)pauseGame();
        audio.pause();
    }
    @Override public void resume(){
        globalTimes.scores.resume();
        resetClock=true;audio.resume();
        if(state==COUNTDOWN)audio.pauseCountdown(false);
    }
    private void back(){
        pending=null;
        switch(state){
            case INTRO: case MAIN:Gdx.app.exit();break;
            case RACING: case COUNTDOWN: case PAUSED:pauseGame();break;
            case CARS:change(COURSES);break;
            case MODES:change(CARS);break;
            case REPLAY:if(!demo){change(RESULT);break;}
            default:home();
        }
    }
    private void select(int course){
        track=course;
        if(state==SCORES)ui.showPage(ui.global!=null,0);
        else change(CARS);
    }
    private void chooseCar(String name){car=name;change(MODES);}
    private void act(Action action){
        switch(action){
            case PLAY:if(state==INTRO)change(SPONSOR);else{home();audio.play("coin");}break;
            case ARCADE: case TRIAL:arcade=action==Action.ARCADE;change(COURSES);break;
            case CONTROLS:change(HELP);break;
            case OPTIONS:change(OPTIONS);break;
            case NAME:
                askedForName=true;
                ((MainActivity)Gdx.app).editRacerName(globalTimes.scores);
                break;
            case SHARE:globalTimes.scores.setEnabled(!globalTimes.scores.enabled);break;
            case AUTO_THROTTLE:
                autoThrottle=!autoThrottle;
                records.setAutoThrottle(autoThrottle);
                break;
            case FPS60:case FPS120:
                records.setFps(action==Action.FPS120?120:60);
                applyFps();
                break;
            case CREDITS:change(CREDITS);break;
            case PREV:ui.showPage(ui.global!=null,ui.page-1);break;
            case NEXT:ui.showPage(ui.global!=null,ui.page+1);break;
            case BOARD:ui.showPage(ui.global==null,0);break;
            case SCORES:ui.showPage(false,0);change(SCORES);break;
            case HOME:home();break;
            case BACK:back();break;
            case MORE:Gdx.net.openURI("https://www.newgrounds.com/game/drivinggames");break;
            case COAST:select(0);break;
            case CHERRY:select(1);break;
            case NEON:select(2);break;
            case EVO:chooseCar("LanEvo");break;
            case FC:chooseCar("FC");break;
            case SKYLINE:chooseCar("Skyline");break;
            case AE86:chooseCar("HachiRoku");break;
            case FERRARI:if(records.unlocked())chooseCar("Ferrari");else hint=3;break;
            case EASY:case EXPERT:expert=action==Action.EXPERT;load();break;
            case MUSIC:audio.toggleMusic();break;
            case SOUND:audio.toggleSound();break;
            case CAMERA:camera=(camera+1)%3;break;
            case PAUSE:case RESUME:pauseGame();break;
            case RESET:race.resetVehicle();break;
            case DEMO:demo=true;track=1;car="FC";arcade=true;expert=false;load();break;
            case RESTART:restart();break;
            case REPLAY:race.replay();scene.resetCamera();change(REPLAY);break;
        }
    }
    private void click(Action action){
        if(action==null || pending!=null)return;
        switch(action){
            case FPS60:case FPS120:case AUTO_THROTTLE:case SHARE:case NAME:
            case BOARD:case PREV:case NEXT:
            case PAUSE:case CAMERA:case RESET:case PLAY:case SOUND:case MUSIC:
                act(action);break;
            case MORE:audio.play("powerup01");act(action);break;
            default:
                if(action==Action.FERRARI && !records.unlocked()){hint=3;return;}
                pending=action;pulse=0;audio.play("powerup01");
        }
    }
    private final class Controls extends InputAdapter {
        private final int[] steering=new int[Gdx.input.getMaxPointers()];
        private boolean driving(){return !demo && (state==RACING || state==COUNTDOWN);}
        private void movePointer(int pointer,int zone){
            int old=steering[pointer];
            steering[pointer]=zone;
            if(driving() && old!=0 && old!=zone)race.player.releaseSteering(old==LEFT);
        }
        @Override public boolean touchDown(int x,int y,int pointer,int button){
            float px=art.x(x),py=art.y(y);
            steering[pointer]=driving()?hud.steeringZone(px,py):0;
            if(driving())hud.touch(pointer,px,py,true);
            if(demo && state==REPLAY){home();return true;}
            ui.point(px,py);
            click(ui.at(px,py));
            return true;
        }
        @Override public boolean mouseMoved(int x,int y){
            ui.point(art.x(x),art.y(y));return true;
        }
        @Override public boolean touchDragged(int x,int y,int pointer){
            if(driving())hud.touch(pointer,art.x(x),art.y(y),false);
            movePointer(pointer,hud.steeringZone(art.x(x),art.y(y)));
            return true;
        }
        @Override public boolean touchUp(int x,int y,int pointer,int button){
            hud.release(pointer);
            movePointer(pointer,0);
            ui.point(-1000,-1000);return true;
        }
        @Override public boolean keyDown(int key){
            // The predictive Back callback in libGDX emits only a key-down event.
            if(key!=Keys.BACK)return false;
            back();return true;
        }
        @Override public boolean keyUp(int key){
            if(demo && state==REPLAY){home();return true;}
            switch(key){
                case Keys.BACK:return true;
                case Keys.LEFT:case Keys.A:if(driving())race.player.releaseSteering(true);break;
                case Keys.RIGHT:case Keys.D:if(driving())race.player.releaseSteering(false);break;
                case Keys.ESCAPE:back();break;
                case Keys.P:pauseGame();break;
                case Keys.C:if(race!=null)act(Action.CAMERA);break;
                case Keys.SPACE:if(state==RACING)race.resetVehicle();break;
                case Keys.NUM_1:if(race!=null)restart();break;
                case Keys.PERIOD:audio.next();break;
                case Keys.NUMPAD_ADD:audio.changeVolume(.1f);break;
                case Keys.NUMPAD_SUBTRACT:audio.changeVolume(-.1f);break;
                case Keys.ENTER:if(state==INTRO || state==SPONSOR)act(Action.PLAY);break;
            }
            return true;
        }
    }
    private void simulate(int mask){
        race.tick((mask&UP)!=0,(mask&DOWN)!=0,(mask&LEFT)!=0,(mask&RIGHT)!=0,(mask&SHIFT)!=0);
        audio.events(race);
        if(state==RACING && race.finished){
            ui.showPage(false,0);
            records.result(track,arcade,race.position,race.timeMs,car);
            globalTimes.scores.finish(track,arcade,race.position,race.timeMs,car,race.lapTimes);
            change(RESULT);
            if(race.position==1 && !askedForName && globalTimes.scores.awaitingName())act(Action.NAME);
        }
    }
    // MultiText is an interval timer. A slow frame can drop physics updates
    // without delaying the cue or extending the five-second start sequence.
    private void updateCountdown(){
        int now=(int)(elapsed*100);
        if(countdown<92 && now>=92 && now<500)audio.play("s321b");
        countdown=now;
        if(countdown>=500){
            audio.stop("s321b");audio.volume(.75f);
            race.start();
            if(demo){race.attract();change(REPLAY);}
            else change(RACING);
        }
    }
    @Override public void render(){
        float interval=resetClock?0:Gdx.graphics.getDeltaTime();
        float dt=Math.min(.15f,interval);
        resetClock=false;
        time+=dt;hint-=dt;
        if(state!=PAUSED)elapsed+=state==LOADING || state==COUNTDOWN?interval:dt;
        if(pending!=null && (pulse+=dt)>=55f/60){
            Action go=pending;pending=null;act(go);
        }
        if(state==SPONSOR && elapsed>=182f/60)act(Action.PLAY);
        if(state==MAIN && elapsed>15 && pending==null){
            change(HELP);
            click(Action.DEMO);
        }
        if(state==LOADING && audio.fadeComplete(elapsed))start();
        GL20 gl=Gdx.gl;
        gl.glViewport(0,0,Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        gl.glClearColor(0,0,0,1);
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
        if(state==INTRO || state==LOADING)intro.draw(elapsed,state==LOADING);
        if(scene!=null){
            if(state!=PAUSED){
                int held=(state==RACING || state==COUNTDOWN) && !demo?hud.input(race,autoThrottle):0;
                int ticks=resetClock?0:race.frameTicks(interval);
                for(int i=0;i<ticks;i++)simulate(held);
                if(state==COUNTDOWN)updateCountdown();
                if(!resetClock)race.rendered(interval);
            }
            scene.draw(camera,state==PAUSED?0:dt,fps==120);
            if(state!=PAUSED)audio.drive(race,scene.cameraDistance());
        }
        art.begin();
        if(scene!=null && state!=PAUSED)hud.render(race,countdown*.01f,dt,demo);
        ui.draw();art.end();
    }
    @Override public void dispose(){
        globalTimes.dispose();
        if(scene!=null)scene.dispose();
        intro.dispose();audio.dispose();hud.dispose();art.dispose();
    }
}
