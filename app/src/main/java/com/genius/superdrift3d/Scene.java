package com.genius.superdrift3d;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.graphics.glutils.FileTextureData;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.IntIntMap;
import com.badlogic.gdx.utils.ShortArray;
import com.badlogic.gdx.utils.Sort;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.*;
import java.util.zip.InflaterInputStream;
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
    private int ptr, particleFrame;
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
            // TexScroll is attached to a display model and advances per stage frame.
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
        void sample(float t) {
            car.sample(simulation,t);
            // Only the four wheel spheres collide. When the car lands on its roof
            // the simulated centre can be below the asphalt until the automatic reset.
            // Correct the display pose before placing the camera, leaving the race alone.
            if (abs(car.roll)>PI/2) {
                float ground=floor(null,car.x,car.y,car.z,2*h);
                keepRoofAboveRoad(car,h,ground,roadBias());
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
                shadowPoints[i*3+1]=y+roadBias();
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

    private float roadBias() {
        return race.course==0?25:6;
    }

    static void keepRoofAboveRoad(Race.Pose car,float halfHeight,float ground,float bias) {
        // The axle centres sit 50 units above the collision surface. Bound the
        // correction by the inverted portion of the roll so it fades on either side.
        float inverted=max(0f,(float)(-cos(car.roll)*cos(car.pitch)));
        float limit=inverted*(2*halfHeight-100+bias);
        car.y+=min(limit,max(0,ground+bias+halfHeight-car.y));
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
        frame=smooth?time*60:(int)(time*60);
        float t=smooth?race.fraction():1;
        player.sample(t);
        if (cpu!=null) cpu.sample(t);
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
        particles(dt,mode,t);
        gl.glDepthMask(true);
        gl.glDisable(GL_DEPTH_TEST);
    }
    void dispose() {
        for (Texture tex:images.values()) tex.dispose();
        for (Mesh m:meshes) m.dispose();
        shader.dispose();
    }

    void resetCamera(){
        camera.reset();
        particleClock=0;
        smoke.clear();
        boost.clear();
    }

    float cameraDistance() {
        Race.Pose c=player.car;
        return camera.eye.dst(c.x,c.y,c.z);
    }

    static final class Particle {
        float x,y,z,size,depth,base,speed,v,rx,ry,ax=.03f,ay=.03f;
        int born;
        boolean boost;
        Texture texture;
    }
    private final SmokePool smoke=new SmokePool(250,false,random),boost=new SmokePool(90,true,random);
    private Particle[] scenery, petals;
    private Texture smokeImage, flower;
    private Particle[] visible;
    private int count;
    private final Sort sort=new Sort();
    private static final Comparator<Particle> BACK_TO_FRONT=(a,b)->Float.compare(b.depth,a.depth);

    private void initParticles(Road mountainFloor) {
        smokeImage=new Texture(new SmokeAtlas());
        smokeImage.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        images.put("smoke06.png",smokeImage);
        textureBytes+=4L*smokeImage.getWidth()*smokeImage.getHeight();
        visible=new Particle[smoke.pool.length+boost.pool.length+450+99];
        if (race.course==0) return;
        boolean mountain=race.course==1;
        CourseMesh[] markers=CourseMesh.load(mountain?"T2Blossoms":"T3Lights");
        scenery=new Particle[markers.length];
        for (int i=0;i<markers.length;i++) {
            CourseMesh m=markers[i];
            Particle p=scenery[i]=new Particle();
            p.texture=image(m.materials[0]);
            p.x=m.x; p.y=m.y; p.z=m.z;
            p.size=512;
            if (mountain) {
                p.size=1500+random.nextInt(1000);
                float ground=floor(mountainFloor,p.x,p.y,p.z,5000);
                if (ground>p.y-4900) p.y=ground+p.size*.5f;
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
            p.texture=flower;
            p.size=45;
            p.speed=6+random.nextFloat()*6;
            p.x=path[j]+t*(path[j+3]-path[j])+random.nextFloat()*200-100;
            p.z=path[j+2]+t*(path[j+5]-path[j+2])+random.nextFloat()*200-100;
            p.base=floor(mountainFloor,p.x,path[j+1],p.z,5000);
            p.y=p.base+2+random.nextFloat()*2;
        }
    }

    // TextureAnimation.play keeps frame zero on the first nextTexture(). The
    // 20-frame stage limit expires before the fifth of the twelve source images.
    static int smokeFrame(int age) {
        return max(0,(50+age*1000/60)/83-1);
    }

    // initFadeAni blurs three times on each axis and scales the expanded image
    // back to 128. Build both material columns on load and on GL context restore.
    static final class SmokeAtlas extends FileTextureData {
        SmokeAtlas() {
            super(Gdx.files.internal("img/smoke06.jpg"),null,Pixmap.Format.RGBA8888,false);
        }
        @Override public int getWidth(){ return 256; }
        @Override public int getHeight(){ return 512; }

        @Override public Pixmap consumePixmap() {
            Pixmap jpg=super.consumePixmap();
            byte[] alpha=new byte[128*128];
            int[] source=new int[alpha.length];
            try (DataInputStream in=new DataInputStream(new InflaterInputStream(
                    Gdx.files.internal("img/smoke06.alpha").read()))) {
                in.readFully(alpha);
                for(int i=0;i<alpha.length;i++) {
                    int a=alpha[i]&255, grey=jpg.getPixel(i%128,i/128)>>>24;
                    source[i]=a|((grey*a+127)/255<<16);
                }
            } catch(IOException e) { throw new IllegalStateException("Smoke opacity",e); }
            finally { jpg.dispose(); }
            Pixmap atlas=new Pixmap(256,512,Pixmap.Format.RGBA8888);
            atlas.setBlending(Pixmap.Blending.None);
            int[] pixels=new int[260*260],temp=new int[pixels.length];
            for (int frame=0;frame<4;frame++) {
                int r=round((frame+1)*128/24f),n=128+6*r;
                Arrays.fill(pixels,0);
                for(int y=0;y<128;y++) System.arraycopy(source,y*128,pixels,(y+3*r)*n+3*r,128);
                for (int i=0;i<3;i++) {
                    blur(pixels,temp,n,r);
                    blur(temp,pixels,n,r);
                }
                for(int y=0;y<128;y++) for(int x=0;x<128;x++) {
                    int value=pixels[((2*y+1)*n/256)*n+(2*x+1)*n/256];
                    int a=value&255,grey=a==0?0:min(255,(value>>>16)*255/a);
                    atlas.drawPixel(x,y+128*frame,grey*0x01010100|a);
                    // ColorTransform is applied at source draw and again on rescale.
                    int tint=0xff000000 | (135+grey/4)<<16 | grey/4<<8;
                    atlas.drawPixel(x+128,y+128*frame,tint|a);
                }
            }
            return atlas;
        }

        // Box filter and transpose. Separate 16-bit lanes for premultiplied
        // monochrome and opacity keep the running sums independent.
        static void blur(int[] src,int[] dst,int n,int radius) {
            int width=2*radius+1;
            for (int y=0;y<n;y++) {
                int base=y*n,sum=0;
                for (int x=-radius;x<n;x++) {
                    if(x+radius<n) sum+=src[base+x+radius];
                    if(x>radius) sum-=src[base+x-radius-1];
                    if(x>=0) dst[x*n+y]=(((sum>>>16)+radius)/width<<16)|((sum&65535)+radius)/width;
                }
            }
        }
    }

    static final class SmokePool {
        final Particle[] pool;
        int next;
        SmokePool(int capacity,boolean boost,Random random) {
            pool=new Particle[capacity];
            for(int i=0;i<capacity;i++) {
                Particle p=pool[i]=new Particle();
                p.boost=boost;
                p.size=50+random.nextInt(50);
            }
            clear();
        }
        void clear() {
            next=0;
            for(Particle p:pool) p.born=-21;
        }
        void emit(Race.Car c,Race.Pose pose,float t,boolean replay,int frame) {
            if (!c.frontSkid && !c.rearSkid) return;
            double cp=cos(pose.pitch),fx=sin(pose.yaw)*cp,fy=sin(pose.pitch),fz=cos(pose.yaw)*cp;
            // Live adds the high speed pair before the fronts. Replay adds it last.
            for (int pair=0;pair<3;pair++) {
                boolean front=pair==(replay?1:2),extra=pair==(replay?2:1);
                if(front ? !c.frontSkid : !c.rearSkid || extra && c.mph<=75) continue;
                int offset=front?-150:50;
                for(int i=front?0:2,end=i+2;i<end;i++) {
                    Road.Wheel w=c.wheel(i);
                    Road.V old=c.previousWheels[i];
                    double dx=w.x-old.x,dy=w.y-old.y,dz=w.z-old.z;
                    Particle p=pool[next];
                    next=(next+1)%pool.length;
                    p.x=(int)(old.x+dx*t+fx*offset+(extra?(replay?dx:w.vel.x):0));
                    p.y=(int)(old.y+dy*t+fy*offset+(extra?(replay?dy:w.vel.y):0));
                    p.z=(int)(old.z+dz*t+fz*offset+(extra?(replay?dz:w.vel.z):0));
                    p.born=frame;
                }
            }
        }
    }

    static boolean useBoost(Race.Car player) {
        return player.name.equals("HachiRoku") && player.boost>0 && player.boost<=30;
    }

    private void scatter(Particle p) {
        Race.Car c=race.player;
        p.v*=.95f;
        float dx=p.x-c.x,dy=p.y-c.y,dz=p.z-c.z;
        if (dx*dx+dy*dy+dz*dz<player.d*player.d*81 && p.v<2) p.v=50+random.nextFloat()*50;
        if (random.nextFloat()>.95f) {
            p.ax=-.1f*random.nextFloat();
            p.ay=-.1f*random.nextFloat();
        }
        p.rx+=p.ax; p.ry+=p.ay;
        p.y=max(p.y,p.base)+(float)sin(p.rx)*p.speed+p.v-9;
        p.x+=(float)(sin(p.ry)*cos(p.rx))*p.speed;
        p.z-=(float)(cos(p.ry)*cos(p.rx))*p.speed;
    }

    private void particles(float dt,int mode,float t) {
        int previousFrame=particleFrame;
        particleClock+=dt*60;
        while (particleClock>=1) {
            particleClock-=1;
            particleFrame++;
            if (mode!=1) {
                // attachSmokeDecal checks the player's controller even for CPU smoke.
                SmokePool selected=useBoost(race.player)?boost:smoke;
                selected.emit(race.player,player.car,t,race.replaying,particleFrame);
                if (cpu!=null) selected.emit(race.cpu,cpu.car,t,race.replaying,particleFrame);
            }
        }
        count=0;
        if (scenery!=null) for(Particle p:scenery) queue(p);
        if (petals!=null) {
            // addModel(plane) leaves simulationMode false. The renderer calls
            // Blossom.UPDATE once per visible frame, outside the physics loop.
            for (Particle p:petals) {
                if (!queue(p)) continue;
                for (int i=previousFrame;i<particleFrame;i++) scatter(p);
                p.depth=camera.depth(p.x,p.y,p.z);
            }
        }
        queueSmoke(smoke);
        queueSmoke(boost);
        sort.sort(visible,BACK_TO_FRONT,0,count);
        Texture active=null;
        for(int i=0;i<count;i++) {
            Particle p=visible[i];
            if(active!=p.texture || ptr==spriteVerts.length) flush(active);
            active=p.texture;
            if (active==flower) {
                scratch.set(1,0,0).rotateRad(Vector3.Y,p.ry);
                other.set(0,1,0).rotateRad(Vector3.X,p.rx).rotateRad(Vector3.Y,p.ry);
                sprite(p,1,scratch,other);
            } else {
                float aspect=active==smokeImage?1:active.getWidth()/(float)active.getHeight();
                sprite(p,aspect,camera.right,camera.up);
            }
        }
        flush(active);
    }

    private void queueSmoke(SmokePool smoke) {
        for (Particle p:smoke.pool) {
            if (particleFrame-p.born>20) continue;
            p.texture=smokeImage;
            queue(p);
        }
    }

    private boolean queue(Particle p) {
        p.depth=camera.depth(p.x,p.y,p.z);
        // Petals are model planes. Other objects use Engine3D.transformSprite.
        if (p.texture==flower ? p.depth<=75 || p.depth>50000 : p.depth<=100 || p.depth>=36000) return false;
        scratch.set(p.x,p.y,p.z).sub(camera.eye);
        float halfHeight=p.depth*.46630766f; // tan(50 degrees / 2)
        float margin=p.texture==flower?p.size:p.size*.5f;
        if(abs(scratch.dot(camera.up))>halfHeight+margin ||
                abs(scratch.dot(camera.right))>halfHeight*camera.aspect+margin) return false;
        visible[count++]=p;
        return true;
    }

    private final Vector3 scratch=new Vector3(),other=new Vector3();
    private static final int[] CORNERS={0,1,2,2,3,0};

    private void sprite(Particle p,float aspect,Vector3 right,Vector3 up) {
        for (int corner:CORNERS) {
            float u=corner==1 || corner==2 ? 1 : 0,v=corner>=2 ? 1 : 0;
            float a=(u-.5f)*p.size*aspect,b=(.5f-v)*p.size;
            spriteVerts[ptr++]=p.x+right.x*a+up.x*b;
            spriteVerts[ptr++]=p.y+right.y*a+up.y*b;
            spriteVerts[ptr++]=p.z+right.z*a+up.z*b;
            if (p.texture==smokeImage) {
                u=(u*127+.5f+(p.boost?128:0))/256;
                v=(v*127+.5f+128*smokeFrame(particleFrame-p.born))/512;
            }
            spriteVerts[ptr++]=u;
            spriteVerts[ptr++]=v;
            spriteVerts[ptr++]=WHITE;
        }
    }

    private void flush(Texture tex) {
        if (ptr==0) return;
        tex.bind();
        sprites.setVertices(spriteVerts,0,ptr).render(shader,GL_TRIANGLES);
        ptr=0;
    }
}
