package com.thizthizzydizzy.dizzyengine.debug.performance;
import com.thizthizzydizzy.dizzyengine.DizzyEngine;
import com.thizthizzydizzy.dizzyengine.DizzyLayer;
import com.thizthizzydizzy.dizzyengine.graphics.Renderer;
import com.thizthizzydizzy.dizzyengine.graphics.composite.CompositeManager;
import java.util.Locale;
import com.thizthizzydizzy.dizzyengine.graphics.image.Color;
import static com.thizthizzydizzy.dizzyengine.platform.GL.*;
import com.thizthizzydizzy.dizzyengine.world.flat.FlatWorldLayer;
import com.thizthizzydizzy.dizzyengine.world.object.WorldObject;
import java.util.function.Function;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
public class PerformanceOverlay extends DizzyLayer{
    {
        zIndex = Z_INDEX_OFFSET_DEBUG; // NOTHING should ever render over the debug performance overlay.
    }
    private static PerformanceOverlay layer;
    private final Matrix4f viewMatrix = new Matrix4f().setTranslation(0, 0, -4);
    private final Matrix4f projectionMatrix = new Matrix4f().ortho(0, 100, 100, 0, 10, -10);
    public static void initialize(){
        if(layer==null)DizzyEngine.addLayer(layer = new PerformanceOverlay());
    }
    private int currentPage = 0;
    private static final int numPages = 3;
    private boolean showCompositeFaces = true;
    private int subpage = 1;
    private static final int numSubpages2 = 2;
    @Override
    public void init(){
    }
    @Override
    public void cleanup(){
        CompositeManager.setDebugCaptureEnabled(false);
    }
    @Override
    protected void onKey(int id, int key, int scancode, int action, int mods){
        if(action!=GLFW.GLFW_PRESS)return;
        if(key==GLFW.GLFW_KEY_F11){
            scroll = 0;
            currentPage++;
            if(currentPage>numPages)currentPage = 0;
            updateDebugCapture();
        }
        if(currentPage==3 && (key==GLFW.GLFW_KEY_PAGE_DOWN || key==GLFW.GLFW_KEY_PAGE_UP)){
            showCompositeFaces=!showCompositeFaces;
            updateDebugCapture();
        }
        if(currentPage==1){
            if(key==GLFW.GLFW_KEY_PAGE_DOWN)scroll += 8;
            if(key==GLFW.GLFW_KEY_PAGE_UP)scroll = Math.max(0, scroll-8);
        }
        if(currentPage==2){
            if(key==GLFW.GLFW_KEY_PAGE_DOWN)subpage++;
            if(key==GLFW.GLFW_KEY_PAGE_UP)subpage--;
            if(subpage<1)subpage = 1;
            if(subpage>numSubpages2)subpage = numSubpages2;
        }
    }
    private void updateDebugCapture(){
        boolean enabled=currentPage==3 && showCompositeFaces;
        CompositeManager.setDebugCaptureEnabled(enabled);
    }
    @Override
    public void render(double deltaTime){
        glDisable(GL_CULL_FACE);
        glDisable(GL_DEPTH_TEST);
        Renderer.setExactView(viewMatrix);
        Renderer.projection(new Matrix4f().ortho(0, DizzyEngine.screenSize.x, DizzyEngine.screenSize.y, 0, 10, -10));
        Renderer.setColor(Color.WHITE);
        lineOffset = -scroll;
        if(currentPage>0 && currentPage!=3)
            text("DizzyEngine Performance Overlay - Page "+currentPage+"/"+numPages);
        switch(currentPage){
            case 3 -> drawCompositing();
            case 1 -> {
                text("=== Performance Tracker: Counters ===");
                drawPerfTrackerGroup("GLOBAL", PerformanceTracker.rootGroup, 0);
            }
            case 2 -> {
                text("=== World Debug Overlay ===");//
                text("- ("+subpage+"/"+numSubpages2+") -");
                
                var flatWorldLayer = DizzyEngine.getLayer(FlatWorldLayer.class);
                if(flatWorldLayer==null){
                    text("FlatWorldLayer not found");
                    break;
                }
                
                Function<WorldObject, String> func = null;
                switch(subpage){
                    case 1 -> {
                        text("=== Dynamic Object Positions ===");
                        func = (object) -> object.isStatic()?null:object.getClass().getName()+"\n"+object.getPosition().toString();
                    }
                    case 2 -> {
                        text("=== Object Batches ===");
                        func = (object) -> {
                            var batch = flatWorldLayer.batcher.getLastBatch(object);
                            return batch==null?null:batch.debugIndex;
                        };
                    }
                }
                var projection = flatWorldLayer.createProjectionMatrix();
                var view = flatWorldLayer.createViewMatrix();
                view = Renderer.applyViewMatrixPreProcessors(view);
                var viewProjection = projection.mul(view);
                var objects = flatWorldLayer.getObjects();
                for(int i = 0; i<objects.size(); i++){
                    var object = objects.get(i);
                    String text = func.apply(object);
                    if(text!=null){
                        Vector3f coords = new Vector3f();
                        viewProjection.project(object.getPosition(), new int[]{0, DizzyEngine.screenSize.y-1, DizzyEngine.screenSize.x, -DizzyEngine.screenSize.y}, coords);
                        String[] lines = text.split("\n");
                        for(int line = 0; line<lines.length; line++){
                            Renderer.drawText(coords.x, coords.y+lineHeight*line, lines[line], lineHeight);
                        }
                    }
                }
            }
        }
    }
    private void drawCompositing(){
        var stats=CompositeManager.getFrameStats();
        if(showCompositeFaces){
            for(var face:CompositeManager.getDebugFaces()){
                var corners=face.corners();
                boolean cached=face.cachedDraws()>0,direct=face.directLayers()>0;
                if(cached && direct)Renderer.setColor(1,.8f,.15f,.85f);
                else if(cached)Renderer.setColor(.15f,1,.35f,.85f);
                else Renderer.setColor(1,.3f,.2f,.85f);
                for(int i=0;i<4;i++){
                    var a=corners.get(i);var b=corners.get((i+1)%4);
                    float dx=b.x()-a.x(),dy=b.y()-a.y();
                    Renderer.pushModel(new Matrix4f().translate(a.x(),a.y(),0).rotateZ((float)Math.atan2(dy,dx)));
                    Renderer.fillRect(0,-.75f,(float)Math.hypot(dx,dy),.75f);
                    Renderer.popModel();
                }
            }

        }
        var instances=InstanceDiagnostics.getStats();
        var timings=CompositeManager.getBakeTimings();
        Renderer.setColor(0,0,0,.88f);Renderer.fillRect(0,0,900,lineHeight*16);
        Renderer.setColor(Color.WHITE);
        text("DizzyEngine Performance Overlay - Page 3/"+numPages+" - Rendering optimizations");
        text("VRAM: "+mib(CompositeManager.getUsedVramBytes())+" / "+mib(CompositeManager.getVramLimitBytes())+" MiB; resident textures: "+CompositeManager.getResidentTextureCount());
        text("This frame: "+stats.faces()+" faces; cached color draws: "+stats.cachedDraws()+"; direct layers: "+stats.directLayers());
        text("Color draws avoided by cache: "+stats.savedDraws());
        text("Depth-only draws: "+stats.depthDraws()+"; total scene draws: "+stats.sceneDraws());
        text("Bakes this frame: "+stats.bakes()+"; bake draws: "+stats.bakeLayers()+"; lifetime bakes: "+CompositeManager.getBakeCount());
        text(String.format(Locale.ROOT,"Bake CPU: %.2f ms; scene savings est: %.2f; net: %.2f / %.2f ms allowance",timings.cpuMillis(),timings.estimatedCpuSavedMillis(),timings.cpuMillis()-timings.estimatedCpuSavedMillis(),timings.budgetMillis()));
        text(timings.gpuTimers()?String.format(Locale.ROOT,"GPU bake last: %.2f ms; net estimate: %.2f ms; pending: %d; deferred: %d",timings.lastGpuMillis(),timings.estimatedGpuMillis()-timings.estimatedGpuSavedMillis(),timings.pending(),timings.deferred()):"GPU timings unavailable; CPU submission timing + VRAM budget used");
        text("Instanced draws: "+instances.draws()+" (static "+instances.staticDraws()+", dynamic "+instances.dynamicDraws()+"); instances: "+instances.instances()+"; draws avoided: "+instances.savedDraws());
        text("Composite faces without cache: "+stats.uncompositedDraws()+" draws; with cache + bakes: "+(stats.sceneDraws()+stats.bakeLayers()));
        float saved=stats.uncompositedDraws()==0?0:100f*stats.netSavedDraws()/stats.uncompositedDraws();
        text(String.format(Locale.ROOT,"Net draws saved this frame: %d (%.1f%%)",stats.netSavedDraws(),saved));
        text("Draw savings measure submissions, not FPS. Instancing and cache totals are separate.");
        Renderer.setColor(.15f,1,.35f,1);text("Green: cached face");
        Renderer.setColor(1,.3f,.2f,1);text("Red: actual direct face (not instanced; may be only one layer)");
        Renderer.setColor(1,.8f,.15f,1);text("Amber: cached + direct layers");
        Renderer.setColor(Color.WHITE);text("Page Up/Down: scene markers "+(showCompositeFaces?"ON":"OFF")+" (bounds include occluded faces)");
    }
    private static String mib(long bytes){return String.format(Locale.ROOT,"%.2f",bytes/(1024.0*1024));}
    private float lineHeight = 20;
    private int lineOffset = 0;
    private int scroll = 0;
    private void text(String str){
        Renderer.drawText(0, lineHeight*lineOffset, str, lineHeight);
        lineOffset++;
    }
    private void drawPerfTrackerGroup(String name, PerformanceTrackerGroup group, int depth){
        String prefix = "";
        for(int i = 0; i<depth; i++)prefix += " | ";
        text(prefix+"-- "+name+" --");
        prefix += " | ";
        for(var counter : group.counters.entrySet().stream().sorted((e1, e2) -> e1.getValue()-e2.getValue()).toList()){
            text(prefix+counter.getKey()+": "+counter.getValue());
        }
        for(var subgroup : group.subgroups.entrySet().stream().sorted((e1, e2) -> e1.getKey().compareTo(e2.getKey())).toList()){
            drawPerfTrackerGroup(subgroup.getKey(), subgroup.getValue(), depth+1);
        }
    }
}
