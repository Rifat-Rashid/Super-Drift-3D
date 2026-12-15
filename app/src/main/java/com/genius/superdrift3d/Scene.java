package com.genius.superdrift3d;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.IntIntMap;
import com.badlogic.gdx.utils.ShortArray;
import java.util.*;
import static java.lang.Math.*;
import static com.badlogic.gdx.graphics.GL20.*;

/** Native rendering of the three authored tracks. The original model constructors
 * become compact indexed records at build time, and static surfaces sharing a
 * bitmap become one GL batch at course load. */
final class Scene {
    static final String[][] LEVELS = {
        {"T1Mountains","T1Wall","T1Beach","T1Overpasses","T1Tunnels","T1City","T1Palms",
         "T1Cafes","T1Billboards","T1Checkpoint1","T1Checkpoint2","T1Checkpoint3","T1Checkpoint4",
         "T1Goal","SD3Dscreen1","SD3Dscreen2","RSscreen1","Waterfall01"},
        {"T2Mountains","T2Checkpoint1","T2Checkpoint2","T2Checkpoint3","T2Goal","T2Start",
         "T2Houses","T2Station"},
        {"T3City","T3Streetlights","T3Buildings","T3Floor1","T3TunnelRoad","T3Screen1",
         "T3Screen2","T3Checkpoint1","T3Checkpoint2","T3Goal"}
    };
    // NPOT textures can use clamp and a wrapping shader, even on GLES 2.
    private static final String VS =
        "attribute vec3 a_position; attribute vec2 a_texCoord0; attribute vec4 a_color;\n"+
        "uniform mat4 u_matrix; uniform vec4 u_uv; varying vec2 uv; varying vec4 color;\n"+
        "void main(){gl_Position=u_matrix*vec4(a_position,1.0);\n"+
        " uv=a_texCoord0*u_uv.xy+u_uv.zw; color=a_color; color.a*=255.0/254.0;}";
    private static final String FS =
        "#ifdef GL_ES\nprecision highp float;\n#endif\n"+
        "uniform sampler2D u_texture; varying vec2 uv; varying vec4 color;\n"+
        "void main(){vec4 c=texture2D(u_texture,fract(uv))*color;\n"+
        " if(c.a<0.015)discard; gl_FragColor=c;}";
    private static final float WHITE = Color.WHITE_FLOAT_BITS;
    private static final Matrix4 IDENTITY = new Matrix4();
    private final ShaderProgram shader = new ShaderProgram(VS,FS);
    private final Matrix4 pose = new Matrix4(), transform = new Matrix4();
    private final Map<String,Texture> images = new HashMap<>();
    private final ArrayList<Mesh> meshes = new ArrayList<>();
    private final ArrayList<Surface> opaque = new ArrayList<>(), translucent = new ArrayList<>();
    private final Race race;
    private final ChaseCamera camera = new ChaseCamera();
    private final Random random = new Random();
    private final Texture sky;
    private final Mesh screen, sprites;
    private final float[] spriteVerts = new float[450*6*6];
    private final float[] from = new float[3], to = new float[3];
    private final Vehicle player, cpu;
    private float time, frame, particleClock;
    private int ptr;
    long textureBytes, vertexBytes;

    Scene(Race race) {
        this.race = race;
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        sky = image(race.course == 2 ? "night_skyline_02.jpg" : "skybox_00.jpg");
        screen = screenQuad();
        sprites = mesh(false,spriteVerts.length/6,0);
        Road mountain = race.course == 1 ? new Road() : null;
        LinkedHashMap<String,IndexedBatch> batches = new LinkedHashMap<>();
        for (String model : LEVELS[race.course]) {
            for (CourseMesh part : CourseMesh.load(model)) {
                if (model.equals("T1Palms")) palm(part);
                if (model.equals("T2Mountains")) mountain.include(part);
                for (int i = 0; i < part.indices.length; ++i) {
                    int id = part.faceMaterials == null ? 0 : part.faceMaterials[i/3];
                    String name = part.materials[id];
                    IndexedBatch batch = batches.get(name);
                    if (batch == null) batches.put(name, batch = new IndexedBatch());
                    batch.append(part,i,true);
                }
            }
        }
        for (Map.Entry<String,IndexedBatch> e : batches.entrySet()) {
            String name = e.getKey();
            IndexedBatch batch = e.getValue();
            boolean clear = name.equals("glass.png") || name.equals("waterfall_01a.png");
            (clear ? translucent : opaque).add(new Surface(name,batch));
        }
        player = new Vehicle(race.player);
        cpu = race.cpu == null ? null : new Vehicle(race.cpu);
        initParticles(mountain);
        Gdx.app.log("Scene","Course "+(race.course+1)+" loaded "+images.size()+" textures ("+
                textureBytes+" RGBA bytes), "+vertexBytes+" vertex and index buffer bytes");
    }

