# Third-party notices

## MediaPipe Selfie Segmentation model

- Component: MediaPipe Selfie Segmentation, square 256×256 float16 model.
- Original model URL: https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_segmenter/float16/1/selfie_segmenter.tflite
- License: Apache License 2.0 (Google LLC / MediaPipe model card).
- SHA-256: `191ac9529ae506ee0beefa6b2c945a172dab9d07d1e802a290a4e4038226658b`
- The CI workflow downloads this pinned model and verifies its SHA-256 before building the APK.
- Model purpose: person/background confidence mask for portrait-style images. It does not provide semantic object labels or generative image completion.

## MediaPipe Tasks Vision Android runtime

- Component: `com.google.mediapipe:tasks-vision:0.10.21`
- License: Apache License 2.0.
- Used to run the bundled selfie segmentation model locally on Android devices, including its MediaPipe-specific custom operators.

## Depth Anything V2 Small

- The app's depth-estimation model is fetched by the Android CI workflow from its upstream release asset.
- See `docs/0.9.0-depth-aware-rendering.md` for the depth pipeline and limitations. Verify the upstream model's license and attribution requirements before distributing a release build.
