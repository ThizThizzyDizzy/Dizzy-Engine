package com.thizthizzydizzy.dizzyengine.graphics.composite;
import static com.thizthizzydizzy.dizzyengine.platform.GL.*;
import com.thizthizzydizzy.dizzyengine.DizzyEngine;
import com.thizthizzydizzy.dizzyengine.graphics.Renderer;
import com.thizthizzydizzy.dizzyengine.graphics.Shader;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.LongSupplier;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import com.thizthizzydizzy.dizzyengine.debug.performance.PerformanceTracker;

/** Render-thread-owned, bounded RGBA8 cache. Budget covers retained color textures;
 * no depth attachments or mipmaps are allocated. Zero budget disables baking. */
public final class CompositeManager{
    private CompositeManager(){}
    private static long limit = 64L*1024*1024, used, bakeCount, frame;
    static long quietNanos = 500_000_000L;
    static LongSupplier clock = System::nanoTime;
    static long now(){return clock.getAsLong();}
    private static final LinkedHashSet<Run> resident = new LinkedHashSet<>();
    private static int vao, vbo, ebo;
    private static final BakeScheduler scheduler=new BakeScheduler();
    static LongSupplier timingClock=System::nanoTime;
    private record GpuSample(int start,int end,BakeScheduler.Work work,double reservation,int directDraws,CompositeFace face){}
    private static boolean sampledDirectThisFrame;
    private static final List<GpuSample> gpuSamples=new ArrayList<>();
    private static boolean gpuTimers;
    private static double pendingGpuEstimate;
    private static long lastGpuNanos;
    private static Shader shader;
    private static boolean hooked;
    private static int cachedDraws,directLayers,savedDraws,frameBakes,bakeLayers,faceCalls,depthDraws,baselineDraws;
    private static boolean debugCapture;
    private static final List<DebugFace> debugFaces=new ArrayList<>();
    /** Actual draws and avoided source-layer draws in the current engine frame. */
    public record FrameStats(int cachedDraws,int directLayers,int savedDraws,int bakes,int bakeLayers,int faces,int depthDraws,int baselineDraws){
        public int sceneDraws(){return cachedDraws+directLayers+depthDraws;}
        public int uncompositedDraws(){return baselineDraws;}
        public int netSavedDraws(){return baselineDraws-sceneDraws()-bakeLayers;}
    }
    public record DebugPoint(float x,float y){}
    public record DebugFace(List<DebugPoint> corners,int cachedDraws,int directLayers,int savedDraws){}
    public static FrameStats getFrameStats(){return new FrameStats(cachedDraws,directLayers,savedDraws,frameBakes,bakeLayers,faceCalls,depthDraws,baselineDraws);}
    public static int getResidentTextureCount(){return resident.size();}
    /** Capture projected face bounds only while the scene debug page is open. */
    public static void setDebugCaptureEnabled(boolean enabled){debugCapture=enabled;if(!enabled)debugFaces.clear();}
    public static List<DebugFace> getDebugFaces(){return List.copyOf(debugFaces);}
    public record BakeTimings(double budgetMillis,double cpuMillis,double estimatedGpuMillis,double lastGpuMillis,int pending,int deferred,boolean gpuTimers,double estimatedCpuSavedMillis,double estimatedGpuSavedMillis){}
    public static BakeTimings getBakeTimings(){return new BakeTimings(scheduler.budgetNanos/1e6,scheduler.cpuNanos/1e6,scheduler.gpuEstimateNanos/1e6,lastGpuNanos/1e6,gpuSamples.size(),scheduler.deferred,gpuTimers,scheduler.cpuSavedNanos/1e6,scheduler.gpuSavedNanos/1e6);}
    /** Target frame duration and allowed net bake investment after immediate scene savings. */
    public static void setBakeTargetFrameMillis(double millis){
        if(!Double.isFinite(millis)||millis<=0)throw new IllegalArgumentException("Invalid frame target");
        scheduler.targetFrameNanos=millis*1e6;
    }
    public static void setBakeTimeFraction(double fraction){
        if(!Double.isFinite(fraction)||fraction<0||fraction>1)throw new IllegalArgumentException("Invalid bake share");
        scheduler.fraction=fraction;
    }
    public static long getVramLimitBytes(){return limit;}
    public static long getUsedVramBytes(){return used;}
    public static long getBakeCount(){return bakeCount;}
    public static void setVramLimitBytes(long bytes){
        if(bytes<0)throw new IllegalArgumentException("Negative VRAM budget");
        limit=bytes;
        while(used>limit)release(resident.iterator().next());
    }
    public static void setQuietPeriodMillis(long millis){
        if(millis<0 || millis>Long.MAX_VALUE/1_000_000)throw new IllegalArgumentException("Invalid quiet period");
        quietNanos=millis*1_000_000;
    }
    /** Engine calls once per frame; hosts with their own loop may call this too. */
    public static void beginFrame(){
        frame++;scheduler.beginFrame(timingClock.getAsLong());
        collectGpuTimings();
        cachedDraws=directLayers=savedDraws=frameBakes=bakeLayers=faceCalls=depthDraws=baselineDraws=0;
        debugFaces.clear();sampledDirectThisFrame=false;
        com.thizthizzydizzy.dizzyengine.debug.performance.InstanceDiagnostics.beginFrame();
    }
    private static void collectGpuTimings(){
        for(var it=gpuSamples.iterator();it.hasNext();){
            var sample=it.next();
            if(glGetQueryObjecti(sample.end,GL_QUERY_RESULT_AVAILABLE)==0)continue;
            long elapsed=glGetQueryObjectui64(sample.end,GL_QUERY_RESULT)-glGetQueryObjectui64(sample.start,GL_QUERY_RESULT);
            if(elapsed>0){
                if(sample.directDraws>0){
                    scheduler.observedDirect(sample.directDraws,0,elapsed);
                    sample.face.directGpuPerDraw=(double)elapsed/sample.directDraws;
                }
                else{scheduler.completed(sample.work,elapsed);lastGpuNanos=elapsed;}
            }
            pendingGpuEstimate=Math.max(0,pendingGpuEstimate-sample.reservation);
            glDeleteQueries(sample.start);glDeleteQueries(sample.end);it.remove();
        }
    }
    private static BakeScheduler.Work work(Run run){
        double fragments=(double)run.width*run.height;
        int layers=0;
        for(var l:run.layers)if(visible(l)){
            layers++;
            fragments+=(double)run.width*run.height*(Math.min(1,l.right())-Math.max(0,l.left()))*(Math.min(1,l.bottom())-Math.max(0,l.top()));
        }
        return new BakeScheduler.Work((long)run.width*run.height,layers,fragments);
    }
    static final class Run{
        final List<CompositeLayer> layers;
        final int width,height;
        final long bytes;
        int texture;
        long retryAfterFrame;
        long lastUse;
        Run(List<CompositeLayer> layers,int width,int height){
            this.layers=layers;this.width=width;this.height=height;bytes=Math.multiplyExact(Math.multiplyExact((long)width,height),4L);
        }
    }
    static void release(Run run){
        if(run.texture!=0){glDeleteTextures(run.texture);run.texture=0;used-=run.bytes;resident.remove(run);}
    }
    /** Abandon GL names after context loss. CPU observations remain valid. */
    public static void abandonContext(){
        for(var run:resident)run.texture=0;
        resident.clear();used=0;vao=vbo=ebo=0;
        gpuSamples.clear();pendingGpuEstimate=0;lastGpuNanos=0;gpuTimers=false;scheduler.resetMeasurements();
        if(shader!=null)shader.abandonContext();
    }
    public static void clear(){
        for(var run:new ArrayList<>(resident))release(run);
    }
    public static void close(){
        clear();
        for(var sample:gpuSamples){glDeleteQueries(sample.start);glDeleteQueries(sample.end);}
        gpuSamples.clear();pendingGpuEstimate=0;scheduler.resetMeasurements();
        glDeleteVertexArrays(vao);glDeleteBuffers(vbo);glDeleteBuffers(ebo);
        vao=vbo=ebo=0;hooked=false;
        if(shader!=null){try{shader.close();}catch(Exception ex){throw new RuntimeException(ex);}shader=null;}
    }
    private static final String VERTEX = """
        #version 330 core
        layout(location=0) in vec2 pos;
        uniform mat4 mvp;
        uniform vec4 rect;
        uniform vec4 uv;
        out vec2 texCoord;
        void main(){
            gl_Position=mvp*vec4(mix(rect.xy,rect.zw,pos),0,1);
            texCoord=mix(uv.xy,uv.zw,pos);
        }
        """;
    private static final String FRAGMENT = """
        #version 330 core
        in vec2 texCoord;
        out vec4 frag;
        uniform sampler2D tex;
        uniform vec4 tint;
        uniform int solid;
        uniform int premultiplied;
        void main(){
            vec4 c=solid==1?vec4(1):texture(tex,texCoord);
            if(premultiplied==0)c.rgb*=c.a;
            c.rgb*=tint.rgb*tint.a;
            c.a*=tint.a;
            if(c.a<=0.0)discard;
            frag=c;
        }
        """;
    private static void init(){
        if(vao!=0)return;
        gpuTimers=supportsTimestampQueries();
        if(!hooked){DizzyEngine.addShutdownHook((AutoCloseable)CompositeManager::close);hooked=true;}
        // Explicit definition suppresses the unused instanced shader variant.
        if(shader==null)shader=new Shader(VERTEX,FRAGMENT,"COMPOSITE");
        else shader.restoreContext(VERTEX,FRAGMENT);
        vao=glGenVertexArrays();vbo=glGenBuffers();ebo=glGenBuffers();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,vbo);
        glBufferData(GL_ARRAY_BUFFER,new float[]{0,0, 0,1, 1,0, 1,1},GL_STATIC_DRAW);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,ebo);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER,new int[]{1,0,2,3,1,2},GL_STATIC_DRAW);
        glEnableVertexAttribArray(0);glVertexAttribPointer(0,2,GL_FLOAT,false,8,0);
    }
    static void render(List<Run> runs,Matrix4f model,boolean composite,float r,float g,float b,float a,CompositeFace face){
        if(runs.isEmpty())return;
        if(!Float.isFinite(r)||!Float.isFinite(g)||!Float.isFinite(b)||!Float.isFinite(a)||a<0||a>1)
            throw new IllegalArgumentException("Invalid face tint");
        State state=new State();
        try{
            init();shader.use();shader.setUniform1i("tex",0);
            glActiveTexture(GL_TEXTURE0);glBindVertexArray(vao);
            glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
            glDisable(GL_CULL_FACE);
            glDepthFunc(GL_LEQUAL); // LEQUAL: ordered decals occupy the same plane.
            Matrix4f mvp=Renderer.getProjectionMatrix().mul(Renderer.getViewMatrix()).mul(model);
            var draws=new ArrayList<SceneDraw>();
            int faceCached=0,faceDirect=0,faceSaved=0,sourceLayers=0;
            faceCalls++;
            for(var run:runs){
                int visible=(int)run.layers.stream().filter(CompositeManager::visible).count();
                if(visible==0)continue;
                sourceLayers+=visible;
                if(run.texture!=0){resident.remove(run);resident.add(run);run.lastUse=frame;}
                int avoided=(visible-1)*(state.depth && state.depthMask?2:1);
                double cpuSaving=face.directCpuPerDraw>0?face.directCpuPerDraw*avoided:scheduler.cpuSaving(avoided);
                double gpuSaving=face.directGpuPerDraw>0?face.directGpuPerDraw*avoided:scheduler.gpuSaving(avoided);
                if(composite && a==1 && visible>1 && run.texture==0 && admit(run,cpuSaving,gpuSaving))bake(run,state,cpuSaving,gpuSaving);
                if(composite && a==1 && run.texture!=0){
                    faceCached++;cachedDraws++;
                    faceSaved+=visible-1;savedDraws+=visible-1;
                    PerformanceTracker.incrementCounter("Composite cached draws");
                    PerformanceTracker.addCounter("Composite color draws avoided",visible-1);
                    draws.add(new SceneDraw(run,null));
                }else for(var layer:run.layers){
                    if(!visible(layer))continue;
                    faceDirect++;directLayers++;
                    PerformanceTracker.incrementCounter("Composite direct layers");
                    draws.add(new SceneDraw(run,layer));
                }
            }
            shader.setUniformMatrix4fv("mvp",mvp);
            boolean separateDepth=state.depth && state.depthMask && draws.size()>1;
            // Color layers test only against earlier surfaces. No layer of this
            // face writes depth until all its color has been drawn, avoiding
            // interpolation disagreements between coplanar sub-rectangles.
            glDepthMask(!separateDepth && state.depthMask);
            // Sample an actual uncached face, including its depth replay. At most
            // one asynchronous GPU sample/frame; never wait for a query result.
            boolean measureDirect=faceCached==0 && faceDirect>1;
            int sceneStart=0,sceneEnd=0;
            long directStart;
            if(measureDirect && gpuTimers && !sampledDirectThisFrame && (face.directGpuPerDraw==0 || frame%16==0)){
                sampledDirectThisFrame=true;sceneStart=glGenQueries();sceneEnd=glGenQueries();glQueryCounter(sceneStart,GL_TIMESTAMP);
            }
            directStart=measureDirect?timingClock.getAsLong():0;
            for(var draw:draws)drawScene(draw,r,g,b,a);
            if(separateDepth){
                // Replay alpha coverage without color, including every floor/
                // tile, so later objects are occluded by the entire face.
                glColorMask(false,false,false,false);glDepthMask(true);
                for(var draw:draws){
                    drawScene(draw,r,g,b,a);depthDraws++;
                    PerformanceTracker.incrementCounter("Composite depth-only draws");
                }
            }
            if(measureDirect){
                int count=draws.size()*(separateDepth?2:1);
                long elapsed=Math.max(1,timingClock.getAsLong()-directStart);
                scheduler.observedDirect(count,elapsed,0);face.directCpuPerDraw=(double)elapsed/count;
                if(sceneStart!=0){glQueryCounter(sceneEnd,GL_TIMESTAMP);gpuSamples.add(new GpuSample(sceneStart,sceneEnd,null,0,count,face));}
            }
            baselineDraws+=sourceLayers*(state.depth && state.depthMask && sourceLayers>1?2:1);
            if(debugCapture)captureFace(mvp,state.viewport,faceCached,faceDirect,faceSaved);
        }finally{state.restore();}
    }
    private record SceneDraw(Run run,CompositeLayer layer){}
    private static boolean visible(CompositeLayer layer){
        return Math.max(0,layer.left())<Math.min(1,layer.right()) && Math.max(0,layer.top())<Math.min(1,layer.bottom());
    }
    private static void drawScene(SceneDraw draw,float r,float g,float b,float a){
        if(draw.layer==null)draw(draw.run.texture,0,0,1,1,0,1,1,0,r,g,b,a,true);
        else drawLayer(draw.layer,r,g,b,a);
    }
    private static void captureFace(Matrix4f mvp,int[] viewport,int cached,int direct,int saved){
        var corners=new ArrayList<DebugPoint>(4);
        for(float[] xy:new float[][]{{0,0},{1,0},{1,1},{0,1}}){
            var p=mvp.transform(new Vector4f(xy[0],xy[1],0,1));
            if(p.w<=0 || !Float.isFinite(p.w))return;
            p.div(p.w);
            if(p.z < -1 || p.z > 1)return;
            corners.add(new DebugPoint(viewport[0]+(p.x+1)*viewport[2]/2f,
                DizzyEngine.screenSize.y-(viewport[1]+(p.y+1)*viewport[3]/2f)));
        }
        debugFaces.add(new DebugFace(List.copyOf(corners),cached,direct,saved));
    }
    private static boolean admit(Run run,double cpuSaving,double gpuSaving){
        if(frame<run.retryAfterFrame || run.bytes>limit)return false;
        if(!scheduler.admit(work(run),gpuTimers,gpuSamples.size(),pendingGpuEstimate,cpuSaving,gpuSaving))return false;
        if(run.width>glGetInteger(GL_MAX_TEXTURE_SIZE)||run.height>glGetInteger(GL_MAX_TEXTURE_SIZE))return false; // MAX_TEXTURE_SIZE
        // Never evict a recently visible face just to admit another: prevents
        // cyclic rebakes when the visible set exceeds the budget.
        while(used+run.bytes>limit){
            var oldest=resident.iterator().next();
            if(frame-oldest.lastUse<120)return false;
            release(oldest);
        }
        return true;
    }
    private static void bake(Run run,State state,double cpuSaving,double gpuSaving){
        int fbo=0,texture=0;
        long cpuStart=timingClock.getAsLong();
        var work=work(run);
        int queryStart=0,queryEnd=0;
        if(gpuTimers){queryStart=glGenQueries();queryEnd=glGenQueries();glQueryCounter(queryStart,GL_TIMESTAMP);}
        try{
            texture=glGenTextures();glBindTexture(GL_TEXTURE_2D,texture);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,run.width,run.height,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            fbo=glGenFramebuffers();glBindFramebuffer(GL_FRAMEBUFFER,fbo);
            glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,0);
            if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE){run.retryAfterFrame=frame+300;return;}
            glViewport(0,0,run.width,run.height);
            glDisable(GL_DEPTH_TEST);glDisable(GL_STENCIL_TEST);glDisable(GL_SCISSOR_TEST);
            glColorMask(true,true,true,true);
            glClearColor(0,0,0,0);glClear(GL_COLOR_BUFFER_BIT);
            shader.setUniformMatrix4fv("mvp",new Matrix4f().setOrtho(0,1,1,0,-1,1));
            for(var layer:run.layers)drawLayer(layer,1,1,1,1);
            run.texture=texture;texture=0;run.lastUse=frame;
            resident.add(run);used+=run.bytes;bakeCount++;frameBakes++;
            bakeLayers+=(int)run.layers.stream().filter(CompositeManager::visible).count();
            PerformanceTracker.incrementCounter("Composite bakes");
            PerformanceTracker.addCounter("Composite bake layers",(int)run.layers.stream().filter(CompositeManager::visible).count());
        }finally{
            if(texture!=0)glDeleteTextures(texture);
            if(fbo!=0)glDeleteFramebuffers(fbo);
            glBindFramebuffer(GL_FRAMEBUFFER,state.framebuffer);
            glViewport(state.viewport[0],state.viewport[1],state.viewport[2],state.viewport[3]);
            glClearColor(state.clearColor[0],state.clearColor[1],state.clearColor[2],state.clearColor[3]);
            glColorMask(state.colorMask[0]!=0,state.colorMask[1]!=0,state.colorMask[2]!=0,state.colorMask[3]!=0);
            state.enable(GL_DEPTH_TEST,state.depth);state.enable(GL_STENCIL_TEST,state.stencil);state.enable(GL_SCISSOR_TEST,state.scissor);
            if(queryStart!=0){
                glQueryCounter(queryEnd,GL_TIMESTAMP);
                double reservation=scheduler.gpuEstimate(work);
                gpuSamples.add(new GpuSample(queryStart,queryEnd,work,reservation,0,null));pendingGpuEstimate+=reservation;
            }
            scheduler.submitted(work,Math.max(1,timingClock.getAsLong()-cpuStart),cpuSaving,gpuSaving);
        }
    }
    private static void drawLayer(CompositeLayer l,float r,float g,float b,float a){
        float left=Math.max(0,l.left()),top=Math.max(0,l.top()),right=Math.min(1,l.right()),bottom=Math.min(1,l.bottom());
        if(left>=right||top>=bottom)return;
        float u1=l.u1()+(l.u2()-l.u1())*(left-l.left())/(l.right()-l.left());
        float u2=l.u1()+(l.u2()-l.u1())*(right-l.left())/(l.right()-l.left());
        float v1=l.v1()+(l.v2()-l.v1())*(top-l.top())/(l.bottom()-l.top());
        float v2=l.v1()+(l.v2()-l.v1())*(bottom-l.top())/(l.bottom()-l.top());
        draw(l.texture(),left,top,right,bottom,u1,1-v1,u2,1-v2,l.red()*r,l.green()*g,l.blue()*b,l.alpha()*a,false);
    }
    private static void draw(int texture,float l,float t,float r,float b,float u1,float v1,float u2,float v2,float red,float green,float blue,float alpha,boolean premult){
        glBindTexture(GL_TEXTURE_2D,texture);
        shader.setUniform4f("rect",l,t,r,b);shader.setUniform4f("uv",u1,v1,u2,v2);
        shader.setUniform4f("tint",red,green,blue,alpha);
        shader.setUniform1i("solid",texture==0?1:0);shader.setUniform1i("premultiplied",premult?1:0);
        glDrawElements(GL_TRIANGLES,6,GL_UNSIGNED_INT,0);
        PerformanceTracker.incrementCounter("glDrawElements");
    }
    /** Raw bindings are restored so Renderer caches continue to describe reality. */
    private static final class State{
        final int framebuffer=glGetInteger(GL_FRAMEBUFFER_BINDING),readFramebuffer=glGetInteger(GL_READ_FRAMEBUFFER_BINDING),program=glGetInteger(GL_CURRENT_PROGRAM),array=glGetInteger(GL_VERTEX_ARRAY_BINDING),buffer=glGetInteger(GL_ARRAY_BUFFER_BINDING);
        final int active=glGetInteger(GL_ACTIVE_TEXTURE),texture;
        final int srcRGB=glGetInteger(GL_BLEND_SRC_RGB),dstRGB=glGetInteger(GL_BLEND_DST_RGB),srcAlpha=glGetInteger(GL_BLEND_SRC_ALPHA),dstAlpha=glGetInteger(GL_BLEND_DST_ALPHA),depthFunc=glGetInteger(GL_DEPTH_FUNC);
        final boolean blend=glIsEnabled(GL_BLEND),cull=glIsEnabled(GL_CULL_FACE),depth=glIsEnabled(GL_DEPTH_TEST),stencil=glIsEnabled(GL_STENCIL_TEST),scissor=glIsEnabled(GL_SCISSOR_TEST);
        final boolean depthMask=glGetInteger(GL_DEPTH_WRITEMASK)!=0;
        final int[] viewport=new int[4],colorMask=new int[4];
        final float[] clearColor=new float[4];
        State(){glGetIntegerv(GL_VIEWPORT,viewport);glGetIntegerv(GL_COLOR_WRITEMASK,colorMask);glGetFloatv(GL_COLOR_CLEAR_VALUE,clearColor);glActiveTexture(GL_TEXTURE0);texture=glGetInteger(GL_TEXTURE_BINDING_2D);}
        void enable(int cap,boolean enabled){if(enabled)glEnable(cap);else glDisable(cap);}
        void restore(){
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,framebuffer);glBindFramebuffer(GL_READ_FRAMEBUFFER,readFramebuffer);glViewport(viewport[0],viewport[1],viewport[2],viewport[3]);
            glUseProgram(program);glBindVertexArray(array);glBindBuffer(GL_ARRAY_BUFFER,buffer);
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture);glActiveTexture(active);
            glBlendFuncSeparate(srcRGB,dstRGB,srcAlpha,dstAlpha);glDepthFunc(depthFunc);
            glDepthMask(depthMask);
            glColorMask(colorMask[0]!=0,colorMask[1]!=0,colorMask[2]!=0,colorMask[3]!=0);
            enable(GL_BLEND,blend);enable(GL_CULL_FACE,cull);enable(GL_DEPTH_TEST,depth);enable(GL_STENCIL_TEST,stencil);enable(GL_SCISSOR_TEST,scissor);
        }
    }
}