    private Texture image(String name) {
        Texture tex = images.get(name);
        if (tex == null) {
            images.put(name, tex=Art.texture(name));
            textureBytes += (long)tex.getWidth()*tex.getHeight()*4;
        }
        return tex;
    }

    private Mesh mesh(boolean fixed,int vertices,int indices) {
        Mesh m=new Mesh(fixed,vertices,indices,VertexAttribute.Position(),
                VertexAttribute.TexCoords(0),VertexAttribute.ColorPacked());
        vertexBytes += vertices*24L+indices*2L;
        meshes.add(m);
        return m;
    }

    private Mesh screenQuad() {
        FloatArray v = new FloatArray(36);
        for (int corner : new int[]{0,1,2,2,3,0}) {
            float x = corner==1 || corner==2 ? 1 : -1;
            float y = corner>=2 ? 1 : -1;
            v.add(x,y,0);
            v.add((x+1)/2,(1-y)/2,WHITE);
        }
        return mesh(true,6,0).setVertices(v.items,0,v.size);
    }

    // Model parts have independent 16-bit position and UV dictionaries. Share only
    // identical pairs within a part so seams, pivots and triangle order stay intact.
    static final class IndexedBatch {
        final FloatArray vertices = new FloatArray();
        final ShortArray indices = new ShortArray();
        private final IntIntMap pairs = new IntIntMap();
        private CourseMesh current;

        void append(CourseMesh part,int i,boolean world) {
            if (current!=part) {
                pairs.clear();
                current=part;
            }
            int position=part.indices[i], texCoord=part.uvIndices[i];
            int key=(position<<16)|texCoord;
            int index=pairs.get(key,-1);
            if (index<0) {
                index=vertices.size/6;
                if (index>0xffff) throw new IllegalStateException("16-bit mesh overflow in "+part.name);
                pairs.put(key,index);
                int v=position*3, uv=texCoord*2;
                vertices.add(part.xyz[v]+(world?part.x:0),part.xyz[v+1]+(world?part.y:0),part.xyz[v+2]+(world?part.z:0));
                vertices.add(part.uv[uv],part.uv[uv+1],WHITE);
            }
            indices.add((short)index);
        }
    }

    private Mesh upload(IndexedBatch batch) {
        FloatArray v=batch.vertices;
        ShortArray i=batch.indices;
        return mesh(true,v.size/6,i.size).setVertices(v.items,0,v.size).setIndices(i.items,0,i.size);
    }

    private void palm(CourseMesh part) {
        float turn = (random.nextFloat()*2-1)*(float)PI;
        float c=(float)cos(turn),s=(float)sin(turn), scale=.85f+.3f*random.nextFloat();
        float base=Float.POSITIVE_INFINITY;
        float[] xyz=part.xyz;
        for (int i=1;i<xyz.length;i+=3) base=min(base,xyz[i]);
        for (int i=0;i<xyz.length;i+=3) {
            float x=xyz[i], y=xyz[i+1], z=xyz[i+2];
            xyz[i]=x*c+z*s;
            xyz[i+1]=base+(y-base)*scale;
            xyz[i+2]=z*c-x*s;
        }
    }

    private final class Surface {
        final Mesh mesh;
        final Texture texture;
        float speedX, speedY, width=1;
        Surface(String name,IndexedBatch batch) {
            texture=image(name);
            mesh=upload(batch);
            // Original TexScroll advances in pixels on 10 ms simulation ticks.
            int w=texture.getWidth();
            switch(name) {
                case "checkPoint01.png": case "start01.png": case "goal01.png":
                    width=512f/w; speedX=-12f/w; break;
                case "sd3dscroll02.png": speedX=(race.course==2?-8f:-12f)/w; break;
                case "sd3dscroll01.png": speedX=12f/w; break;
                case "rs3dscroll01.png":
                    if (race.course==2) { width=192f/w; speedX=-4f/w; }
                    else speedX=12f/w;
                    break;
                case "waterfall_01a.png": speedY=-4f/texture.getHeight(); break;
                case "scrollArrows.png": speedX=-4f/w; break;
            }
        }
        void draw() {
            shader.setUniformf("u_uv",width,1f,(frame*speedX)%1f,(frame*speedY)%1f);
            texture.bind();
            mesh.render(shader,GL_TRIANGLES);
        }
    }

