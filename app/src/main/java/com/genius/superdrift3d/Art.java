package com.genius.superdrift3d;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.content.Context;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.FileTextureData;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.math.Matrix4;

import java.io.DataInputStream;
import java.util.HashMap;
import java.util.zip.InflaterInputStream;

/** Draw in the author's 750 x 422 stage coordinates. Extra screen space extends past both edges. */
final class Art {
    static final int WHITE=0xffffff, BLACK=0, ICE=0x8ee7ff;
    final SpriteBatch batch=new SpriteBatch();
    private final HashMap<String,Texture> images=new HashMap<>();
    private final Glyphs[] fonts=new Glyphs[5];
    private final Matrix4 projection=new Matrix4();
    float left,right,top,bottom,scale,safeLeft,safeRight;
    private final Texture pixel;

    Art(){
        Pixmap p=new Pixmap(1,1,Pixmap.Format.RGBA8888);
        p.setColor(1,1,1,1);p.fill();
        pixel=managed(p);resize();
    }
    void resize(){
        float w=Gdx.graphics.getWidth(),h=Gdx.graphics.getHeight();
        scale=Math.min(w/750f,h/422f);
        left=(750-w/scale)/2; right=750-left;
        top=(422-h/scale)/2; bottom=422-top;
        safeLeft=left+Gdx.graphics.getSafeInsetLeft()/scale;
        safeRight=right-Gdx.graphics.getSafeInsetRight()/scale;
        projection.setToOrtho2D(left,top,right-left,bottom-top);
        batch.setProjectionMatrix(projection);
    }
    float x(int screen){return left+screen/scale;}
    float y(int screen){return top+screen/scale;}
    void begin(){
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        batch.begin();
    }
    void end(){batch.end();}
    private static Texture managed(Pixmap p){
        return new Texture(new PixmapTextureData(p,p.getFormat(),false,false,true));
    }
    // JPEG3 has an independent 8-bit alpha channel. Rebuild it on every managed reload.
    private static final class Alpha extends FileTextureData {
        private final FileHandle alpha;
        Alpha(FileHandle jpeg,FileHandle mask){
            super(jpeg,null,Pixmap.Format.RGBA8888,false);alpha=mask;
        }
        @Override public Pixmap consumePixmap(){
            Pixmap src=super.consumePixmap();
            int w=src.getWidth(),h=src.getHeight();
            Pixmap dst=new Pixmap(w,h,Pixmap.Format.RGBA8888);
            dst.setBlending(Pixmap.Blending.None);
            dst.drawPixmap(src,0,0);
            src.dispose();
            try(DataInputStream stream=new DataInputStream(new InflaterInputStream(alpha.read()))){
                byte[] a=new byte[w*h];stream.readFully(a);
                java.nio.ByteBuffer b=dst.getPixels();
                for(int i=0;i<a.length;i++)b.put(i*4+3,a[i]);
            }catch(Exception ex){dst.dispose();throw new IllegalStateException(alpha.path(),ex);}
            return dst;
        }
    }
    static Texture texture(String name){
        FileHandle f=Gdx.files.internal("img/"+name);
        Texture t=f.exists()?new Texture(f):new Texture(new Alpha(f.sibling(f.nameWithoutExtension()+".jpg"),
                f.sibling(f.nameWithoutExtension()+".alpha")));
        t.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        return t;
    }
    // Keep the original SD3D badge on the tachometer.
    private Texture badge(){
        Bitmap badge=android.graphics.BitmapFactory.decodeResource(
                ((Context)Gdx.app).getResources(),R.drawable.badge);
        int width=badge.getWidth(),height=badge.getHeight();
        Pixmap pix=new Pixmap(width,height,Pixmap.Format.RGBA8888);
        pix.setBlending(Pixmap.Blending.None);
        for(int y=0;y<height;y++) for(int x=0;x<width;x++){
            int argb=badge.getPixel(x,y);
            pix.drawPixel(x,y,Integer.rotateLeft(argb,8));
        }
        badge.recycle();
        Texture t=managed(pix);
        t.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        return t;
    }
    Texture get(String name){
        Texture t=images.get(name);
        if(t==null){t=name.equals("logo02a.png")?badge():texture(name);images.put(name,t);}
        return t;
    }
    void tint(int rgb,float a){
        batch.setColor((rgb>>16&255)/255f,(rgb>>8&255)/255f,(rgb&255)/255f,a);
    }
    void rect(float x,float y,float w,float h,int color,float alpha){
        tint(color,alpha); batch.draw(pixel,x,422-y-h,w,h);
    }
    void line(float x,float y,float w,float h,float angle,int color,float alpha){
        tint(color,alpha);
        batch.draw(pixel,x,422-y-h/2,0,h/2,w,h,1,1,-angle,0,0,1,1,false,false);
    }
    void box(float x,float y,float w,float h,int col,float a){
        rect(x-w/2,y-h/2,w,h,col,a);
    }
    void pic(String name,float x,float y){
        Texture t=get(name);pic(name,x,y,t.getWidth(),t.getHeight(),1);
    }
    void pic(String name,float x,float y,float w,float h,float alpha){
        tint(WHITE,alpha); batch.draw(get(name),x-w/2,422-y-h/2,w,h);
    }
    void txt(String s,float x,float y,int face,float size){
        text(s,x,y,face,size,WHITE,true);
    }
    void field(String s,float x,float y,int face,float size,int color,float maxWidth){
        Glyphs g=fonts[face];
        if(g==null)fonts[face]=g=new Glyphs(face);
        float width=0;
        for(int i=0;i<s.length();i++)width+=g.advance[s.charAt(i)];
        text(s,x,y,face,Math.min(size,maxWidth*Glyphs.EM/width),color,false);
    }
    void text(String s,float x,float y,int face,float size,int color,boolean center){
        Glyphs g=fonts[face];
        if(g==null)fonts[face]=g=new Glyphs(face);
        float mul=size/Glyphs.EM;
        if(center)for(int i=0;i<s.length();i++)x-=g.advance[s.charAt(i)]*mul*.5f;
        tint(color,1);
        float w=Glyphs.CELL*mul;
        for(int i=0;i<s.length();i++){
            int c=s.charAt(i);
            if(c>32)batch.draw(g.atlas,x+(g.advance[c]*mul-w)/2,422-y-w/2,w,w,
                    (c%16)*Glyphs.CELL,(c/16-2)*Glyphs.CELL,Glyphs.CELL,Glyphs.CELL,false,false);
            x+=g.advance[c]*mul;
        }
    }
    private static final class Glyphs {
        static final int EM=48,CELL=64;
        final float[] advance=new float[128];
        final Texture atlas;
        Glyphs(int id){
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
            p.setTypeface(id==0?Typeface.DEFAULT_BOLD:Typeface.createFromAsset(
                    ((Context)Gdx.app).getAssets(),"font/"+id+".ttf"));
            p.setTextSize(EM);p.setColor(-1);p.setTextAlign(Paint.Align.CENTER);
            Bitmap bitmap=Bitmap.createBitmap(CELL*16,CELL*6, Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(bitmap);
            Rect bbox=new Rect();p.getTextBounds("H",0,1,bbox);
            for(int c=32;c<128;c++){
                String s=Character.toString((char)c);
                advance[c]=p.measureText(s);
                canvas.drawText(s,(c%16+.5f)*CELL,(c/16-1.5f)*CELL-bbox.centerY(),p);
            }
            atlas=mask(bitmap);
        }
    }
    static Texture mask(Bitmap bitmap){
        Pixmap pix=new Pixmap(bitmap.getWidth(),bitmap.getHeight(),Pixmap.Format.LuminanceAlpha);
        int[] row=new int[bitmap.getWidth()];
        java.nio.ByteBuffer buf=pix.getPixels();
        for(int y=0;y<bitmap.getHeight();y++){
            bitmap.getPixels(row,0,row.length,0,y,row.length,1);
            for(int argb:row)buf.put((byte)255).put((byte)(argb>>>24));
        }
        buf.flip();bitmap.recycle();
        Texture texture=managed(pix);
        texture.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        return texture;
    }
    void dispose(){
        batch.dispose(); release(pixel);
        for(Texture t:images.values()){
            if(t.getTextureData() instanceof PixmapTextureData)release(t);else t.dispose();
        }
        for(Glyphs font:fonts)if(font!=null)release(font.atlas);
    }
    static void release(Texture t){t.dispose();t.getTextureData().consumePixmap().dispose();}
}
