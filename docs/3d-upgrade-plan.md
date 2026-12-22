# CineMaker AI — true-3D reconstruction and animation program

## Release rule

Do not publish or deliver another installable APK until the true-3D release gates below are met. A successful Android build, a 2.5D depth mesh, or a demo preview is not proof of a complete 3D feature.

## Verified baseline (2026-12-22)

- `DepthAnythingEstimator` produces a 256×256 relative-depth image. It does not produce metric depth, a watertight scene, hidden surfaces, or semantic object geometry.
- `DepthMeshSurfaceView` displaces one textured image grid in OpenGL ES. It is a useful depth-relief preview, but remains a single-view 2.5D surface.
- `ActorPoseAnalyzer` detects 2D image landmarks. `ActorMotionPlanner` rotates selected 2D joint subtrees, and `ActorMeshDeformer` warps a transparent bitmap. This is not a 3D skeletal rig, volumetric body, facial animation, or generative motion.
- `EglOffscreenRenderer` now provides an EGL/OpenGL ES off-screen feasibility path to a MediaCodec input Surface, including a perspective test scene and a separate indexed volumetric-mesh draw method. This is not yet a production scene-reconstruction pipeline.
- `StillImageVideoExporter` remains a separate production export path and still uses its existing image/actor composition and encoding flow; the EGL feasibility renderer must not be described as fully integrated into ordinary user exports until that integration is implemented and device-tested.
- Subject extraction creates a cutout, but there is no background inpainting or reconstruction of surfaces hidden behind the subject.

These are explicit architecture boundaries, not labels to hide behind.

## Target architecture

### A. Reconstructed scene representation

Create a scene asset that contains:
- calibrated camera intrinsics and a normalized coordinate system;
- a dense depth estimate with confidence, not only grayscale values;
- a foreground/person mask and semantic regions;
- a layered or volumetric geometry representation with explicit occlusion;
- generated/inpainted unseen surfaces, each tagged with confidence and provenance;
- texture/material data and a scene scale convention.

A single photograph cannot reveal the back of an object or surfaces hidden behind a person. The system must infer or generate those areas and expose uncertainty internally. It must not pretend those areas were observed.

### B. Real 3D render and export path

Replace the current Canvas-only camera path for 3D projects with a dedicated renderer:
- perspective projection and a true 3D camera pose (position, orientation, focal length);
- geometry buffers and depth testing;
- stable temporal camera trajectories for orbit, drone fly-in, dolly, crane and pull-back shots;
- occlusion-aware compositing, lighting and temporal stabilization;
- offscreen rendering directly to an encoder input Surface where supported, with a tested fallback path;
- exact frame timestamps, H.264 muxing, AAC audio, and the permanent signature `# c. Majid. Naraghizadeh`.

The renderer must be integrated into MP4 export. A 3D-only preview does not satisfy the product requirement.

### C. Volumetric human reconstruction and animation

Replace 2D landmark warping with a person representation that supports:
- body shape and articulated 3D skeleton;
- inferred hidden limbs and body regions;
- head/neck and facial representation;
- temporally coherent blink, gaze, head, expression and body motion;
- identity-preserving texture/appearance constraints;
- collision, joint-limit and self-occlusion handling.

Do not claim natural human animation until these are visibly demonstrated on varied input photographs. If a local Android model cannot meet quality and memory limits, evaluate a clearly optional remote inference architecture separately; do not silently introduce a paid service, account, or server dependency.

## Implementation sequence

1. **Renderer feasibility spike — implemented, validation pending:** the repository contains an EGL/OpenGL ES renderer that targets a MediaCodec input Surface, a deterministic perspective test scene, and an indexed volumetric-mesh draw path. The device instrumentation run must complete successfully before this spike is considered validated. The existing production exporter is not yet replaced by this renderer.
2. **Scene geometry:** define the scene asset schema, confidence-aware depth processing, foreground/background layers, hole detection and inpainting interface. Add tests for camera projection, depth ordering and occlusion.
3. **Camera system:** implement camera rigs and trajectories in world space; test orbit and fly-in against a multi-object scene with visible parallax and correct occlusion.
4. **Single-image reconstruction:** integrate a model/pipeline capable of generating unseen surfaces and coherent geometry. Compare generated views against the source and reject severe identity/shape drift.
5. **Human 3D pipeline:** introduce a 3D body/face representation and temporally coherent motion. Keep the current 2D pipeline clearly marked legacy; do not pass it off as the new feature.
6. **Production integration:** add memory budgets, thermal/performance profiling, cancellation, progress, actionable diagnostics, audio muxing, and signature rendering.
7. **Device validation:** test on the target Android phone, including long renders and failure cases, before producing a candidate APK.

## Hard release gates

A candidate is not releasable unless all of the following pass:

- The exported MP4 itself shows perspective camera travel through reconstructed 3D geometry, not only zoom, rotation, or a warped flat plane.
- At least one orbit and one forward/reverse camera move show correct parallax and stable foreground/background occlusion.
- The person has coherent volumetric body motion and visible head/face animation; a cutout wobble or 2D joint warp does not count.
- Identity, body proportions and scene structure remain stable over the full clip.
- No unexplained black frames, flashing, freezes, or timestamp jumps.
- Audio, MP4 duration, resolution and permanent creator signature are verified.
- Automated checks pass and the candidate is installed and exercised on the target device.
- Any unsupported case fails with a useful diagnostic rather than silently falling back to a fake 3D result.

## Current status

The repository now contains the EGL-to-MediaCodec feasibility renderer, a validated closed-surface mesh data model, and a volumetric-mesh rendering method. The latest workflow attempt was cancelled before unit/build and instrumentation completed, so the new path is not yet CI-verified. Next: complete the device test, integrate reconstructed scene assets into the production MP4 export path, and replace the 2D actor warp with a true articulated 3D body/face pipeline. No APK should be generated for user delivery until the full release gates are satisfied.
