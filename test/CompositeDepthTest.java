package com.thizthizzydizzy.dizzyengine.graphics.composite;
import com.thizthizzydizzy.dizzyengine.graphics.*;
import java.nio.ByteBuffer;
import java.util.*;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import static com.thizthizzydizzy.dizzyengine.platform.GL.*;

/** Zoomed, sloped-face regression: depth-tested decals must match painter order. */
public class CompositeDepthTest{
    static final int SIZE=256;
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    static byte[] render(CompositeFace face,Matrix4f model,boolean depth){
        if(depth)glEnable(GL_DEPTH_TEST);else glDisable(GL_DEPTH_TEST);
        glClearColor(0,0,0,1);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        face.renderDirect(model);
        return readPixels();
    }
    static byte[] readPixels(){
        ByteBuffer pixels=org.lwjgl.BufferUtils.createByteBuffer(SIZE*SIZE*4);
        glReadPixels(0,0,SIZE,SIZE,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        byte[] result=new byte[pixels.remaining()];pixels.get(result);return result;
    }
    public static void main(String[] args) throws Exception{
        check(GLFW.glfwInit(),"GLFW");GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE,GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_DEPTH_BITS,24);
        long window=GLFW.glfwCreateWindow(SIZE,SIZE,"Depth test",0,0);check(window!=0,"Window");
        GLFW.glfwMakeContextCurrent(window);org.lwjgl.opengl.GL.createCapabilities();
        var shader=new Shader("#version 330 core\nvoid main(){gl_Position=vec4(0);}","#version 330 core\nout vec4 c;void main(){c=vec4(1);}","TEST");
        Renderer.setDefaultShader(shader);Renderer.resetShader();
        glViewport(0,0,SIZE,SIZE);
        var layers=new ArrayList<CompositeLayer>();
        layers.add(new CompositeLayer("bottom",0,0,.5f,1,1,1,0,0,1,false));
        layers.add(new CompositeLayer("top",0,0,0,1,.5f,1,0,0,1,false));
        for(int i=0;i<12;i++)layers.add(new CompositeLayer(i,0,.08f+i*.025f,.07f+i*.033f,.9f-i*.015f,.93f-i*.017f,0,1,0,1,false));
        int mismatches=0;
        try(var face=new CompositeFace(SIZE,SIZE);var behind=new CompositeFace(SIZE,SIZE)){
            behind.setLayers(List.of(new CompositeLayer("behind",0,0,0,1,1,0,0,1,1,false)));
            face.setLayers(layers);
            Matrix4f model=new Matrix4f().rotateX(.87f).rotateY(.29f).translate(-.5f,-.5f,0);
            for(int i=0;i<50;i++){
                float zoom=.65f+i*.0213f;
                Renderer.projection(new Matrix4f().setOrtho(-zoom,zoom,-zoom,zoom,.1f,10000));
                Renderer.view(new Matrix4f().translate(.0137f*i,.0021f*i,-20));
                byte[] reference=render(face,model,false),actual=render(face,model,true);
                for(int p=0;p<actual.length;p+=4)if(reference[p]!=actual[p]||reference[p+1]!=actual[p+1])mismatches++;
                check(glGetInteger(GL_DEPTH_WRITEMASK)!=0,"Depth writes not restored");
                behind.renderDirect(new Matrix4f(model).translate(0,0,-1));
                var occluded=readPixels();
                for(int p=0;p<actual.length;p+=4)if(reference[p]!=0||reference[p+1]!=0)
                    check(occluded[p]==reference[p] && occluded[p+1]==reference[p+1],"Tiled face failed to occlude later geometry at zoom "+zoom);
                glDepthMask(false);face.renderDirect(model,1,1,1,.2f);
                check(glGetInteger(GL_DEPTH_WRITEMASK)==0,"Transparent caller's depth mask changed");
                glDepthMask(true);
            }
        }
        CompositeManager.close();shader.close();GLFW.glfwDestroyWindow(window);GLFW.glfwTerminate();
        check(mismatches==0,"Depth-rejected decal pixels while zooming: "+mismatches);
        System.out.println("CompositeDepthTest passed (50 zoom/view transforms)");
    }
}
