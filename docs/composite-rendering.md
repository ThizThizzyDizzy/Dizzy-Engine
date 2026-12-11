# Composite faces

`CompositeFace` draws a single rectangular face and flattens stable, adjacent
layers into RGBA8 textures at runtime. It supports faces in any world plane:
pass a model matrix mapping unit XY coordinates (x right, y down) onto that face.
View and projection come from `Renderer`. Custom lighting/material shaders are
not baked; this API draws textured, tinted decals with standard alpha blending.

```java
// Retain for the lifetime of the object. Choose the desired texture resolution.
CompositeFace face = new CompositeFace(100, 500);

// Each render, submit current values. No explicit dirty flags are required.
face.setLayers(List.of(
    new CompositeLayer("building", buildingTexture, 0, 0, 1, 1),
    new CompositeLayer("window-1", windowTexture, .1f, .2f, .2f, .25f),
    new CompositeLayer("damage-1", damageTexture, .3f, .4f, .6f, .5f,
        0, 0, 0, damageOpacity, repairing)
));
face.render(model);
// Same drawing without retained composites, useful for comparison:
face.renderDirect(model);
// On removal:
face.close();
```

Implement `CompositeRenderable` on world objects that render these faces.
`usesComposite()` defaults to true, preserving individual `render()` calls even
for `Instanceable` objects. Override it to return false while an object has no
decorations, allowing ordinary static/dynamic instancing when its mesh/material
are compatible. Call `WorldObject.markDirty()` whenever eligibility changes so
static batch membership is rebuilt. This includes both decoration/damage being
added and repair/removal returning the object to instancing. Existing batches
are invalidated by former membership as well as current compatibility, so a
mode change cannot leave a stale instance or skip a newly repaired object.
The object controls face order; there is no mesh discovery, game-specific decal
logic, or automatic face generation.

Layer keys must be unique within a face and stable between submissions. The
engine observes changes in texture, geometry, UVs, tint, alpha and animation
status. A layer must remain unchanged for 500 ms before baking. Known animations
can set `dynamic=true` to exclude them immediately, including animations that
pause between steps. Static runs on either side of dynamic layers are cached
separately to preserve painter order. Single-layer runs draw directly because
caching would not save a draw. Moving the whole face does not invalidate it.

The optional trailing `u1,v1,u2,v2` layer arguments select a source rectangle.
These are logical image coordinates: `(0,0)` is the upper-left of an image loaded
by `ResourceManager`, `(1,1)` the lower-right. Layers are clipped to the face with
UVs adjusted accordingly. Source textures must remain valid while referenced;
mark externally animated texture contents dynamic or resubmit a new texture ID.

`render(model,r,g,b,a)` and `renderDirect(model,r,g,b,a)` tint the face at draw
time. Alpha other than 1 uses direct layers while retaining existing caches,
because fading each overlapping decal differs from fading a flattened image.
This avoids rebaking when toggling translucent building views. Premultiplied
alpha is used internally. Faces needing multiple scene draws use a color pass
with depth writes disabled followed by a depth-only alpha-coverage pass. Color
layers test against earlier scene geometry rather than each other's interpolated
depth; the depth replay covers every tile so later geometry remains occluded.
Single-draw faces need no extra pass. The caller's depth-write setting is
respected, including translucent faces. Shader,
texture, blend, depth, framebuffer and viewport state are restored afterward.

## Budget and lifecycle

All operations run on the render thread with a current GL context.
`CompositeManager.setVramLimitBytes(bytes)` adjusts the global cache allowance;
the default is 64 MiB. The allowance counts retained RGBA8 color texture storage
(width × height × 4 bytes), excluding driver bookkeeping and the shared shader
and quad buffers. The cache allocates no depth attachments or mipmaps.

Reducing the budget releases oldest textures immediately. A zero budget renders
everything directly. Increasing it permits more stable runs to be baked as they
are drawn. Baking is admitted by measured CPU submission cost and asynchronous
GPU timestamp measurements rather than a fixed number of bakes per frame.
The default policy allows a net investment of 20% of a 60 Hz target frame
(`setBakeTargetFrameMillis` / `setBakeTimeFraction`; zero pauses baking).
It does **not** shrink that allowance when uncached rendering slows a frame.
Actual uncached color + depth replay is CPU-timed per face. At most one such
face per frame is also sampled with asynchronous GPU timestamps. These samples
estimate the scene time removed by replacing layers with cached draws. Admission
credits only savings in the current frame, separately for CPU and GPU; speculative
future reuse cannot fund extra work. Gross predicted bake work is additionally
bounded by one target frame, and pending GPU work reserves estimated GPU time.
One indivisible oversized bake can make progress, then prevents further admissions.

