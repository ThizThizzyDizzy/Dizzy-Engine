package com.thizthizzydizzy.dizzyengine.ui;
import static com.thizthizzydizzy.dizzyengine.platform.GL.*;
import com.thizthizzydizzy.dizzyengine.DizzyEngine;
import com.thizthizzydizzy.dizzyengine.debug.performance.PerformanceTracker;
import com.thizthizzydizzy.dizzyengine.graphics.Renderer;
import org.joml.Matrix4f;
import static org.lwjgl.glfw.GLFW.GLFW_RELEASE;
import org.joml.Vector2d;
import org.joml.Vector2i;
public class FlatUI extends UILayer{
    public final Vector2d[] cursorPosition = new Vector2d[DizzyEngine.CURSOR_LIMIT];
    private final Matrix4f viewMatrix = new Matrix4f().setTranslation(0, 0, -5);
    private final Matrix4f projectionMatrix = new Matrix4f();
    @Override
    public void init(){
    }
    @Override
    public void render(double deltaTime){
        if(menu==null)return;
        glDisable(GL_CULL_FACE);
        glDisable(GL_DEPTH_TEST);
        Renderer.view(viewMatrix);
        Renderer.projection(projectionMatrix);
        PerformanceTracker.push(menu);
        menu.render(deltaTime);
        PerformanceTracker.pop();
    }
    @Override
    public void cleanup(){
    }
    @Override
    protected void onChar(int id, int codepoint){
        if(menu!=null)menu.onChar(id, codepoint);
    }
    @Override
    protected void onCharMods(int id, int codepoint, int mods){
        if(menu!=null)menu.onCharMods(id, codepoint, mods);
    }
    @Override
    protected void onCursorEnter(int id, boolean entered){
        if(entered){
            if(cursorPosition[id]==null)cursorPosition[id] = new Vector2d();
        }else{
            cursorPosition[id] = null;
            if(menu!=null)menu.onCursorFocusLost(id);
        }
    }
    @Override
    protected void onCursorPos(int id, double xpos, double ypos){
        onCursorEnter(id, true);
        cursorPosition[id].set(xpos, ypos);
        if(menu!=null)menu.onCursorPos(id, xpos, ypos);
    }
    @Override
    protected void onKey(int id, int key, int scancode, int action, int mods){
        if(menu!=null)menu.onKey(id, key, scancode, action, mods);
    }
    @Override
    protected void onMouseButton(int id, int button, int action, int mods){
        if(menu==null)return;
        Vector2d pos = cursorPosition[id];
        if(pos==null){
            // Window decorations can emit releases after the cursor leaves.
            // Clear hover, but release a pressed control without activating it.
            menu.onCursorFocusLost(id);
            if(action!=GLFW_RELEASE)return;
            pos = new Vector2d(Double.NaN, Double.NaN);
        }
        menu.onMouseButton(id, pos, button, action, mods);
    }
    @Override
    protected void onScroll(int id, double xoffset, double yoffset){
        if(menu!=null&&cursorPosition[id]!=null)menu.onScroll(id, cursorPosition[id], xoffset, yoffset);
    }
    @Override
    protected void onDrop(int id, int count, long names){
        if(menu!=null&&cursorPosition[id]!=null)menu.onDrop(id, cursorPosition[id], count, names);
    }
    @Override
    protected void onJoystick(int id, int jid, int event){
        if(menu!=null)menu.onJoystick(id, jid, event);
    }
    @Override
    protected void onScreenSize(Vector2i screenSize){
        size.set(screenSize);
        if(menu!=null)menu.setSize(size);
        projectionMatrix.setOrtho(0, size.x, size.y, 0, 0.1f, 10f);
    }
    @Override
    public float getUnitScale(){
        return 1;
    }
}
