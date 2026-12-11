package com.thizthizzydizzy.dizzyengine.graphics.composite;
/** Deterministic cost/payback tests; real frame-time evidence lives in the game benchmark. */
public class BakeSchedulerTest{
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    static final BakeScheduler.Work WORK=new BakeScheduler.Work(4096,10,8192);
    static BakeScheduler scheduler(long cpu,long gpu){
        var s=new BakeScheduler();s.targetFrameNanos=10_000_000;s.fraction=.5;
        s.submitted(WORK,cpu,0,0);s.completed(WORK,gpu);s.beginFrame(0);return s;
    }
    static int fill(BakeScheduler s,long cost,double cpuSaving,double gpuSaving){
        int n=0;
        while(s.admit(WORK,true,0,0,cpuSaving,gpuSaving)){
            s.submitted(WORK,cost,cpuSaving,gpuSaving);if(++n>1000)throw new AssertionError("Unbounded admission");
        }
        return n;
    }
    public static void main(String[] args){
        int cheap=fill(scheduler(100_000,100_000),100_000,0,0);
        int costly=fill(scheduler(2_000_000,2_000_000),2_000_000,0,0);
        check(cheap==50 && costly==2,"No-savings admission must respect investment allowance");
        int profitable=fill(scheduler(2_000_000,2_000_000),2_000_000,4_000_000,4_000_000);
        check(profitable==5,"Immediate savings should fund more bakes, bounded by gross frame ceiling");
        int cpuOnlySavings=fill(scheduler(2_000_000,2_000_000),2_000_000,4_000_000,0);
        check(cpuOnlySavings==2,"CPU savings must not conceal GPU cost");
        var pressured=scheduler(100_000,100_000);double allowance=pressured.budgetNanos;
        pressured.beginFrame(100_000_000);
        check(pressured.budgetNanos==allowance,"Slow uncached frames must not starve cache warmup");
        var pending=scheduler(100_000,1_000_000);
        check(!pending.admit(WORK,true,10,10_000_000,0,0),"GPU backlog must be bounded");
        var probe=new BakeScheduler();probe.beginFrame(0);
        check(probe.admit(WORK,true,0,0,0,0),"Unknown cost must make progress");
        probe.submitted(WORK,100_000,0,0);
        check(probe.admit(WORK,true,1,100_000,0,0),"Do not serialize every unknown GPU result");
        var huge=scheduler(20_000_000,20_000_000);
        check(huge.admit(WORK,true,0,0,0,0),"One indivisible oversized bake must make progress");
        huge.submitted(WORK,20_000_000,0,0);
        check(!huge.admit(WORK,true,0,0,0,0),"Oversized bake must not trigger a burst");
        pressured.fraction=0;pressured.beginFrame(110_000_000);
        check(!pressured.admit(WORK,false,0,0,1e9,1e9),"Zero share must pause even profitable work");
        var fallback=scheduler(100_000,0);
        check(fallback.admit(WORK,false,0,0,0,0),"CPU-only backend cannot bake");
        System.out.println("BakeSchedulerTest passed: bounded CPU/GPU savings credit, no pressure starvation, async probes, backlog, zero share");
    }
}