Bake estimates use a combined layer/texture/fragment workload model; they are
predictions, not exact guarantees. Unknown costs can bootstrap within the same
bounds without waiting for an initial GPU query. Results are read only when
available; scheduling never blocks for a query or forces GPU completion. Quiet
period filtering, dynamic layers, painter order, VRAM pressure and eviction
behavior are unchanged. The overlay shows gross bake CPU, estimated scene savings,
net CPU investment, net GPU estimate, and the allowance.
Backends without timestamp support use measured CPU submission time and the
VRAM limit. The overlay identifies this fallback explicitly.

Recently visible textures
are protected from admission-driven eviction for 120 frames, preventing cycling
when the visible working set exceeds the allowance. Oversized faces draw directly.
Unsupported framebuffer configurations retry after 300 frames and render directly
in the meantime. No vendor-specific free-VRAM query is required: the host/game
can supply an allowance from its settings or memory-pressure policy.

The engine calls `beginFrame()` in its normal and hosted render loops. A custom
loop must call it once per frame. `getUsedVramBytes()` and `getBakeCount()` support
diagnostics and testing. `close()` each face on removal; `clear()` releases all
cached textures. Hosted context recovery abandons old cache names automatically;
other context owners call `abandonContext()` after losing their context.

Host `GLBackend` implementations need the added `glDepthFunc`,
`glBlendFuncSeparate`, and `glGetFloatv` operations to render composite faces.
DesktopGL implements these, plus optional timestamp-query methods for GPU-aware
scheduling. Other backends can retain the default `supportsTimestampQueries=false`
and use CPU timing. Engine shutdown releases shared resources.

## Regression test

Build the engine, then run the real OpenGL test with a display or `xvfb-run`:

```sh
javac -sourcepath test -cp 'build/classes:lib/*' -d build/test/classes test/CompositeRenderingTest.java
DISPLAY=:1 java --enable-native-access=ALL-UNNAMED -cp 'build/test/classes:build/classes:lib/*' com.thizthizzydizzy.dizzyengine.graphics.composite.CompositeRenderingTest
```

The test compares composite/direct pixels (tolerance 2/255 for intermediate RGBA8
rounding), including overlapping alpha, dynamic layers between static runs,
source subrectangles, clipping and texture orientation. It also checks fading
without rebakes, automatic change detection, budget changes, pressure without
churn, resource cleanup, context loss/recovery, and GL state restoration.

## Initial Planetary Protector integration validation

Before the subsequent zoom-depth regression fix, the game agent tested the built
jar with actual skyscraper TOP/LEFT/RIGHT/WINDOW/
DUST decals, damage on both faces, and a damaged Base at 1280×720 under Mesa
software OpenGL. After the default quiet period and cache warmup:

- 90 baked faces occupied 7,486,000 bytes.
- Fading damage from opacity 1.0 to 0.2 over 40 frames produced zero additional
  bakes after its initial transition (bake count stayed at 91).
- Hiding skyscrapers at alpha 0.2 retained the caches and caused no rebakes.
- Budget changes to zero, 4 MiB, 512 KiB, and 64 MiB released/admitted textures
  correctly. The 512 KiB case stabilized at 502,000 bytes without cycling.
- At native face resolution, normal composite/direct mean absolute channel error
  was 0.650/255; 182,676 of 921,600 pixels differed, with maximum channel error 154.
  Results are visually close, not pixel-identical: intermediate texture sampling,
  direct-path MSAA, and RGBA8 rounding affect edges and stacked translucent dust.
  The hidden skyscrapers themselves matched exactly (the still-composited Base
  accounted for the remaining whole-scene difference).

These checks validate rendering and cache behavior, not representative hardware
FPS. The engine regression uses controlled native-resolution geometry and a
2/255 pixel tolerance; real-game sampling differences depend on face resolution,
source decal density, projection, and anti-aliasing.


## Live F11 diagnostics

Press F11 to cycle to **Page 3: Compositing**. The summary shows current-frame
cached color draws, direct layers, depth-only draws, bakes and bake-layer draws,
plus resident texture count and VRAM usage/limit. The ordinary counters page also
breaks out cached/direct/depth/bake activity under the owning render groups.

`Without cache` is the draw count the same submitted faces would need using the
correct direct path, including its coverage depth pass when necessary. `With
cache + bakes` includes actual scene draws and offscreen bake draws. Their
difference is the net draw saving for the current frame. It may be negative while
warming the cache. These are draw-call counts, not GPU timings or FPS estimates.
Other engine/UI draws are excluded from this comparison.

Scene outlines identify green cached faces, red direct faces, and amber mixed
cached/direct faces. Instanced objects have no outlines or per-object capture.
There is no per-object text. Red indicates the real direct path, not an assumption
that an object type cannot instance. In the current Planetary Protector integration,
trees inherit `CompositeRenderable` from `Structure`, so they really are direct
and remain red. No automatic game rendering-mode changes are made by diagnostics.

