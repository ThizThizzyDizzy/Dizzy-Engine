package com.thizthizzydizzy.dizzyengine.graphics.composite;
import java.util.*;
import org.joml.Matrix4f;
/** Retained single XY face. All methods run on the render thread with a current
 * GL context. Close when the owning object is removed. */
public final class CompositeFace implements AutoCloseable{
    final int width, height;
    private List<CompositeLayer> layers = List.of();
    private final Map<Object, Observation> observations = new HashMap<>();
    final List<CompositeManager.Run> runs = new ArrayList<>();
    private boolean closed;
    double directCpuPerDraw,directGpuPerDraw;
    public CompositeFace(int widthPixels, int heightPixels){
        if(widthPixels<=0 || heightPixels<=0)throw new IllegalArgumentException("Invalid face size");
        width = widthPixels;
        height = heightPixels;
    }
    public void setLayers(List<CompositeLayer> layers){
        requireOpen();
        var copy = List.copyOf(layers);
        var keys = new HashSet<Object>();
        for(var layer : copy)if(!keys.add(layer.key()))throw new IllegalArgumentException("Duplicate layer key");
        long now = CompositeManager.now();
        for(var layer : copy){
            var old = observations.get(layer.key());
            if(old==null || !old.layer.equals(layer))observations.put(layer.key(), new Observation(layer, now));
        }
        observations.keySet().retainAll(keys);
        this.layers = copy;
    }
    /** Uses Renderer view/projection. Model maps unit XY (y down) into the world. */
    public void render(Matrix4f model){ render(model, true, 1, 1, 1, 1); }
    public void renderDirect(Matrix4f model){ render(model, false, 1, 1, 1, 1); }
    public void render(Matrix4f model, float r, float g, float b, float a){render(model, true, r,g,b,a);}
    public void renderDirect(Matrix4f model, float r, float g, float b, float a){render(model, false, r,g,b,a);}
    private void render(Matrix4f model, boolean composite, float r, float g, float b, float a){
        requireOpen();
        long now = CompositeManager.now();
        List<List<CompositeLayer>> groups = new ArrayList<>();
        List<CompositeLayer> stable = new ArrayList<>();
        for(var layer : layers){
            boolean eligible = !layer.dynamic() && now-observations.get(layer.key()).changed>=CompositeManager.quietNanos;
            if(eligible)stable.add(layer);
            else{
                if(!stable.isEmpty()){ groups.add(List.copyOf(stable)); stable.clear(); }
                groups.add(List.of(layer));
            }
        }
        if(!stable.isEmpty())groups.add(List.copyOf(stable));
        // Keep only identical contiguous runs; painter order must never change.
        var remaining = new ArrayList<>(runs);
        runs.clear();
        for(var group : groups){
            CompositeManager.Run match = null;
            for(var run : remaining)if(run.layers.equals(group)){match=run;break;}
            if(match!=null)remaining.remove(match);
            else match = new CompositeManager.Run(group, width, height);
            runs.add(match);
        }
        for(var run : remaining)CompositeManager.release(run);
        CompositeManager.render(runs, model, composite, r,g,b,a,this);
    }
    private void requireOpen(){ if(closed)throw new IllegalStateException("Face is closed"); }
    @Override public void close(){
        for(var run : runs)CompositeManager.release(run);
        runs.clear(); observations.clear(); layers = List.of(); closed = true;
    }
    private record Observation(CompositeLayer layer, long changed){}
}
