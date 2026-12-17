package com.genius.superdrift3d;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import com.badlogic.gdx.graphics.Texture;

import static com.genius.superdrift3d.Art.*;
import static com.genius.superdrift3d.Hud.*;

/** Positions are measured in stage units from the nearest safe edge and the bottom. */
final class DrivePad {
    private static final class Button {
        final int bit, edge, bottom, w, h;
        Button(int bit,int edge,int bottom,int w,int h){
            this.bit=bit;this.edge=edge;this.bottom=bottom;this.w=w;this.h=h;
        }
        boolean hit(float x,float y){
            return Math.abs(x-edge)<=w/2+7 && Math.abs(y-bottom)<=h/2+6;
        }
    }
    private static final Button LEFT_KEY=new Button(LEFT,57,143,76,72);
    private static final Button RIGHT_KEY=new Button(RIGHT,151,143,76,72);
    private static final Button BRAKE=new Button(DOWN,170,143,58,88);
    private static final Button GAS=new Button(UP,94,146,58,94);
    private static final Button DRIFT=new Button(SHIFT,61,56,82,62);
    private static final Button[] KEYS={LEFT_KEY,RIGHT_KEY,BRAKE,GAS,DRIFT};

    static int steering(float fromLeft,float fromBottom){
        if(LEFT_KEY.hit(fromLeft,fromBottom))return LEFT;
        if(RIGHT_KEY.hit(fromLeft,fromBottom))return RIGHT;
        return 0;
    }
    static int pedal(float fromRight,float fromBottom,boolean expert){
        if(GAS.hit(fromRight,fromBottom))return UP;
        if(BRAKE.hit(fromRight,fromBottom))return DOWN;
        if(!expert && DRIFT.hit(fromRight,fromBottom))return SHIFT;
        return 0;
    }

    // Rasterize the fill and outline masks once, then tint both from the same managed texture.
    private static final int CELL=100, SCALE=2, ICON=40;
    static final int PAUSE_X=106, CAMERA_X=154, RESET_X=202;
    private final Texture atlas;
    DrivePad(){
        Bitmap bitmap=Bitmap.createBitmap((KEYS.length*CELL+ICON)*SCALE,2*CELL*SCALE,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(bitmap);
        c.scale(SCALE,SCALE);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(android.graphics.Color.WHITE);
        p.setStrokeJoin(Paint.Join.ROUND);
        for(int i=0;i<KEYS.length;i++){
            Button key=KEYS[i];
            c.save();
            c.translate((i+.5f)*CELL,CELL/2f);
            int w=key.w/2,h=key.h/2;
            p.setStyle(Paint.Style.FILL);
            c.drawRoundRect(-w,-h,w,h,8,8,p);
            c.translate(0,CELL);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2);
            c.drawRoundRect(-w,-h,w,h,8,8,p);
            switch(key.bit){
                case LEFT:case RIGHT:
                    c.rotate(key.bit==LEFT?-90:90);
                    chevron(c,p,0,1);
                    break;
                case UP:
                    chevron(c,p,-30,.54f);
                    chevron(c,p,-19,.41f);
                    break;
                case DOWN:
                    p.setStrokeWidth(1.7f);
                    c.drawRoundRect(-14,-32,14,-26,2,2,p);
                    c.drawRoundRect(-14,-20,14,-14,2,2,p);
                    break;
            }
            c.restore();
        }
        // Top row commands, each in its own cell on the right side of the atlas.
        c.translate(KEYS.length*CELL+ICON/2f,ICON/2f);
        p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(-8,-11,-4,11,2,2,p);
        c.drawRoundRect(4,-11,8,11,2,2,p);
        c.translate(0,ICON);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f);
        c.drawRoundRect(-12,-7,12,10,3,3,p);
        c.drawCircle(0,1.5f,5,p);
        c.drawLine(-5,-10,5,-10,p);
        c.translate(0,ICON);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawArc(-10,-10,10,10,-82,319,false,p);
        c.drawLine(-5,-9,-12,-9,p);
        c.drawLine(-5,-9,-5,-2,p);
        atlas=Art.mask(bitmap);
    }
    private static void chevron(Canvas c,Paint p,float y,float scale){
        c.save();
        c.translate(0,y);
        c.scale(scale,scale);
        Path arrow=new Path();
        arrow.moveTo(-22,5);arrow.lineTo(-3,-13);arrow.quadTo(0,-16,3,-13);
        arrow.lineTo(22,5);arrow.cubicTo(26,10,20,16,15,12);
        arrow.lineTo(0,-2);arrow.lineTo(-15,12);arrow.cubicTo(-20,16,-26,10,-22,5);
        arrow.close();
        p.setStrokeWidth(2.5f);
        c.drawPath(arrow,p);
        c.restore();
    }
    private void icon(Art a,int index,int edge){
        a.tint(WHITE,.91f);
        a.batch.draw(atlas,a.safeRight-edge-ICON/2f,422-a.top-22-ICON/2f,ICON,ICON,
                KEYS.length*CELL*SCALE,index*ICON*SCALE,ICON*SCALE,ICON*SCALE,false,false);
    }
    void draw(Art a,int held,boolean expert,boolean started){
        a.rect(a.safeRight-226,a.top,a.right-a.safeRight+226,44,0x081429,.45f);
        if(started)icon(a,0,PAUSE_X);
        icon(a,1,CAMERA_X);
        icon(a,2,RESET_X);
        for(int i=0;i<KEYS.length;i++){
            Button key=KEYS[i];
            if(expert && key==DRIFT)continue;
            boolean on=(held&key.bit)!=0;
            float x=i<2?a.safeLeft+key.edge:a.safeRight-key.edge;
            float y=a.bottom-key.bottom;
            for(int row=0;row<2;row++){
                if(row==0)a.tint(on?0x00537c:0x091724,on?.64f:.16f);
                else a.tint(on?ICE:WHITE,on?1:.64f);
                a.batch.draw(atlas,x-CELL/2f,422-y-CELL/2f,CELL,CELL,
                        i*CELL*SCALE,row*CELL*SCALE,CELL*SCALE,CELL*SCALE,false,false);
            }
            if(key==DRIFT)a.text("DRIFT",x,y,0,17,on?ICE:WHITE,true);
        }
    }
    void dispose(){Art.release(atlas);}
}