The summary also reports actual instanced draw calls, instance counts, static/
dynamic splits and avoided calls, separately from cache savings. The counters
are recorded where `glDrawElementsInstanced` is submitted, with no per-instance
projection or debug draw work. Composite-face bounds may include
occluded geometry; they are not an occlusion visualization. Page Up/Down toggles
the markers, and projected bounds are collected only while markers are enabled.
Bake CPU time/allowance, predicted submitted GPU time, last measured GPU bake,
pending queries and timing-budget deferrals are also shown.

The `CompositeDepthTest` regression compares depth-tested drawing to painter
order across 50 zoom/view transforms on a sloped, tiled face. It also checks that
later geometry behind every tile remains occluded and that translucent drawing
restores the caller's depth-write mask. The original implementation reproduced
718 missing decal pixels; the corrected path has zero.


The game agent re-tested the depth correction in Planetary Protector at nine
fractional zooms from 0.73 to 1.93, both with compositing disabled and during
TaskRepair. Scanline striping was eliminated, all floor tiles occluded trees
behind the buildings, and hide-skyscrapers restored depth writes. Remaining
composite/direct differences were confined to source resampling/MSAA edges.

The live F11 page was verified with active repair: 88 resident textures used
6.96 MiB; 88 cached color draws plus 192 direct layers and 3 depth-only draws
produced 283 scene draws, versus the current correct uncached path's 39,156.
Disabling compositing showed 39,156 actual draws and zero savings. Markers
correctly distinguished cached, direct and mixed faces, and Page Down hid them
while leaving the counters visible. These are software-OpenGL validation results
for a deliberately dense test scene, not representative hardware FPS results.


`BakeSchedulerTest` checks cost-based throughput, immediate savings credit,
separate CPU/GPU bounds, prevention of pressure starvation, asynchronous bootstrap,
GPU backlog, indivisible work and the CPU-only fallback. `InstancedDiagnosticsTest` submits real static and dynamic batches and
checks counts, saved calls and per-frame reset.

Before the payback-aware revision, the game agent validated the time scheduler and label-free overlay against
actual Planetary Protector objects. With GPU timing enabled, a generous time
allowance admitted 44, 35, then 9 faces in successive frames; under llvmpipe frame
pressure it reduced throughput to one expensive bake per frame. After warmup,
30 further frames produced zero rebakes. An allowance is soft for an indivisible
job, not a guarantee that an individual bake cannot exceed it.

Thirty real static DroppedItems rendered in three instanced calls, saving 27
calls, with structure compositing both on and off. Instanced-object outlines
were subsequently removed to eliminate their projection and rendering cost.
Trees stayed red because their actual current path is direct. Screenshots
confirmed no object text, and marker toggling preserved the summary counters.

## Payback-aware new-world benchmark (2026-12-11)

The game harness `planetary-protector/test/NewWorldBakeBenchmark.java` creates a
fresh Grid world with seed 78123, runs actual game simulation at 20 Hz, and
triggers two skyscraper collapses at each of 2, 5 and 8 seconds. It uses the
default quiet period, cache allowance and scheduler settings, with no prewarming.
Each JVM runs for 16 seconds at 1280×720; video readback is a separate run.

On llvmpipe (LLVM 23.1.4, 256 bits), two independent final-build runs first
reached 99% net composite draw savings in **2.61 and 2.96 seconds**. Original
scheduler runs never reached 99% within 16 seconds (ending at 72.7% and 87.2%).
Median frame time during seconds 10–16 was **34.9 / 42.8 ms** with the revised
policy, compared with **117.7 / 98.1 ms** originally; p95 was **55.4 / 53.8 ms**
versus **162.9 / 125.8 ms**. Compositing disabled measured 216.3 ms median.
The final builds admitted up to 12 and 10 bakes in a frame. Transient savings
dips during new damage/collapse churn remain; the final-second median savings
was 99.65% and 99.70%. This is software-renderer evidence, not hardware-GPU FPS
validation; 99% measures draw submissions avoided, not runtime eliminated.

Reproduce from the game workspace after building both projects:

```sh
test/run-new-world-bake-benchmark.sh
# Recorded run, excluded from performance comparisons:
VIDEO=true test/run-new-world-bake-benchmark.sh
# Original jar retained by the benchmark task, when available:
VERIFY=false test/run-new-world-bake-benchmark.sh artifacts/bake-benchmark/engine-before.jar artifacts/bake-benchmark/before
python3 test/analyze-bake-benchmark.py
```

Evidence is retained under `planetary-protector/artifacts/bake-benchmark/`: raw
per-frame CSV, JSON summary, comparison HTML, and a 16-second MP4. The harness
asserts first 99% within five seconds and final-second median savings ≥99%.
Scheduler unit tests, real-GL pixel/lifecycle regression, the 50-transform depth
regression and instancing transitions pass after this change.
