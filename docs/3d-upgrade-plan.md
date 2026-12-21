# CineMaker AI — 3D rendering implementation plan

## Current state
The current app exports MP4 from a still image using Android Canvas transforms. This is 2D motion, not reconstructed 3D. No depth model or 3D renderer is integrated yet.

## Why the renderer is not added as a blind dependency
The current project uses compileSdk 35, Android Gradle Plugin 8.7.3, Kotlin 2.0.21 and Gradle 8.9. Current SceneView 4.80+ / Filament requirements have moved to compileSdk 37, AGP 9.4.1, Kotlin 2.3.20 and JDK 21. Introducing the current artifact without upgrading the build toolchain is likely to break the app build.

A smaller migration target documented by SceneView is 4.18.0 on compileSdk 36, AGP 8.9.1, Kotlin 2.2.x and JVM target 21. This is the safer candidate for a first renderer integration, subject to CI verification.

## Planned implementation sequence
1. Keep the known-good main branch unchanged.
2. Upgrade the feature branch build toolchain in a separate commit and verify the existing app still builds.
3. Add SceneView/Filament and render a simple 3D test scene.
4. Integrate an Android-compatible Depth Anything V2 Small inference path. The Small model is Apache-2.0; Base/Large/Giant are non-commercial CC-BY-NC-4.0, so they are not the default choice for a commercial app.
5. Convert the estimated depth map into a displaced mesh with conservative edge handling and a camera path; hidden regions from a single photo must be approximated, not treated as known geometry.
6. Render frames offscreen and encode them to MP4, preserving the permanent creator signature on every frame.
7. Test on the user's actual Android device for memory, heat, render time and visual artifacts before calling the feature complete.

## Acceptance criteria
- A camera move changes perspective/parallax, not merely image scale or rotation.
- Foreground and background show distinct depth response.
- The result exports as a playable MP4 on the phone.
- The signature `# c. Majid. Naraghizadeh` remains burned into every frame.
- The app continues to open offline; depth inference and 3D rendering run locally when supported.
