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
    private float distance;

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
        distance=3000;
        eye.set(0,50,-1050);
        aim.setZero();
        velocity.setZero();
    }

    private void tick() {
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
        if (!loading) return;
        Bird t=birds[5];
        distance+=(1000-distance)*.05f;
        aim.set(t.x,t.y,t.z);
        float dx=eye.x-t.x, dy=eye.y-t.y, dz=eye.z-t.z;
        float h=max(.001f,(float)sqrt(dx*dx+dz*dz));
        velocity.add((dx*distance/h-dx)/30,
                (dy*distance/(float)sqrt(h*h+dy*dy)+1000-dy)/30,
                (dz*distance/h-dz)/30).scl(.75f);
        eye.add(velocity);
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

    private static float light(float[] v,int a,int b,int c,int color,boolean flock,
                               float lx,float ly,float lz) {
        float u=v[b]-v[a], w=v[b+1]-v[a+1], t=v[b+2]-v[a+2];
        float i=v[c]-v[a], j=v[c+1]-v[a+1], k=v[c+2]-v[a+2];
        float x=w*k-t*j,y=t*i-u*k,z=u*j-w*i;
        float dot=max(0,(x*lx+y*ly+z*lz)/(float)sqrt(max(.0001f,x*x+y*y+z*z)));
        // LightingMaterial and Utils.getLightArray use a reversed 256-entry brightness ramp.
        float shade=min(1,dot*255/223);
        shade=1-(flock?.65f:.81f)*(1-shade);
        float shine=max(0,min(1,(dot*255-223)/32))*(flock?.85f:.9f);
        return Color.toFloatBits(shade, color==WHITE?shade:(181*shade+74*shine)/255,
                color==WHITE?shade:(14*shade+241*shine)/255,1);
    }

    private void add(Model m,float x,float y,float z,float yaw,float tilt,int color) {
        m.transform(x,y,z,yaw,tilt);
        float[] v=m.transformed;
        float lx=-750-x,ly=200-y,lz=-400-z;
        float r=1f/(float)sqrt(max(.001f,lx*lx+ly*ly+lz*lz));
        for (int i=0;i<m.indices.length;i+=3) {
            float c=loading ? Color.WHITE_FLOAT_BITS :
                    light(v,m.indices[i],m.indices[i+1],m.indices[i+2],color,m==swarm,lx*r,ly*r,lz*r);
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
