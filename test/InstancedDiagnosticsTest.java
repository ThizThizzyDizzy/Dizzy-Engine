package com.thizthizzydizzy.dizzyengine.graphics.batch;
import com.thizthizzydizzy.dizzyengine.DizzyEngine;
import com.thizthizzydizzy.dizzyengine.graphics.*;
import com.thizthizzydizzy.dizzyengine.graphics.mesh.*;
import com.thizthizzydizzy.dizzyengine.graphics.mesh.builder.AxialQuadMeshBuilder;
import com.thizthizzydizzy.dizzyengine.debug.performance.InstanceDiagnostics;
import com.thizthizzydizzy.dizzyengine.world.object.WorldObject;
import org.joml.*;
import org.lwjgl.glfw.GLFW;
/** Real static/dynamic instanced draws produce aggregate counters. */
public class InstancedDiagnosticsTest{
    static final Mesh MESH=new AxialQuadMeshBuilder().quadXY(0,0,1,1,0,true,0,0,1,1).build();
    static class ObjectInstance extends WorldObject implements Instanceable{
        public Mesh getMesh(){return MESH;}
        public boolean canInstance(WorldObject other){return other instanceof ObjectInstance;}
    }
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    public static void main(String[] args) throws Exception{
        check(GLFW.glfwInit(),"GLFW init");GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE,GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,4);GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,3);
        long window=GLFW.glfwCreateWindow(64,64,"Instanced diagnostics",0,0);check(window!=0,"Window");
        GLFW.glfwMakeContextCurrent(window);org.lwjgl.opengl.GL.createCapabilities();
        DizzyEngine.screenSize.set(64,64);
        var shader=Shader.loadInternal("vert.shader","frag.shader");Renderer.setDefaultShader(shader);Renderer.resetShader();
        Renderer.projection(new Matrix4f().setOrtho(0,4,4,0,-1,1));Renderer.view(new Matrix4f());
        InstanceDiagnostics.beginFrame();
        try(var stat=new Batch(BatchType.STATIC_INSTANCED,new Material(null,0));var dynamic=new Batch(BatchType.DYNAMIC_INSTANCED,new Material(null,0))){
            for(int i=0;i<3;i++){var o=new ObjectInstance();o.setPosition(new Vector3f(i,0,0));stat.objects.add(o);}
            for(int i=0;i<2;i++){var o=new ObjectInstance();o.setPosition(new Vector3f(i,2,0));dynamic.objects.add(o);}
            stat.render();dynamic.render();
            var stats=InstanceDiagnostics.getStats();
            check(stats.draws()==2 && stats.instances()==5 && stats.savedDraws()==3,"Wrong draw/instance totals");
            check(stats.staticDraws()==1 && stats.dynamicDraws()==1,"Static/dynamic classification wrong");
            InstanceDiagnostics.beginFrame();stat.render();
            check(InstanceDiagnostics.getStats().instances()==3,"Frame counters did not reset");
        }
        check(org.lwjgl.opengl.GL11.glGetError()==0,"GL error");
        shader.close();GLFW.glfwDestroyWindow(window);GLFW.glfwTerminate();
        System.out.println("InstancedDiagnosticsTest passed (actual static/dynamic draws and aggregate counters)");
    }
}
