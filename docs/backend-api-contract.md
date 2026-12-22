# CineMaker AI — offline-first architecture

The Android app's primary editing and MP4 export workflow runs locally on the device. It does not require an online account, cloud API, remote GPU, or paid generation service.

## Local media pipeline

- Import a primary image and optional environment images, video, and audio through Android's media picker.
- Decode and bound image dimensions to protect device memory.
- Estimate relative depth on-device and use a conservative depth-aware mesh during MP4 rendering.
- Apply optional offline person segmentation and portrait-style background softening when a reliable person mask is detected.
- Apply a selected camera-motion preset, color finishing, transitions, audio muxing, and the permanent creator signature.
- Save a playable H.264 MP4 locally to Movies/CineMaker.

## Boundaries

- Depth-based parallax is 2.5D image-space movement, not full volumetric reconstruction.
- A single photo cannot reveal unseen surfaces. Multi-image and video inputs are currently assembled as a sequence of shots, not fused into a continuous 3D world.
- Human segmentation does not independently animate the person. Natural facial/body animation and true 3D orbit require capabilities beyond the current offline renderer.
- No cloud service or billable API is called by the app.

## Release validation

Build success is necessary but not sufficient. Test the APK on the target Android phone for portrait/landscape images, face stability, all motion presets, multi-image transitions, audio synchronization, playback, memory, and heat before release.
