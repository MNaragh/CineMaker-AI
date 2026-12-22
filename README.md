# CineMaker AI

An Android-first, Persian-first cinematic photo-to-MP4 studio.

## Current development scope
- Local media selection and offline MP4 export on Android.
- Multiple still images and optional environment-video keyframes arranged as a cinematic sequence.
- Optional subject-over-environment mode: extract a person from the primary photo offline and composite the transparent cutout over separately selected environment photos/video frames before depth-aware rendering. This creates a multi-scene still-subject composite, not independent human animation.
- On-device relative-depth estimation, 2.5D parallax, camera-motion presets, and selectable scene transitions (crossfade, direct cut, fade to black).
- Additional offline camera paths: cinematic push-in, reverse dolly, diagonal reveal, handheld drift, and whip pan (image-space 2.5D effects, not true 3D camera movement).
- Subject-over-environment framing controls for scale and horizontal/vertical placement before MP4 export.
- Optional offline person/background separation for a portrait-style focus effect.
- Audio muxing, local gallery save, playback and sharing.
- Permanent creator signature: `# c. Majid. Naraghizadeh`.

## Architecture boundary
The app does not require Google Flow, a cloud account, a remote server, a paid generation API or online GPU processing. Current depth-aware movement is 2.5D image-space animation, not complete 3D reconstruction or natural independent human animation. Those capabilities must not be presented as already implemented.

## Build and release
The development branch is validated through GitHub Actions. A successful build is not a substitute for testing the generated MP4 on the target Android phone. Keep the feature branch separate from `main` until the owner reviews and approves the APK.