    private final class Vehicle {
        final Race.Car simulation;
        final Race.Pose car=new Race.Pose();
        final CourseMesh[] parts;
        final Mesh[] shapes;
        final Texture skin;
        float w, h, d;
        Vehicle(Race.Car car) {
            simulation = car;
            parts = CourseMesh.load(car.name);
            shapes = new Mesh[parts.length];
            skin = image(parts[0].materials[0]);
            for (int j=0;j<parts.length;j++) {
                CourseMesh p=parts[j];
                IndexedBatch batch=new IndexedBatch();
                for(int i=0;i<p.indices.length;i++) batch.append(p,i,false);
                shapes[j]=upload(batch);
                for (int i=0;i<p.xyz.length;i+=3) {
                    w=max(w,abs(p.x+p.xyz[i]));
                    h=max(h,abs(p.y+p.xyz[i+1]));
                    d=max(d,abs(p.z+p.xyz[i+2]));
                }
            }
        }
        void draw() {
            pose.setToTranslation(car.x,car.y,car.z).rotateRad(Vector3.Y,car.yaw)
                    .rotateRad(Vector3.X,-car.pitch).rotateRad(Vector3.Z,-car.roll);
            skin.bind();
            for (int i=0;i<parts.length;i++) {
                CourseMesh p=parts[i];
                transform.set(camera.projection).mul(pose).translate(p.x,p.y,p.z);
                if (p.name.startsWith("f")) transform.rotateRad(Vector3.Y,car.steer);
                if (p.isWheel()) transform.rotateRad(Vector3.X,car.wheelTurn);
                shader.setUniformMatrix("u_matrix",transform);
                shapes[i].render(shader,GL_TRIANGLES);
            }
        }
        void shadow() {
            float ground=floor(null,car.x,car.y,car.z,8000);
            if (ground < car.y-7500) return;
            // Two by two translucent plane. Drape its vertices over banked
            // road surfaces so the depth buffer does not slice through it.
            float c=(float)cos(car.yaw),s=(float)sin(car.yaw);
            for (int i=0;i<9;i++) {
                float a=(i%3-1)*w*.95f,b=(i/3-1)*d*.9f;
                float x=car.x+c*a+s*b,z=car.z-s*a+c*b;
                float y=floor(null,x,ground+400,z,800);
                if (abs(y-ground)>350) y=ground;
                shadowPoints[i*3]=x;
                // The CC beach road is up to 22 units above the collision shell.
                shadowPoints[i*3+1]=y+(race.course==0?25:6);
                shadowPoints[i*3+2]=z;
            }
            for (int i:SHADOW) {
                spriteVerts[ptr++]=shadowPoints[3*i];
                spriteVerts[ptr++]=shadowPoints[3*i+1];
                spriteVerts[ptr++]=shadowPoints[3*i+2];
                spriteVerts[ptr++]=.5f;
                spriteVerts[ptr++]=.5f;
                spriteVerts[ptr++]=Color.toFloatBits(0f,0f,0f,.5f);
            }
        }
    }

    private final float[] shadowPoints=new float[27];
    private static final int[] SHADOW={0,1,4,4,3,0,1,2,5,5,4,1,3,4,7,7,6,3,4,5,8,8,7,4};

    private float floor(Road visual,float x,float y,float z,float depth) {
        from[0]=to[0]=x; from[1]=y; from[2]=to[2]=z;
        to[1]=y-depth;
        if (visual!=null) visual.clip(from,to,1);
        else race.moveCamera(from,to,1);
        return to[1];
    }

