package com.thizthizzydizzy.dizzyengine.graphics.composite;
import java.util.Objects;
/** Immutable straight-alpha decal in normalized, top-left-origin face coordinates.
 * Use a stable, unique key per face. Mark known animations dynamic; other changes
 * are detected automatically. Texture 0 draws a solid color. UVs use logical
 * image coordinates (v=0 at the top), matching ResourceManager image loading. */
public record CompositeLayer(Object key, int texture, float left, float top,
        float right, float bottom, float red, float green, float blue, float alpha,
        boolean dynamic, float u1, float v1, float u2, float v2){
    public CompositeLayer{
        Objects.requireNonNull(key, "key");
        for(float f : new float[]{left, top, right, bottom, red, green, blue, alpha, u1, v1, u2, v2})
            if(!Float.isFinite(f))throw new IllegalArgumentException("Non-finite layer value");
        if(right<=left || bottom<=top)throw new IllegalArgumentException("Empty layer");
        if(alpha<0 || alpha>1)throw new IllegalArgumentException("Alpha outside 0..1");
    }
    public CompositeLayer(Object key, int texture, float left, float top, float right, float bottom, float red, float green, float blue, float alpha, boolean dynamic){
        this(key, texture, left, top, right, bottom, red, green, blue, alpha, dynamic, 0, 0, 1, 1);
    }
    public CompositeLayer(Object key, int texture, float left, float top, float right, float bottom){
        this(key, texture, left, top, right, bottom, 1, 1, 1, 1, false);
    }
}
