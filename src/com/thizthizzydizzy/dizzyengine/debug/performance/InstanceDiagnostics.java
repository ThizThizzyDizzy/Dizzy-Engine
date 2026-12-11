package com.thizthizzydizzy.dizzyengine.debug.performance;
import com.thizthizzydizzy.dizzyengine.graphics.batch.BatchType;
import com.thizthizzydizzy.dizzyengine.world.object.WorldObject;
import java.util.List;
/** Aggregate counters for actual instanced draw submissions, with no per-object work. */
public final class InstanceDiagnostics{
    private InstanceDiagnostics(){}
    private static int draws,instances,staticDraws,dynamicDraws;
    public record Stats(int draws,int instances,int staticDraws,int dynamicDraws){
        public int savedDraws(){return instances-draws;}
    }
    public static Stats getStats(){return new Stats(draws,instances,staticDraws,dynamicDraws);}
    public static void beginFrame(){draws=instances=staticDraws=dynamicDraws=0;}
    public static void record(BatchType type,List<WorldObject> objects){
        draws++;instances+=objects.size();
        if(type==BatchType.STATIC_INSTANCED)staticDraws++;else dynamicDraws++;
        PerformanceTracker.incrementCounter("Instanced draw calls");
        PerformanceTracker.addCounter("Rendered instances",objects.size());
        PerformanceTracker.addCounter("Instancing draws avoided",objects.size()-1);
    }
}