    void draw(int mode,float deltaSeconds) {
        draw(mode,deltaSeconds,false);
    }
    void draw(int mode,float deltaSeconds,boolean smooth) {
        float dt=max(0,min(deltaSeconds,.05f));
        time+=dt;
        frame=smooth?time*100:(int)(time*100);
        float t=smooth?race.fraction():1;
        player.car.sample(player.simulation,t);
        if (cpu!=null) cpu.car.sample(cpu.simulation,t);
        float aspect=Gdx.graphics.getWidth()/(float)Gdx.graphics.getHeight();
        camera.update(race,player.car,mode,dt,aspect,smooth);
        GL20 gl=Gdx.gl;
        gl.glDepthMask(true);
        gl.glClear(GL_DEPTH_BUFFER_BIT);
        gl.glDisable(GL_BLEND);
        gl.glDisable(GL_DEPTH_TEST);
        gl.glDisable(GL_CULL_FACE);
        gl.glActiveTexture(GL_TEXTURE0);
        shader.bind();
        shader.setUniformi("u_texture",0);
        shader.setUniformMatrix("u_matrix",IDENTITY);
        float h=422,w=h*aspect,s=1.5f;
        float skyY=max(0,min(sky.getHeight()*s-h,h-s*100-camera.skyPitch*150*s));
        float skyX=camera.skyYaw*250*s+(750-w)*.5f;
        shader.setUniformf("u_uv",w/(sky.getWidth()*s),h/(sky.getHeight()*s),
                (skyX/(sky.getWidth()*s))%1f,skyY/(sky.getHeight()*s));
        sky.bind();
        screen.render(shader,GL_TRIANGLES);
        gl.glEnable(GL_DEPTH_TEST);
        gl.glDepthFunc(GL_LEQUAL);
        gl.glEnable(GL_CULL_FACE);
        gl.glFrontFace(GL_CW);
        gl.glCullFace(GL_BACK);
        shader.setUniformMatrix("u_matrix",camera.projection);
        for (int i=0;i<opaque.size();i++) opaque.get(i).draw();
        shader.setUniformf("u_uv",1f,1f,0f,0f);
        if (mode!=1) player.draw();
        if (cpu!=null) cpu.draw();
        gl.glDisable(GL_CULL_FACE);
        gl.glFrontFace(GL_CCW);
        gl.glEnable(GL_BLEND);
        gl.glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        gl.glDepthMask(false);
        shader.setUniformMatrix("u_matrix",camera.projection);
        if (mode!=1) player.shadow();
        if (cpu!=null) cpu.shadow();
        flush(sky);
        for (int i=0;i<translucent.size();i++) translucent.get(i).draw();
        shader.setUniformf("u_uv",1f,1f,0f,0f);
        particles(dt,mode);
        gl.glDepthMask(true);
        gl.glDisable(GL_DEPTH_TEST);
    }
    void dispose() {
        for (Texture tex:images.values()) tex.dispose();
        for (Mesh m:meshes) m.dispose();
        shader.dispose();
    }

    void resetCamera(){camera.reset();}

    float cameraDistance() {
        Race.Pose c=player.car;
        return camera.eye.dst(c.x,c.y,c.z);
    }

    private static final class Particle {
        float x,y,z,size,age,base,speed,v,rx,ry,ax=.03f,ay=.03f;
        boolean boost;
        Texture texture;
    }
    private final Particle[] smoke=new Particle[250];
    private int nextSmoke;
    private Particle[] scenery, petals;
    private Texture smokeImage, flower, treeA, treeB;

    private void initParticles(Road mountainFloor) {
        smokeImage=image("smoke06.png");
        for (int i=0;i<smoke.length;i++) {
            Particle p=smoke[i]=new Particle();
            p.age=1;
            p.size=50+50*random.nextFloat();
        }
        if (race.course==0) return;
        boolean mountain=race.course==1;
        CourseMesh[] markers=CourseMesh.load(mountain?"T2Blossoms":"T3Lights");
        scenery=new Particle[markers.length];
        for (int i=0;i<markers.length;i++) {
            CourseMesh m=markers[i];
            Particle p=scenery[i]=new Particle();
            p.texture=image(m.materials[0]);
            if (treeA==null) treeA=p.texture;
            else if (treeA!=p.texture) treeB=p.texture;
            p.x=m.x; p.y=m.y; p.z=m.z;
            p.size=512;
            if (mountain) {
                p.size=1500+1000*random.nextFloat();
                float ground=floor(mountainFloor,p.x,p.y,p.z,5000);
                if (ground>p.y-4900) p.y=ground+p.size*.48f;
            }
        }
        if (!mountain) return;
        // CherryMountain.initBlossoms distributes 45 petals on each of ten segments.
        flower=image("cherry_blossom_01.png");
        float[] path=CourseMesh.load("T2Spline")[0].xyz;
        petals=new Particle[450];
        for (int i=0;i<petals.length;i++) {
            int j=(69+i/45)*3;
            float t=(i%45)/45f;
            Particle p=petals[i]=new Particle();
            p.size=45;
            p.speed=6+random.nextFloat()*6;
            p.x=path[j]+t*(path[j+3]-path[j])+random.nextFloat()*200-100;
            p.z=path[j+2]+t*(path[j+5]-path[j+2])+random.nextFloat()*200-100;
            p.base=floor(mountainFloor,p.x,path[j+1],p.z,5000);
            p.y=p.base+2+random.nextFloat()*2;
        }
    }

