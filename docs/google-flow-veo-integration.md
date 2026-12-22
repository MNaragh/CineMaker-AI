# Google Flow-inspired cloud cinema pipeline

Status: implementation specification only. No Google Flow session, Gemini API key, Google Cloud project, bucket, backend, or billable generation has been configured or used.

## Product direction

Use Google Flow as the interaction and filmmaking reference, not as an embedded SDK. Flow is a user-facing creative application; CineMaker must call a supported developer API from its own backend. The first provider adapter should target Google Veo on Vertex AI (or a supported Gemini video API where its feature and region matrix fits).

Official references:
- Flow creation workflow: https://support.google.com/flow/answer/16353334
- Veo reference-image generation: https://docs.cloud.google.com/gemini/platform/models/video/generate-videos-from-references
- Veo image-to-video: https://docs.cloud.google.com/gemini/platform/models/video/generate-videos-from-an-image
- Veo prompting best practices: https://docs.cloud.google.com/gemini/platform/models/video/best-practice
- Veo 3.1 model specifications: https://docs.cloud.google.com/gemini/platform/models/veo/3-1-generate
- Pricing: https://cloud.google.com/model-garden/pricing

## Target user flow

1. User chooses a hero/face reference, up to five environment images, optional environment video, optional audio, and a Persian creative brief.
2. App creates a scene plan: subject action, environment motion, camera path, framing, light continuity, duration, aspect ratio, and negative constraints.
3. Before any paid generation, backend returns an estimated price and the app asks the user to confirm.
4. Backend submits the image/reference assets and prompt to the selected Veo model. Never place Google credentials in the Android APK.
5. Job status is polled or streamed to the app. Results are stored in short-lived private storage and delivered using authenticated expiring URLs.
6. App assembles generated clips, transitions, user audio, creator signature, and final MP4 locally. Preserve original offline exporter as fallback.
7. User can regenerate an individual scene without regenerating the entire film.

## Veo capability mapping

- Subject consistency: Veo reference-image flow supports up to three images of one person, character, or product. Use these for the hero subject; treat additional environment images as scene/visual references only where the chosen model supports them.
- Image-to-video: use the primary photo as the opening frame and ask for motion, not a redundant re-description of visible content.
- First + last frame: use when a controlled transition between two compositions is needed.
- Extend: use to lengthen a good generated shot when supported; otherwise generate adjacent shots and assemble them.
- Clip length and output settings depend on model. Veo 3.1 Fast documentation currently lists 4, 6, or 8 seconds, 720p/1080p, 9:16 or 16:9, 24 fps, MP4.
- Do not advertise true 360-degree geometry or exact camera trajectories unless the selected model demonstrably returns them.

## Prompt construction

Build prompts from structured fields rather than one long free-form paragraph:
- subject_action: subtle human movement, gaze, blink, head turn, posture; avoid identity-changing instructions.
- camera_motion: dolly, lateral tracking, crane, aerial rise, pullback, orbit-like move (only as a generative direction, not a geometric guarantee).
- environment_motion: wind, foliage, clouds, water, dust, atmospheric motion.
- continuity: preserve face identity, wardrobe, key props, scene geography, lighting direction and color palette.
- composition: shot size, lens feel, focus target, movement speed, start/end framing.
- negative_constraints: no face morphing, extra limbs, duplicate people, text, logos, flicker, abrupt cuts, unstable geometry.

For image-to-video, prioritize motion-only directions as recommended by Google. Keep one main action per short clip. Use the user's language for intake, then generate a concise, structured English model prompt where the model's documented prompt-language support requires it.

## Model selection and cost guardrails

- Start with a low-cost model tier for previews and a higher-quality tier only for approved final renders.
- Google Cloud's published pricing is model-, resolution-, and audio-dependent and may change. The currently published table lists Veo 3.1 Lite video-only at $0.03 per count for 720p and audio+video at $0.05; Veo 3.1 Fast video-only at $0.08 for 720p and audio+video at $0.10. Verify the live price table before launch.
- Display a per-job estimate and require explicit confirmation before starting any billable request.
- Set per-user daily caps, max clip count, max duration, request idempotency, job cancellation, and spending alerts.
- Never silently retry a paid generation. A retry must be priced and confirmed if it can incur another charge.
- Check model region availability before choosing Vertex AI location; the current Veo 3.1 Fast model page lists us-central1. Do not hard-code a region until account and location eligibility are verified.

## Backend endpoints to implement

Keep provider-neutral Android contract:
- GET /v1/health
- POST /v1/quotes — validate media metadata and return model, clip plan, estimated cost, and expiry.
- POST /v1/jobs — accept confirmed quote id, media, prompt plan, and idempotency key.
- GET /v1/jobs/{id} — queued/running/succeeded/failed and progress.
- GET /v1/jobs/{id}/result — authenticated short-lived MP4 URL.
- POST /v1/jobs/{id}/cancel — best-effort cancellation.
- DELETE /v1/assets/{id} — user-requested deletion.

Backend requirements:
- private object storage, signed expiring URLs, MIME and size validation, quotas, authentication, rate limiting, deletion/retention policy, audit logs, and cost ledger.
- credentials stored only in server-side secret manager.
- no user media retained longer than disclosed.
- separate provider adapter so Veo can be replaced without changing Android UI.

## Acceptance tests

- One portrait image: coherent subtle subject motion and stable identity.
- One portrait + up to three subject references: compare identity preservation.
- Portrait + environment references: no unexpected location/wardrobe changes.
- Start/end frames: transition respects both compositions.
- Long sequence: per-scene regeneration and local assembly work.
- Failure/cancel/retry: no duplicate paid jobs.
- Offline: existing local export remains available with no cloud connection.
- Device: verify thermal load, memory, playback, audio sync, watermark, and export recovery.

## Current blockers

This repository has no configured cloud backend URL, Google Cloud project, API credentials, private storage bucket, or deployed job service. Therefore the app cannot yet submit a real Veo job. Do not show cloud generation as active until the backend passes an end-to-end paid test with explicit owner approval.
