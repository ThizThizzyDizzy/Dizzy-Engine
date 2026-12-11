import com.thizthizzydizzy.dizzyengine.graphics.Material;
import com.thizthizzydizzy.dizzyengine.graphics.batch.*;
import com.thizthizzydizzy.dizzyengine.graphics.composite.CompositeRenderable;
import com.thizthizzydizzy.dizzyengine.graphics.mesh.Mesh;
import com.thizthizzydizzy.dizzyengine.world.object.WorldObject;
import java.util.List;
/** Batch classification and membership across decoration/repair transitions. No GL needed. */
public class CompositeBatchTransitionTest{
    static class ObjectInstance extends WorldObject implements Instanceable,CompositeRenderable{
        boolean composite;
        ObjectInstance(){setStatic(true);setMaterial(new Material(null,0));}
        public boolean usesComposite(){return composite;}
        public Mesh getMesh(){return new Mesh();}
        public boolean canInstance(WorldObject other){return other instanceof ObjectInstance;}
        void decorate(boolean value){composite=value;markDirty();}
    }
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void membership(List<Batch> batches,WorldObject object,BatchType expected){
        int count=0;
        for(var batch:batches)if(batch.objects.contains(object)){count++;check(batch.type==expected,"Wrong batch type: "+batch.type);}
        check(count==1,"Missing or duplicate object: "+count);
    }
    public static void main(String[] args) throws Exception{
        check(new CompositeRenderable(){}.usesComposite(),"Default behavior changed");
        var a=new ObjectInstance();var b=new ObjectInstance();
        try(var batcher=new Batcher()){
            var initial=batcher.batch(List.of(a,b));check(initial.size()==1 && initial.getFirst().objects.size()==2,"Undecorated objects failed to instance");
            a.decorate(true);
            var damaged=batcher.batch(List.of(a,b));
            membership(damaged,a,BatchType.INDIVIDUAL);membership(damaged,b,BatchType.STATIC_INSTANCED);
            check(damaged.stream().noneMatch(batch->batch==initial.getFirst()),"Stale static batch retained decorated object");
            a.decorate(false);
            var repaired=batcher.batch(List.of(a,b));membership(repaired,a,BatchType.STATIC_INSTANCED);membership(repaired,b,BatchType.STATIC_INSTANCED);
            check(repaired.size()==1 && repaired.getFirst().objects.size()==2,"Repaired object failed to rejoin static batch");
            var c=new ObjectInstance();var added=batcher.batch(List.of(a,b,c));
            check(added.size()==1 && added.getFirst().objects.size()==3,"New compatible static object was skipped");
            a.setStatic(false);a.decorate(true);
            var dynamicDecorated=batcher.batch(List.of(a,b,c));membership(dynamicDecorated,a,BatchType.INDIVIDUAL);
            a.decorate(false);var dynamic=batcher.batch(List.of(a,b,c));membership(dynamic,a,BatchType.DYNAMIC_INSTANCED);
        }
        System.out.println("CompositeBatchTransitionTest passed (instance -> composite -> instance; static membership and new arrivals)");
    }
}
