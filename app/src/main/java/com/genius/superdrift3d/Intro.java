package com.genius.superdrift3d;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.Random;
import static java.lang.Math.*;

/** RS_3D_22_logo and initLoadingMG. Each flock shares one small geometry definition. */
final class Intro {
    private static final int WHITE = 0xffffff, GOLD = 0xffb50e;
    private final Art art;
    private final Random rng = new Random();
    private final Model letters = new Model("Logo01"), digits = new Model("Logo01b");
    private final Model swarm = new Model(rng.nextBoolean() ? "Building" : "Sphere");
    private final Model banner = new Model("SD3DLogoLP"), sky = new Model("SkyBox192");
    private final Bird[] birds = new Bird[256];
    private final Matrix4 projection = new Matrix4(), view = new Matrix4();
    private final Vector3 eye = new Vector3(), aim = new Vector3(), velocity = new Vector3();
    private final float[] floor = new float[36], data = new float[12000 * 6];
    private final Mesh mesh = new Mesh(false, data.length / 6, 0,
            VertexAttribute.Position(), VertexAttribute.ColorPacked(), VertexAttribute.TexCoords(0));
    private final ShaderProgram shader = new ShaderProgram(
            "attribute vec4 a_position,a_color; attribute vec2 a_texCoord0; uniform mat4 camera;" +
            "varying vec4 tint; varying vec2 uv; void main(){ gl_Position=camera*a_position;" +
            "tint=a_color; uv=a_texCoord0; }",
            "precision mediump float; varying vec4 tint; varying vec2 uv; uniform sampler2D image;" +
            "uniform bool textured; void main(){gl_FragColor=textured?texture2D(image,uv):tint;}");
    private boolean loading;
    private int cursor, step = -1;
    private final Bird centre=new Bird();
    private Bird target;
    private float distance, desired, yaw, pitch, orbit, rise, pan;
    private float dragX, dragY, spin, lift;
    private boolean dragging;

    Intro(Art art) {
        this.art = art;
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        for (int i=0;i<birds.length;i++) birds[i] = new Bird();
        for (int i=0;i<floor.length;i++) {
            float x = rng.nextFloat()*255;
            float gray = x < 100 ? 1 - max(0,x-25)/75*.4f : max(.2f,.6f-(x-100)/100*.4f);
            floor[i] = Color.toFloatBits(gray,gray,gray,1);
        }
    }

    private static final class Model {
        final float[] vertices, transformed, uv;
        final int[] indices;
        Model(String name) {
            try (DataInputStream in = new DataInputStream(Gdx.files.internal("intro/"+name+".bin").read(8192))) {
                vertices = new float[in.readUnsignedShort()*3];
                transformed = new float[vertices.length];
                indices = new int[in.readUnsignedShort()*3];
                uv = new float[in.readBoolean() ? indices.length*2 : 0];
                for (int i=0;i<vertices.length;i++) vertices[i] = in.readFloat();
                for (int i=0;i<indices.length;i++) indices[i] = 3*in.readUnsignedShort();
                for (int i=0;i<uv.length;i++) uv[i] = in.readFloat();
            } catch (IOException e) { throw new IllegalStateException(name,e); }
        }

        void transform(float x,float y,float z,float yaw,float tilt) {
            float c=(float)cos(yaw), s=(float)sin(yaw), p=(float)cos(tilt), q=(float)sin(tilt);
            for (int i=0;i<vertices.length;i+=3) {
                float a=vertices[i], b=vertices[i+1], d=vertices[i+2];
                float f=b*q+d*p;
                transformed[i]=x+a*c-f*s;
                transformed[i+1]=y+b*p-d*q;
                transformed[i+2]=z+a*s+f*c;
            }
        }
    }

    private static final class Bird {
        int color;
        float x,y,z,yaw,tilt,turn,pitch;
        void target(float a,float b,float c) {
            float dx=a-x, dz=c-z;
            pitch=(float)atan2(b-y,sqrt(dx*dx+dz*dz));
            turn=(float)(atan2(dz,dx)+PI/2);
        }
        void advance(float speed) {
            float delta=turn-yaw;
            yaw += max(-.05f, min(.05f,.4f*(float)atan2(sin(delta),cos(delta))));
            tilt += .2f*(pitch-tilt);
            float d=speed*(float)cos(tilt);
            x+=sin(yaw)*d;
            y+=sin(tilt)*speed;
            z-=cos(yaw)*d;
        }
    }

    private void reset(boolean load) {
        loading=load;
        step=0;
        for (Bird b:birds) {
            b.color=rng.nextFloat()>.75f ? GOLD : WHITE;
            b.x=rng.nextInt(5000)-2500;
            b.y=rng.nextInt(5000)-(loading ? 0 : 300);
            b.z=rng.nextInt(5000)-2500;
            b.turn=b.pitch=b.yaw=b.tilt=0;
        }
        distance=3000; desired=1000; rise=1000;
        yaw=pitch=orbit=pan=spin=lift=0;
        dragging=false;
        target=birds[5];
        if (load) eye.set(0,5,-500);
        else eye.set(0,50,-1050);
        aim.setZero();
        velocity.setZero();
    }

