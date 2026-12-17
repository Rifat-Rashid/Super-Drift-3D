package com.genius.superdrift3d;

import static com.genius.superdrift3d.Art.*;
import static com.genius.superdrift3d.DriftGame.State.*;
import static com.genius.superdrift3d.Records.*;

final class Menus {
    enum Action {
        PLAY, ARCADE, TRIAL, SCORES, CONTROLS, OPTIONS, FPS60, FPS120, CREDITS, MORE, BACK, HOME, MUSIC, SOUND,
        COAST, CHERRY, NEON, EVO, FC, SKYLINE, AE86, FERRARI, EASY, EXPERT,
        DEMO, CAMERA, RESET, PAUSE, RESUME, RESTART, REPLAY, NEXT, PREV, BOARD, AUTO_THROTTLE, SHARE, NAME
    }
    private static final String[] NAMES={"ARCADE","TIME TRIALS","SCOREBOARD","CONTROLS","OPTIONS","CREDITS"};
    private static final Action[] MAIN_ACTIONS={Action.ARCADE,Action.TRIAL,Action.SCORES,Action.CONTROLS,Action.OPTIONS,Action.CREDITS};
    private static final String[] CAR_IMAGES={"lanevo_button.jpg","fc_button.jpg","skyline_button.jpg","ae86_button.jpg","ferrari_button.jpg"};
    private static final Action[] CAR_ACTIONS={Action.EVO,Action.FC,Action.SKYLINE,Action.AE86,Action.FERRARI};
    private static final String[] DIFFICULTY={"BEGINNER","INTERMEDIATE","BEGINNER","EXPERT","INTERMEDIATE"};
    private static final String[] ROLES={"CREATIVE DIRECTOR","LEAD PROGRAMMER","ASSISTANT PROGRAMMER","LEAD LEVEL DESIGN","ASSISTANT LEVEL DESIGN","LEAD ARTIST","ASSISTANT ARTIST"};
    private static final String[] HELP={"GAS / BRAKE    -    UP / DOWN OR W / S","STEER    -    LEFT / RIGHT OR A / D","CAM    -    CHANGE CAMERA (C)","RESET    -    RESET CAR (SPACE)","PAUSE    -    PAUSE GAME (P)","EASY DRIFT    -    HOLD GAS, STEER AND TAP DRIFT OR SHIFT","COUNTER DRIFT    -    QUICKLY DOUBLE TAP IN THE OPPOSITE","DIRECTION OF YOUR CURRENT DRIFT. 5 FRAME LINK."};
    private static final String[] EASY_HELP={"EASY DRIFT - FOR NOVICE DRIVERS","","HOLD GAS AND STEER INTO A TURN.","SLIDE FROM GAS TO DRIFT OR TAP SHIFT.","COUNTER STEER TO CONTROL YOUR DRIFT.","","GIVES SMALL SPEED BOOST."};
    private static final String[] EXPERT_HELP={"EXPERT DRIFT - FOR EXPERIENCED DRIVERS","","RELEASE ACCELERATE FOR 1 SECOND, THEN","STEER HARD AND STEP ON THE GAS.","","COUNTER STEER TO CONTROL YOUR DRIFT.","","GIVES BIG SPEED BOOST."};
    private static final String[] EASY_AUTO_HELP={"EASY DRIFT - AUTOMATIC THROTTLE","","STEER INTO A TURN AND TAP DRIFT","OR PRESS SHIFT.","COUNTER STEER TO CONTROL YOUR DRIFT.","","GIVES SMALL SPEED BOOST."};
    private static final String[] EXPERT_AUTO_HELP={"EXPERT DRIFT - AUTOMATIC THROTTLE","","AT SPEED, BRAKE BRIEFLY, THEN STEER","HARD AND RELEASE BRAKE ABOVE 60 MPH.","","COUNTER STEER TO CONTROL YOUR DRIFT.","","GIVES BIG SPEED BOOST."};
    private final Art a;
    private final DriftGame g;
    private final Flag flag=new Flag();
    private final Action[] actions=new Action[32];
    private final float[] regions=new float[128];
    private int count;
    int page;
    GlobalTimes.Slot global;
    void showPage(boolean online,int index){
        page=Math.max(0,Math.min(4,index));
        global=online?g.globalTimes.open(g.track,page):null;
        if(!online)g.globalTimes.close();
        clear();
    }
    private float mx=-1000,my=-1000;
    Menus(DriftGame game){this.g=game;a=game.art;}
    void clear(){count=0;mx=-1000;}
    void point(float x,float y){mx=x;my=y;}
    Action at(float x,float y){
        for(int i=count-1;i>=0;i--){
            int p=i*4;
            if(Math.abs(x-regions[p])<=regions[p+2] && Math.abs(y-regions[p+1])<=regions[p+3])return actions[i];
        }
        return null;
    }
    private void hit(Action action,float x,float y,float w,float h){
        int p=count*4;actions[count++]=action;
        regions[p]=x;regions[p+1]=y;regions[p+2]=w/2;regions[p+3]=h/2;
    }
    private void highlight(Action action,float x,float y,float w,float h){
        if(g.pending==action && ((int)(g.pulse*12)&1)==1)a.box(x,y,w,h,WHITE,.75f);
        if(Math.abs(x-mx)<w/2 && Math.abs(y-my)<h/2 || g.pending==action){
            a.rect(x-w/2-4,y-h/2-4,w+8,4,ICE,.8f);
            a.rect(x-w/2-4,y+h/2,w+8,4,ICE,.8f);
            a.rect(x-w/2-4,y-h/2,4,h,ICE,.8f);
            a.rect(x+w/2,y-h/2,4,h,ICE,.8f);
        }
        hit(action,x,y,w,g.state==RESULT && g.race.position==1 ? 32 : Math.max(h,39));
    }
    private void button(Action act,String title,float x,float y,float w){
        a.box(x,y,w,27,BLACK,1);
        a.txt(title,x,y,4,24);
        highlight(act,x,y,w,27);
    }
    private void small(Action act,String title,float x,float y,float w){
        a.box(x,y,w,25,BLACK,.83f);
        a.txt(title,x,y,0,15);
        highlight(act,x,y,w,25);
    }
    private void sounds(){
        boolean dark=g.race!=null;
        float x=dark?a.safeRight-19:Math.min(a.safeRight-17,740);
        float y=dark?a.top+22:14;
        a.pic(dark?"speakerW.png":"speakerB.png",x,y,20,20,g.audio.soundOn?.65f:.15f);
        a.pic(dark?"musicW.png":"musicB.png",x-40,y,20,20,g.audio.musicOn?.65f:.15f);
        hit(Action.MUSIC,x-40,y,40,44);hit(Action.SOUND,x,y,40,44);
    }
    void draw(){
        count=0;
        switch(g.state){
            case INTRO:
                a.box(375,408,76,28,BLACK,.85f);a.txt("PLAY",375,409,2,20);
                hit(Action.PLAY,375,396,180,66);return;
            case SPONSOR:
                a.pic("sponsor.png",375,211);hit(Action.PLAY,375,211,800,500);return;
            case LOADING: return;
            case COUNTDOWN: case RACING:
                if(!g.demo){
                    sounds();
                    if(g.state==RACING)hit(Action.PAUSE,a.safeRight-DrivePad.PAUSE_X,a.top+22,46,44);
                    hit(Action.CAMERA,a.safeRight-DrivePad.CAMERA_X,a.top+22,46,44);
                    hit(Action.RESET,a.safeRight-DrivePad.RESET_X,a.top+22,46,44);
                }
                return;
            case PAUSED:
                a.rect(a.left,a.top,a.right-a.left,a.bottom-a.top,0,.65f);
                button(Action.RESUME,"RESUME",375,100,250);
                button(Action.HOME,"MAIN MENU",375,140,250);
                button(Action.RESTART,"RESTART",375,180,250);
                if(!g.arcade)button(Action.MORE,"MORE GAMES",375,220,250);
                sounds();return;
            case REPLAY:
                if(g.demo)a.txt("TAP TO RETURN",375,a.bottom-21,4,22);
                else{
                    button(Action.HOME,"MAIN MENU",a.safeLeft+130,a.bottom-21,250);
                    button(Action.RESTART,"RESTART",a.safeLeft+400,a.bottom-21,250);
                    small(Action.CAMERA,"CAM",a.safeRight-45,a.top+20,72);
                }
                return;
            case RESULT: results();sounds();return;
        }
        // Preserve the full original wireframe and reflect its edges into the side margins.
        a.pic("menu.jpg",375,211);
        if(a.left<0){a.pic("menu.jpg",-375,211,-750,422,1);a.pic("menu.jpg",1125,211,-750,422,1);}
        if(a.top<0){a.pic("menu.jpg",375,-211,750,-422,1);a.pic("menu.jpg",375,633,750,-422,1);}
        flag.draw(a,g.time,g.state==MAIN?25:g.state==COURSES?10:5);
        switch(g.state){
            case MAIN:
                a.pic("logo01.png",375,50);
                for(int i=0;i<MAIN_ACTIONS.length;i++)button(MAIN_ACTIONS[i],NAMES[i],375,130+i*40,360);
                break;
            case OPTIONS:
                a.pic("logo01.png",375,50);
                a.box(375,232,458,270,BLACK,.91f);
                a.txt("OPTIONS",375,119,4,26);
                rateButton(Action.FPS60,275,"60 FPS",g.fps==60);
                rateButton(Action.FPS120,475,"120 FPS",g.fps==120);
                a.txt(g.fps==120?"SMOOTH MOTION ON SUPPORTED DISPLAYS":"STANDARD",375,197,0,15);
                toggle(Action.AUTO_THROTTLE,"AUTOMATIC THROTTLE",236,g.autoThrottle);
                if(g.globalTimes.configured()){
                    ScoreSync scores=g.globalTimes.scores;
                    toggle(Action.SHARE,"SHARE BEST TIMES",284,scores.enabled);
                    if(scores.enabled){
                        a.box(375,332,378,39,WHITE,.16f);
                        a.field(scores.name.isEmpty()?"SET GLOBAL NAME":scores.name,201,332,0,17,WHITE,232);
                        a.text(scores.renamePending()?"PENDING":"EDIT",511,332,0,15,ICE,true);
                        highlight(Action.NAME,375,332,378,39);
                    }else a.txt("NEW TIMES STAY ON THIS DEVICE",375,332,0,14);
                }else a.txt("LOCAL SCORES ONLY",375,305,0,15);
                break;
            case COURSES:
                tile(Action.CHERRY,"cm_button.jpg",225,110,"BEGINNER");
                tile(Action.COAST,"cc_button.jpg",525,110,"INTERMEDIATE");
                tile(Action.NEON,"ngt_button.jpg",375,320,"EXPERT");break;
            case CARS:
                for(int i=0;i<5;i++)tile(CAR_ACTIONS[i],CAR_IMAGES[i],i<3?155+i*220:265+(i-3)*220,i<3?110:300,DIFFICULTY[i]);
                if(!g.records.unlocked())a.pic("padlock.png",483,283,96,96,.77f);
                if(g.hint>0){a.box(375,204,475,29,0,.95f);a.txt("WIN NEON GOOD TIMES IN ARCADE TO UNLOCK",375,204,0,16);}
                break;
            case MODES:
                a.box(375,50,450,27,0,1);a.txt("SELECT DRIFT MODE",375,50,4,24);
                drift(185,Action.EASY,"EASY MODE",g.autoThrottle?EASY_AUTO_HELP:EASY_HELP);
                drift(565,Action.EXPERT,"EXPERT MODE",g.autoThrottle?EXPERT_AUTO_HELP:EXPERT_HELP);break;
            case HELP:
                a.box(375,172,538,314,0,.85f);
                a.txt("CONTROLS",375,41,0,16);
                for(int i=0;i<HELP.length;i++)a.text(HELP[i],137,78+i*30,0,14,WHITE,false);
                button(Action.DEMO,"DEVELOPER REPLAY",375,362,390);break;
            case CREDITS:
                a.box(375,196,502,352,0,.86f);
                a.txt("CREDITS",375,40,0,14);
                a.txt("DEDICATED TO MY GRANDMOTHER JOAN RAFFMAN, 1931 - 2011.",375,65,0,13);
                a.txt("DEVELOPED BY",221,100,0,12);
                a.pic("rumblesushi3D2s.png",403,100);
                for(int i=0;i<7;i++){
                    a.txt(ROLES[i],375,132+34*i,0,12);
                    a.text(i<4?"JOE RAFFMAN":"SUSAN PAWLETT",375,146+34*i,0,12,ICE,true);
                }
                break;
            case SCORES:
                small(Action.CHERRY,TRACKS[1],150,20,190);
                small(Action.COAST,TRACKS[0],375,20,190);
                small(Action.NEON,TRACKS[2],600,20,190);
                board(375,206);break;
        }
        if(g.state==COURSES || g.state==CARS || g.state==MODES){
            if(g.arcade){
                small(Action.BACK,"BACK",644,405,200);
            }else{
                small(Action.MORE,"MORE GAMES",644,405,200);
                small(Action.BACK,"BACK",142,405,96);
            }
        }else if(g.state!=MAIN)button(Action.BACK,"BACK",375,400,104);
        sounds();
    }
    private void rateButton(Action action,float x,String text,boolean selected){
        a.box(x,160,178,42,selected?ICE:WHITE,selected?1:.16f);
        a.text(text,x,160,4,22,selected?BLACK:WHITE,true);
        highlight(action,x,160,178,42);
    }
    private void toggle(Action action,String title,float y,boolean enabled){
        a.box(375,y,378,39,WHITE,.16f);
        a.text(title,201,y,0,17,WHITE,false);
        a.text(enabled?"ON":"OFF",520,y,4,21,enabled?ICE:WHITE,true);
        highlight(action,375,y,378,39);
    }
    private void drift(float x,Action act,String name,String[] lines){
        a.box(x,244,360,200,BLACK,.65f);
        a.box(x,136,360,27,BLACK,1);a.txt(name,x,136,4,24);
        for(int i=0;i<lines.length;i++)a.text(lines[i],x-174,172+i*17,0,12,WHITE,false);
        highlight(act,x,233,360,221);
    }
    private void tile(Action act,String file,float x,float y,String difficulty){
        float w=a.get(file).getWidth(),h=a.get(file).getHeight();
        a.pic(file,x,y);a.txt(difficulty,x,y+h/2-9,3,14);
        highlight(act,x,y,w,h);
    }
    private void board(float x,float y){
        a.box(x,y,434,318,0,.89f);
        a.txt(TRACKS[g.track],x,y-129,4,20);
        boolean online=global!=null;
        ScoreSync scores=g.globalTimes.scores;
        GlobalTimes.Page data=online?global.page:null;
        a.text("<",x-111,y-99,0,22,ICE,true);
        a.txt(online?"GLOBAL BEST TIMES":"LOCAL BEST TIMES",x,y-99,0,15);
        a.text(">",x+111,y-99,0,22,ICE,true);
        hit(Action.BOARD,x,y-99,284,39);
        if(page>0)small(Action.PREV,"<<",x-164,y+135,76);
        if(page<4 && (online?data!=null && data.hasNext:g.records.time(g.track,(page+1)*10)!=0))
            small(Action.NEXT,">>",x+164,y+135,76);
        for(int j=0;j<10;j++){
            int i=j+page*10;
            int t=online?(data==null?0:data.times[j]):g.records.time(g.track,i);
            float row=y-74+j*20;
            int color=i==0?0xffcc33:WHITE;
            if(online && t!=0 && !scores.playerId.isEmpty() && scores.playerId.equals(data.ids[j])){
                a.box(x,row,412,19,ICE,.20f);
                color=ICE;
            }
            a.text(Integer.toString(i+1),x-186,row,3,14,color,false);
            if(online){
                if(t!=0){
                    a.field(data.names[j],x-151,row,0,14,color,147);
                    a.field(data.cars[j],x+4,row,0,13,color,86);
                }
                a.field(t==0?"--:--:--":clock(t),x+98,row,3,14,color,106);
            }else{
                a.text(g.records.car(g.track,i),x-138,row,0,15,color,false);
                a.text(t==0?"--:--:--":clock(t),x+60,row,3,14,color,false);
            }
        }
        if(online){
            String status=global.loading?"UPDATING":global.unavailable?(data==null?"OFFLINE":"SAVED TIMES")
                    :data==null || data.times[0]==0?"NO TIMES YET":"GLOBAL";
            if(scores.enabled){
                a.text(status,x,y+122,0,12,WHITE,true);
                a.text(scores.name.isEmpty()?"SET GLOBAL NAME":scores.renamePending()?"NAME PENDING":"EDIT GLOBAL NAME",x,y+143,0,14,ICE,true);
                hit(Action.NAME,x,y+135,212,40);
            }else a.text(status,x,y+133,0,14,ICE,true);
            return;
        }
        int n=g.records.medals(g.track);
        String status=g.state==RESULT?scores.status(g.track):null;
        if(n!=0)a.text(MEDALS[n-1],x,y+(status==null?133:125),3,14,ICE,true);
        if(status!=null && scores.awaitingName()){
            a.text("SET GLOBAL NAME",x,y+145,0,13,ICE,true);
            hit(Action.NAME,x,y+135,212,40);
        }else if(status!=null)a.text(status,x,y+145,0,13,WHITE,true);
    }
    private void results(){
        boolean win=g.race.position==1;
        if(!win){
            a.box(150,190,300,255,0,.75f);
            a.pic("lose.png",150,90);
            a.txt(clock(g.race.timeMs),150,132,1,24);
            button(Action.REPLAY,"VIEW REPLAY",150,160,255);
            button(Action.HOME,"MAIN MENU",150,200,250);
            button(Action.RESTART,"RESTART",150,240,250);
            return;
        }
        board(219,210);
        // Keep the result commands above the tachometer on a 750 x 422 screen.
        float panelHeight=g.arcade ? 168 : 200;
        a.box(586,51+panelHeight/2,300,panelHeight,0,.75f);
        boolean champion=g.track==2 && g.arcade;
        if(champion)a.pic("winner.png",586,73,288,24,1);
        else a.pic("win.png",586,73);
        a.txt(clock(g.race.timeMs),586,104,1,24);
        button(Action.REPLAY,"VIEW REPLAY",586,135,255);
        button(Action.HOME,"MAIN MENU",586,167,255);
        button(Action.RESTART,"RESTART",586,199,255);
        if(!g.arcade)button(Action.MORE,"MORE GAMES",586,231,255);
        if(champion){
            a.box(219,393,434,31,0,.9f);
            a.txt((int)g.elapsed%2==0?"CONGRATULATIONS YOU ARE THE CHAMPION!":"FERRARI TESTAROSSA NOW UNLOCKED!",219,393,0,16);
        }
    }
}
