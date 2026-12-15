package com.genius.superdrift3d;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import java.util.Random;

/** PerlinNoise.as and initFlag. Project the shared 12 by 12 vertices once per frame. */
final class Flag {
    private final float[] x=new float[144],y=new float[144],quad=new float[20];
    private final float[] dx=new float[256],dy=new float[256];
    Flag(){
        Random seed=new Random(8790);
        for(int i=0;i<256;i++){
            double a=seed.nextDouble()*2*Math.PI;
            dx[i]=(float)Math.cos(a);dy[i]=(float)Math.sin(a);
        }
    }
    private float dot(int a,int b,float u,float v){
        int i=(a*61+b*97)&255;
        return dx[i]*u+dy[i]*v;
    }
    private float sample(float a,float b){
        int i=(int)a,j=(int)b;
        float u=a-i,v=b-j,fx=u*u*(3-2*u),fy=v*v*(3-2*v);
        return (1-fy)*((1-fx)*dot(i,j,u,v)+fx*dot(i+1,j,u-1,v))+
                fy*((1-fx)*dot(i,j+1,u,v-1)+fx*dot(i+1,j+1,u-1,v-1));
    }
    private void put(int p,int i){
        quad[p]=x[i];quad[p+1]=y[i];quad[p+2]=Color.WHITE_FLOAT_BITS;
        quad[p+3]=(i%12)/11f;quad[p+4]=(i/12)/11f;
    }
    void draw(Art a,float time,int cameraY){
        Texture t=a.get("checker2.jpg");
        for(int i=0;i<144;i++){
            float u=(i%12)/11f,v=(i/12)/11f,s=u+time;
            float z=500-110*(sample(s,v)+.5f*sample(2*s,2*v)+.25f*sample(4*s,4*v));
            x[i]=375+452*(u-.5f)*500/z;
            y[i]=211-452*((v-.5f)*275+cameraY)/z;
        }
        for(int j=0;j<11;j++)for(int k=0;k<11;k++){
            int i=j*12+k;
            put(0,i+12);put(5,i);put(10,i+1);put(15,i+13);
            a.batch.draw(t,quad,0,20);
        }
    }
}
