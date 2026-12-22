# CineMaker AI — future true-3D capability boundary

## Current implementation
The app currently performs offline depth-aware 2.5D rendering. It estimates relative depth from each image, displaces a textured mesh, and applies camera-like image-space movement during MP4 encoding. It can create convincing parallax in suitable images, but it does not reconstruct a complete environment.

The app also supports offline person/background segmentation for a portrait-style focus effect. This does not independently animate the person.

## What true 3D would additionally require
A future true-3D milestone would need:
1. A robust multi-view reconstruction or generative scene-completion method to estimate geometry and unseen surfaces.
2. A renderer capable of perspective camera travel through the reconstructed scene.
3. Occlusion-aware subject/environment separation and temporal consistency.
4. A local, Android-compatible human animation model or rig for natural facial and body motion.
5. Offscreen frame rendering and stable MP4 encoding with audio and the permanent creator signature.
6. Real-device profiling for RAM, thermal limits, battery use and render time.

A single photograph cannot reveal hidden geometry. Any unseen region would need to be inferred or generated, and should be treated as uncertain.

## Scope decision
This document is a technical boundary and future research note, not authorization to add a cloud service, paid API, Google Flow/Veo dependency, remote GPU, or a new account requirement. The active development scope remains standalone and offline. Do not upgrade the toolchain or add a heavyweight 3D engine merely to claim a 3D feature; first establish that a local implementation is practical on the target phone.

## Acceptance criteria for a future true-3D release
- Camera perspective changes through a scene rather than only scaling or rotating a flat image.
- Foreground/background occlusion remains temporally stable.
- Subject identity and geometry remain coherent through the camera path.
- The result is a playable MP4 on the target phone.
- The signature `# c. Majid. Naraghizadeh` remains burned into every frame.
- The feature is verified on-device and is not described as complete before that test.