    private void tick() {
        // updateMG runs the camera before Engine3D_F10_mtx advances the flock.
        if(loading) follow();
        int floorY=loading ? 1000 : -250;
        for (int i=0;i<(loading ? 256 : 200);i++) {
            Bird b=birds[i];
            if (i==0) {
                if (rng.nextFloat()>.95f)
                    b.target(rng.nextInt(5000)-2500, floorY+rng.nextInt(1250), rng.nextInt(5000)-2500);
                if (b.y<floorY) b.target(2500,floorY+1000,2500);
            } else if (loading) {
                Bird t=birds[i-1];
                b.target(t.x,t.y,t.z);
            } else {
                Bird t=birds[0];
                if (rng.nextFloat()>.95f)
                    b.target(t.x+rng.nextInt(1000)-500,t.y+rng.nextInt(1000)-500,t.z+rng.nextInt(1000)-500);
                if (b.y<floorY) b.target(t.x,t.y,t.z);
            }
            b.advance(loading ? 50 : 36);
        }
    }

    // HoverCam.hover01, switchTarget and the loading screen's mouse orbit.
    private void follow() {
        boolean pressed=Gdx.input.isTouched();
        float x=art.x(Gdx.input.getX()),y=art.y(Gdx.input.getY());
        float dx=eye.x-target.x,dy=eye.y-target.y,dz=eye.z-target.z;
        if (pressed && !dragging) {
            dragX=x; dragY=y;
            orbit=(float)atan2(dz,dx);
            desired=target==centre?650:500;
            spin=lift=0;
        } else if (!pressed && dragging) {
            spin=(dragX-x)*.003f;
            lift=(y-dragY)*5;
        }
        dragging=pressed;
        boolean manual=pressed || abs(spin)>=.01f || abs(lift)>=.01f;
        if (!manual && rng.nextFloat()>.997f) {
            target=birds[rng.nextInt(birds.length)];
            desired=600+rng.nextInt(600);
            rise=pan=0;
            if (rng.nextFloat()>.75f) {
                target=centre;
                desired=6000;
                pan=rng.nextBoolean()?.05f:-.05f;
                rise=(rng.nextFloat()>.75f?3000:750)+rng.nextFloat()*750;
            }
            dx=eye.x-target.x; dy=eye.y-target.y; dz=eye.z-target.z;
        }
        distance+=(desired-distance)*.05f;
        float h=max(.001f,(float)sqrt(dx*dx+dz*dz));
        float turn=(float)atan2(-dx,-dz)-yaw;
        float tilt=(float)atan2(-dy,h);
        if (manual) {
            if (pressed) {
                orbit+=(dragX-x)*.003f;
                rise+=(y-dragY)*(target==centre?45:15);
                dragX+=(x-dragX)*.3f; dragY=y;
            } else {
                spin*=.97f; lift*=.93f;
                orbit+=spin; rise+=lift;
            }
            rise=max(target==centre?1200:-250,rise);
            yaw+=turn;
            pitch+=(tilt-pitch)*.1f;
            velocity.y=(velocity.y+(rise-dy)/30)*.75f;
            eye.add(((float)cos(orbit)*distance-dx)*.3f,velocity.y,
                    ((float)sin(orbit)*distance-dz)*.3f);
        } else {
            yaw+=max(-.06f,min(.06f,.3f*(float)atan2(sin(turn),cos(turn))));
            pitch+=max(-.03f,min(.03f,(tilt+(float)toRadians(12)-pitch)*.1f));
            float angle=(float)atan2(dz,dx)+pan;
            velocity.add(((float)cos(angle)*distance-dx)/30,
                    (dy*distance/(float)sqrt(h*h+dy*dy)+rise-dy)/30,
                    ((float)sin(angle)*distance-dz)/30).scl(.75f);
            eye.add(velocity);
        }
        float cp=(float)cos(pitch);
        aim.set(eye).add((float)sin(yaw)*cp,(float)sin(pitch),(float)cos(yaw)*cp);
    }

    private void point(float x,float y,float z,float packed,float u,float v) {
        data[cursor++]=x; data[cursor++]=y; data[cursor++]=z;
        data[cursor++]=packed; data[cursor++]=u; data[cursor++]=v;
    }

    private void flush(int kind,boolean textured) {
        if (cursor==0) return;
        shader.setUniformi("textured",textured?1:0);
        mesh.setVertices(data,0,cursor);
        mesh.render(shader,kind);
        cursor=0;
    }

    private void ground() {
        for (int i=0;i<36;i++) {
            float x=(i%6-3)*250,z=(i/6-3)*250,c=floor[i];
            point(x,-300,z,c,0,0); point(x+250,-300,z,c,0,0); point(x,-300,z+250,c,0,0);
            point(x+250,-300,z,c,0,0); point(x+250,-300,z+250,c,0,0); point(x,-300,z+250,c,0,0);
        }
        flush(GL20.GL_TRIANGLES,false);
    }

