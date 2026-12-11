package com.thizthizzydizzy.dizzyengine.graphics.composite;
/** Admission minimizes bake plus scene cost, crediting immediate rendering savings.
 * CPU and GPU estimates are kept separate: savings on one cannot fund the other. */
final class BakeScheduler{
    record Work(long texels,int layers,double fragments){}
    double targetFrameNanos=1e9/60, fraction=.2;
    private double cpuPerUnit,gpuPerUnit;
    private double directCpuPerDraw,directGpuPerDraw;
    double budgetNanos=targetFrameNanos*fraction,cpuNanos,gpuEstimateNanos;
    double cpuSavedNanos,gpuSavedNanos;
    int attempts,deferred;
    void beginFrame(long now){
        // Direct rendering pressure is precisely when caching is valuable.
        // Never shrink the investment allowance because uncached frames are slow.
        budgetNanos=targetFrameNanos*fraction;
        cpuNanos=gpuEstimateNanos=cpuSavedNanos=gpuSavedNanos=0;attempts=deferred=0;
    }
    private double cpuUnits(Work work){return 8+work.layers+work.texels/16384.0;}
    private double gpuUnits(Work work){return 8+work.layers+work.fragments/1024.0;}
    double cpuEstimate(Work work){
        return cpuPerUnit==0?Math.max(1,directCpuPerDraw*work.layers):cpuPerUnit*cpuUnits(work);
    }
    double gpuEstimate(Work work){
        return gpuPerUnit==0?Math.max(cpuEstimate(work),directGpuPerDraw*work.layers):gpuPerUnit*gpuUnits(work);
    }
    double cpuSaving(int draws){return directCpuPerDraw*draws;}
    double gpuSaving(int draws){return directGpuPerDraw*draws;}
    boolean admit(Work work,boolean gpuSupported,int pending,double pendingEstimate,double cpuSaving,double gpuSaving){
        double cpu=cpuEstimate(work),gpu=gpuEstimate(work);
        boolean allowed=budgetNanos>0;
        // Credit only the scene work removed in THIS frame. Future stability is
        // uncertain, so it cannot justify an unbounded speculative bake burst.
        if(attempts>0){
            if(cpuNanos+cpu-cpuSavedNanos-cpuSaving>budgetNanos)allowed=false;
            if(gpuSupported && gpuEstimateNanos+gpu-gpuSavedNanos-gpuSaving>budgetNanos)allowed=false;
            // Savings justify more work, but do not permit an unbounded frame spike.
            double ceiling=targetFrameNanos;
            if(cpuNanos+cpu>ceiling || (gpuSupported && gpuEstimateNanos+gpu>ceiling))allowed=false;
        }
        if(gpuSupported && pending>0 && pendingEstimate+gpu>targetFrameNanos)allowed=false;
        if(!allowed)deferred++;
        return allowed;
    }
    void submitted(Work work,long elapsedCpu,double cpuSaving,double gpuSaving){
        attempts++;cpuNanos+=elapsedCpu;gpuEstimateNanos+=gpuEstimate(work);
        cpuSavedNanos+=cpuSaving;gpuSavedNanos+=gpuSaving;
        cpuPerUnit=average(cpuPerUnit,elapsedCpu/cpuUnits(work));
    }
    void completed(Work work,long elapsedGpu){
        gpuPerUnit=average(gpuPerUnit,elapsedGpu/gpuUnits(work));
    }
    void observedDirect(int draws,long cpu,long gpu){
        if(draws<=0)return;
        if(cpu>0)directCpuPerDraw=average(directCpuPerDraw,(double)cpu/draws);
        if(gpu>0)directGpuPerDraw=average(directGpuPerDraw,(double)gpu/draws);
    }
    private double average(double old,double sample){return old==0?sample:old*.75+sample*.25;}
    void resetMeasurements(){
        cpuPerUnit=gpuPerUnit=directCpuPerDraw=directGpuPerDraw=0;
        cpuNanos=gpuEstimateNanos=cpuSavedNanos=gpuSavedNanos=0;attempts=deferred=0;
    }
}
