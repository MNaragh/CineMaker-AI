# CineMaker AI

Android-first cinematic video editor.

## Project goals
- Offline editing and MP4 export on Android.
- Optional online AI processing for talking-photo and cinematic camera effects.
- Persian-first interface.

## Initial implementation
The first milestone is a buildable Android app with local media selection, basic editing, and export. Cloud AI features will be added behind an optional server connection.


## Google Flow-inspired cloud cinema

The planned optional cloud pipeline and implementation constraints are documented in [`docs/google-flow-veo-integration.md`](docs/google-flow-veo-integration.md). Google Flow is used as a product/workflow reference; app integration must use supported developer APIs (for example Veo on Vertex AI) through a secured backend. No cloud credentials or paid services are configured yet.
