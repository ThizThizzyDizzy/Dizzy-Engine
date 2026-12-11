package com.thizthizzydizzy.dizzyengine.graphics.composite;
/** Objects with composite faces may opt into ordinary instancing when undecorated. */
public interface CompositeRenderable{
    /** Return true when render() must draw composite faces. Mark the owning
     * WorldObject dirty when this result changes so static batches are rebuilt. */
    default boolean usesComposite(){return true;}
}