    private void wire() {
        float c=Color.toFloatBits(.2f,.2f,.2f,1);
        for (int i=0;i<sky.indices.length;i++) {
            int j=i%3==2 ? i-2 : i+1;
            int a=sky.indices[i], b=sky.indices[j];
            float[] v=sky.vertices;
            point(v[a],v[a+1],v[a+2],c,0,0);
            point(v[b],v[b+1],v[b+2],c,0,0);
        }
        flush(GL20.GL_LINES,false);
    }

    // Utils.getLightArray draws a reversed three-stop gradient. Adjust the
    // endpoints with Colour.adjustBrightness2's integer channel truncation.
    private static final float[][] LIGHTS={
        ramp(WHITE,90,81),ramp(GOLD,90,81),ramp(WHITE,85,65),ramp(GOLD,85,65)
    };
    static float[] ramp(int color,int bright,int dark) {
        float[] result=new float[256];
        for(int i=0;i<256;i++) {
            int rgb=0;
            for(int shift=0;shift<=16;shift+=8) {
                int mid=(color>>shift)&255;
                int lo=mid*(100-dark)/100, hi=mid+(255-mid)*bright/100;
                int channel=i<223 ? lo+round((mid-lo)*i/223f) : mid+round((hi-mid)*(i-223)/32f);
                rgb|=channel<<shift;
            }
            result[i]=Color.toFloatBits(rgb>>16,rgb>>8&255,rgb&255,255);
        }
        return result;
    }

    private static float light(float[] v,int a,int b,int c,float[] colors,
                               float lx,float ly,float lz) {
        float u=v[b]-v[a], w=v[b+1]-v[a+1], t=v[b+2]-v[a+2];
        float i=v[c]-v[a], j=v[c+1]-v[a+1], k=v[c+2]-v[a+2];
        float x=w*k-t*j,y=t*i-u*k,z=u*j-w*i;
        float dot=max(0,(x*lx+y*ly+z*lz)/(float)sqrt(max(.0001f,x*x+y*y+z*z)));
        return colors[min(255,(int)(dot*255))];
    }

    private void add(Model m,float x,float y,float z,float yaw,float tilt,int color) {
        m.transform(x,y,z,yaw,tilt);
        float[] v=m.transformed;
        // Intro conversion bakes the two child pivots into the local geometry.
        float pivot=m==letters?-100:m==digits?600:0;
        float lx=-750-x-pivot*(float)cos(yaw),ly=(pivot==0?200:500)-y,lz=-400-z-pivot*(float)sin(yaw);
        float[] colors=LIGHTS[(m==swarm?2:0)+(color==WHITE?0:1)];
        float r=1f/(float)sqrt(max(.001f,lx*lx+ly*ly+lz*lz));
        for (int i=0;i<m.indices.length;i+=3) {
            float c=loading ? Color.WHITE_FLOAT_BITS :
                    light(v,m.indices[i],m.indices[i+1],m.indices[i+2],colors,lx*r,ly*r,lz*r);
            for (int j=i;j<i+3;j++) {
                int p=m.indices[j];
                point(v[p],v[p+1],v[p+2],c,loading?m.uv[j*2]:0,loading?m.uv[j*2+1]:0);
            }
        }
    }

    void draw(float elapsed,boolean load) {
        int now=(int)(elapsed*60);
        if (load!=loading || now<step || step<0) reset(load);
        step=max(step,now-8);
        while (step<now) { tick(); step++; }
        GL20 gl=Gdx.gl;
        gl.glDisable(GL20.GL_BLEND);
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glDisable(GL20.GL_DEPTH_TEST);
        gl.glDepthMask(true);
        float bg=loading?1:0;
        gl.glClearColor(bg,bg,bg,1);
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
        view.setToLookAt(eye,aim,Vector3.Y);
        projection.setToProjection(100,500000,50,(art.right-art.left)/(art.bottom-art.top));
        projection.val[Matrix4.M00] *= -1;
        projection.mul(view);
        art.get(loading?"logo_map.jpg":"ng.png").bind(0);
        shader.bind();
        shader.setUniformMatrix("camera",projection);
        shader.setUniformi("image",0);
        if (loading) wire();
        else ground();
        gl.glEnable(GL20.GL_DEPTH_TEST);
        gl.glDepthFunc(GL20.GL_LEQUAL);
        if (!loading) {
            // Matrix3Ds.axisRotation uses the opposite sign from Model3D.rotate.
            float yaw=.03f*step;
            add(letters,0,0,0,yaw,0,WHITE);
            add(digits,0,0,0,yaw,0,GOLD);
        }
        for (int i=0;i<(loading?256:200);i++) {
            Bird b=birds[i];
            add(loading?banner:swarm,b.x,b.y,b.z,b.yaw,b.tilt,b.color);
        }
        flush(GL20.GL_TRIANGLES,loading);
        gl.glDisable(GL20.GL_DEPTH_TEST);
        gl.glDepthFunc(GL20.GL_LESS);
        art.begin();
        if (loading) art.text("SUPER DRIFT 3D LOADING - ENJOY YOUR WAIT",7,17,1,20,0x999999,false);
        else art.pic("ng.png",37.5f,37.5f);
        art.end();
    }

    void dispose() { mesh.dispose(); shader.dispose(); }
}
