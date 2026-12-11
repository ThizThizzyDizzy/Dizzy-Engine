package com.thizthizzydizzy.dizzyengine.graphics.composite;
import com.thizthizzydizzy.dizzyengine.graphics.Renderer;
import java.nio.ByteBuffer;
import java.util.*;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import static com.thizthizzydizzy.dizzyengine.platform.GL.*;

/** Real-GL pixel and lifecycle regression. Run with DISPLAY or xvfb-run. */
public class CompositeRenderingTest{
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static long time;
    static final int SIZE=64;
    static final Matrix4f MODEL=new Matrix4f();
    static byte[] pixels(CompositeFace face,boolean composite,float alpha){
        glClearColor(.1f,.2f,.3f,1);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        if(composite)face.render(MODEL,1,1,1,alpha);else face.renderDirect(MODEL,1,1,1,alpha);
        ByteBuffer data=org.lwjgl.BufferUtils.createByteBuffer(SIZE*SIZE*4);
        glReadPixels(0,0,SIZE,SIZE,GL_RGBA,GL_UNSIGNED_BYTE,data);
        byte[] result=new byte[data.remaining()];data.get(result);return result;
    }
    static void warm(CompositeFace face,long bytes){
        for(int i=0;i<100 && CompositeManager.getUsedVramBytes()<bytes;i++){
            CompositeManager.beginFrame();pixels(face,true,1);
        }
        check(CompositeManager.getUsedVramBytes()>=bytes,"Cache failed to warm within timing budget");
    }
    static void equal(byte[] a,byte[] b){
        int max=0;
        for(int i=0;i<a.length;i++)max=Math.max(max,Math.abs((a[i]&255)-(b[i]&255)));
        check(max<=2,"Composite/direct pixel mismatch: "+max);
    }
    static CompositeLayer solid(String key,float l,float t,float r,float b,float red,float green,float blue,float a,boolean dynamic){
        return new CompositeLayer(key,0,l,t,r,b,red,green,blue,a,dynamic);
    }
    static List<CompositeLayer> layers(float fade){return List.of(
        solid("base",0,0,1,1,.7f,.5f,.3f,1,false),
        solid("window",.1f,.1f,.8f,.8f,.1f,.3f,.9f,.5f,false),
        solid("fade",.2f,.2f,.9f,.9f,.9f,.2f,.1f,fade,true),
        solid("above",.3f,.3f,1.2f,1.2f,.1f,.9f,.4f,.4f,false),
        solid("above2",.4f,.4f,.6f,.6f,.9f,.9f,.4f,.7f,false));}
    public static void main(String[] args) throws Exception{
        check(GLFW.glfwInit(),"GLFW init");
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE,GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,3);GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,3);
        long window=GLFW.glfwCreateWindow(SIZE,SIZE,"Composite test",0,0);check(window!=0,"Window");
        GLFW.glfwMakeContextCurrent(window);GL.createCapabilities();
        CompositeManager.clock=()->time;
        CompositeManager.setBakeTargetFrameMillis(1000);CompositeManager.setBakeTimeFraction(1);
        // Renderer setters require a shader; use a regular engine shader for its matrix state.
        var engineShader=new com.thizthizzydizzy.dizzyengine.graphics.Shader(
            "#version 330 core\nlayout(location=0) in vec2 pos;void main(){gl_Position=vec4(pos,0,1);}",
            "#version 330 core\nout vec4 c;void main(){c=vec4(1);}","TEST");
        Renderer.setDefaultShader(engineShader);Renderer.resetShader();
        Renderer.projection(new Matrix4f().setOrtho(0,1,1,0,-1,1));Renderer.view(new Matrix4f());
        glViewport(0,0,SIZE,SIZE);glEnable(GL_DEPTH_TEST);glDepthFunc(GL11.GL_LESS);
        CompositeManager.setVramLimitBytes(2L*SIZE*SIZE*4);
        try(var face=new CompositeFace(SIZE,SIZE)){
            face.setLayers(layers(.6f));
            pixels(face,true,1);check(CompositeManager.getBakeCount()==0,"Baked before quiet period");
            time=600_000_000L;CompositeManager.beginFrame();
            byte[] direct=pixels(face,false,1),cached=pixels(face,true,1);equal(direct,cached);
            warm(face,2L*SIZE*SIZE*4);
            check(CompositeManager.getBakeCount()==2,"Expected two ordered static runs");
            CompositeManager.beginFrame();CompositeManager.setDebugCaptureEnabled(true);
            pixels(face,true,1);
            var stats=CompositeManager.getFrameStats();
            check(stats.cachedDraws()==2 && stats.directLayers()==1 && stats.depthDraws()==3,"Wrong cached/direct/depth counters");
            check(stats.savedDraws()==2 && stats.uncompositedDraws()==10 && stats.netSavedDraws()==4,"Wrong draw savings");
            check(stats.bakes()==0 && stats.bakeLayers()==0,"Warm frame reported bake cost");
            check(CompositeManager.getDebugFaces().size()==1,"Face debug marker missing");
            CompositeManager.beginFrame();check(CompositeManager.getDebugFaces().isEmpty(),"Stale debug markers");
            check(CompositeManager.getFrameStats().sceneDraws()==0,"Frame counters did not reset");
            CompositeManager.setDebugCaptureEnabled(false);
            long count=CompositeManager.getBakeCount();
            for(int i=0;i<20;i++){
                time+=16_000_000;CompositeManager.beginFrame();face.setLayers(layers(.6f-i*.02f));
                equal(pixels(face,false,1),pixels(face,true,1));
            }
            check(CompositeManager.getBakeCount()==count,"Fading damage caused rebakes");
            equal(pixels(face,false,.2f),pixels(face,true,.2f));
            check(CompositeManager.getBakeCount()==count,"Tint caused rebake");
            CompositeManager.setVramLimitBytes(0);check(CompositeManager.getUsedVramBytes()==0,"Shrink did not release VRAM");
            equal(pixels(face,false,1),pixels(face,true,1));
            CompositeManager.setVramLimitBytes(2L*SIZE*SIZE*4);CompositeManager.beginFrame();pixels(face,true,1);
            warm(face,2L*SIZE*SIZE*4);
            check(CompositeManager.getUsedVramBytes()==2L*SIZE*SIZE*4,"Growth did not admit textures");
            // Repeatedly rendering a competing face must not evict the visible one.
            try(var other=new CompositeFace(SIZE,SIZE)){
                other.setLayers(layers(.5f));time+=600_000_000L;
                count=CompositeManager.getBakeCount();
                for(int i=0;i<30;i++){CompositeManager.beginFrame();pixels(face,true,1);pixels(other,true,1);}
                check(CompositeManager.getBakeCount()==count,"Over-budget visible faces churned");
            }
        }
        check(CompositeManager.getUsedVramBytes()==0,"Face close leaked textures");
        // Automatic change detection excludes an animation without a game hint.
        try(var face=new CompositeFace(SIZE,SIZE)){
            for(int i=0;i<40;i++){
                face.setLayers(List.of(solid("base",0,0,1,1,1,1,1,1,false),
                    solid("auto",0,0,1,1,1,0,0,1-i*.01f,false)));
                time+=16_000_000;CompositeManager.beginFrame();pixels(face,true,1);
            }
            check(CompositeManager.getUsedVramBytes()==0,"Automatically changing layer baked");
            time+=600_000_000L;CompositeManager.beginFrame();pixels(face,true,1);
            check(CompositeManager.getUsedVramBytes()>0,"Settled layer never baked");
        }
        // Asymmetric source proves top-origin UVs and the offscreen texture flip.
        int texture=glGenTextures();glBindTexture(GL_TEXTURE_2D,texture);
        ByteBuffer source=org.lwjgl.BufferUtils.createByteBuffer(16);
        source.put(new byte[]{-1,0,0,-1, 0,-1,0,-1, 0,0,-1,-1, -1,-1,0,-1}).flip();
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,2,2,0,GL_RGBA,GL_UNSIGNED_BYTE,source);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        try(var face=new CompositeFace(SIZE,SIZE)){
            face.setLayers(List.of(new CompositeLayer("texture",texture,0,0,1,1),
                solid("transparent",0,0,1,1,1,1,1,0,false)));
            time+=600_000_000;CompositeManager.beginFrame();
            var direct=pixels(face,false,1);equal(direct,pixels(face,true,1));
            int topLeft=((SIZE-1)*SIZE)*4;
            check((direct[topLeft+2]&255)==255 && (direct[topLeft]&255)==0,"Texture vertically inverted");
            // Logical upper-right tile is yellow; clipping retains the original UV scale.
            face.setLayers(List.of(new CompositeLayer("texture",texture,-1,0,1,1,1,1,1,1,false,0,0,1,.5f),
                solid("transparent",0,0,1,1,1,1,1,0,false)));
            time+=600_000_000;CompositeManager.beginFrame();
            direct=pixels(face,false,1);equal(direct,pixels(face,true,1));
            check((direct[topLeft]&255)==255 && (direct[topLeft+1]&255)==255,"Subrect UV or clipping incorrect");
            check(glGetInteger(GL_DEPTH_FUNC)==GL11.GL_LESS,"Depth function not restored");
            check(glGetInteger(GL_TEXTURE_BINDING_2D)==texture,"Texture binding not restored");
            float[] clear=new float[4];glGetFloatv(GL_COLOR_CLEAR_VALUE,clear);
            check(Math.abs(clear[0]-.1f)<.001f,"Clear color not restored");
        }
        glDeleteTextures(texture);
        check(GL11.glGetError()==0,"GL error");
        try(var retained=new CompositeFace(SIZE,SIZE)){
            retained.setLayers(layers(.4f));time+=600_000_000L;CompositeManager.beginFrame();
            var expected=pixels(retained,true,1);
            long count=CompositeManager.getBakeCount();
            engineShader.abandonContext();CompositeManager.abandonContext();
            GLFW.glfwDestroyWindow(window);
            window=GLFW.glfwCreateWindow(SIZE,SIZE,"Restored composite test",0,0);
            check(window!=0,"Replacement context");GLFW.glfwMakeContextCurrent(window);GL.createCapabilities();
            glViewport(0,0,SIZE,SIZE);glEnable(GL_DEPTH_TEST);glDepthFunc(GL11.GL_LESS);
            CompositeManager.beginFrame();equal(expected,pixels(retained,true,1));
            warm(retained,2L*SIZE*SIZE*4);
            check(CompositeManager.getBakeCount()==count+2,"Context restoration did not rebake retained faces");
        }
        CompositeManager.close();engineShader.close();
        GLFW.glfwDestroyWindow(window);GLFW.glfwTerminate();
        System.out.println("CompositeRenderingTest passed (pixel parity, fade stability, budget shrink/growth, pressure, cleanup)");
    }
}