    private void emit(Vehicle vehicle) {
        Race.Car c=vehicle.simulation;
        if (!c.drift && c.skid==0 && c.boost<=30) return;
        boolean extra=c.mph>75;
        Race.Pose p0=vehicle.car;
        pose.setToTranslation(p0.x,p0.y,p0.z).rotateRad(Vector3.Y,p0.yaw)
                .rotateRad(Vector3.X,-p0.pitch).rotateRad(Vector3.Z,-p0.roll);
        for (int i=0;i<(extra?4:2);i++) {
            Particle p=smoke[nextSmoke];
            nextSmoke=(nextSmoke+1)%smoke.length;
            scratch.set((i%2==0?-1:1)*(vehicle.w-38),50-vehicle.h,100-vehicle.d+(i>=2?80:0)).mul(pose);
            p.x=scratch.x; p.y=scratch.y; p.z=scratch.z;
            p.age=0;
            p.boost=c.name.equals("HachiRoku") && c.boost>0 && c.boost<=30;
        }
    }

    private void scatter(Particle p) {
        Race.Car c=race.player;
        p.v*=.95f;
        float dx=p.x-c.x,dy=p.y-c.y,dz=p.z-c.z;
        if (dx*dx+dy*dy+dz*dz<4000*4000 && p.v<2) p.v=50+random.nextFloat()*50;
        if (random.nextFloat()>.95f) {
            p.ax=-.1f*random.nextFloat();
            p.ay=-.1f*random.nextFloat();
        }
        p.rx+=p.ax; p.ry+=p.ay;
        p.y=max(p.y,p.base)+(float)sin(p.rx)*p.speed+p.v-9;
        p.x+=(float)(sin(p.ry)*cos(p.rx))*p.speed;
        p.z-=(float)(cos(p.ry)*cos(p.rx))*p.speed;
    }

    private void particles(float dt,int mode) {
        particleClock+=dt*60;
        while (particleClock>=1) {
            particleClock-=1;
            if (mode!=1) {
                emit(player);
                if (cpu!=null) emit(cpu);
            }
        }
        if (scenery!=null) {
            Gdx.gl.glDepthMask(true);
            drawScenery(treeA);
            if (treeB!=null) drawScenery(treeB);
            Gdx.gl.glDepthMask(false);
        }
        if (petals!=null) {
            int ticks=(int)frame-(int)((time-dt)*100);
            for (Particle p:petals) {
                if (camera.eye.dst2(p.x,p.y,p.z)>36000f*36000f) continue;
                for (int i=0;i<ticks;i++) scatter(p);
                scratch.set(1,0,0).rotateRad(Vector3.Y,p.ry);
                other.set(0,1,0).rotateRad(Vector3.X,p.rx).rotateRad(Vector3.Y,p.ry);
                sprite(p,1f,WHITE,scratch,other);
            }
            flush(flower);
        }
        for (int i=0;i<smoke.length;i++) {
            Particle p=smoke[(nextSmoke+i)%smoke.length];
            if (p.age>=.2f) continue;
            float alpha=1-p.age*5;
            float tint=Color.toFloatBits(1f,p.boost?.6f:1f,p.boost?.25f:1f,alpha);
            sprite(p,1,tint,camera.right,camera.up);
            p.age+=dt;
        }
        flush(smokeImage);
    }

    private void drawScenery(Texture texture) {
        float aspect=texture.getWidth()/(float)texture.getHeight();
        for (Particle p:scenery) {
            if (p.texture!=texture || camera.eye.dst2(p.x,p.y,p.z)>36000f*36000f) continue;
            sprite(p,aspect,WHITE,camera.right,race.course==1?Vector3.Y:camera.up);
        }
        flush(texture);
    }

    private final Vector3 scratch=new Vector3(),other=new Vector3();
    private static final int[] CORNERS={0,1,2,2,3,0};

    private void sprite(Particle p,float aspect,float tint,Vector3 right,Vector3 up) {
        for (int corner:CORNERS) {
            float u=corner==1 || corner==2 ? 1 : 0,v=corner>=2 ? 1 : 0;
            float a=(u-.5f)*p.size*aspect,b=(.5f-v)*p.size;
            spriteVerts[ptr++]=p.x+right.x*a+up.x*b;
            spriteVerts[ptr++]=p.y+right.y*a+up.y*b;
            spriteVerts[ptr++]=p.z+right.z*a+up.z*b;
            spriteVerts[ptr++]=u;
            spriteVerts[ptr++]=v;
            spriteVerts[ptr++]=tint;
        }
    }

    private void flush(Texture tex) {
        if (ptr==0) return;
        tex.bind();
        sprites.setVertices(spriteVerts,0,ptr).render(shader,GL_TRIANGLES);
        ptr=0;
    }
}
