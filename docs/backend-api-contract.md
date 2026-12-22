# CineMaker AI backend contract

Status: contract/specification. The app currently performs only a health check. No production backend is deployed and no cloud media generation is active.

## Health check

- Method: GET
- Path: /v1/health
- HTTPS only
- Success: HTTP 200 with JSON such as {"status":"ok","service":"cinemaker-ai","version":"1"}

## Cost quote

- Method: POST
- Path: /v1/quotes
- Validate media metadata and return the selected provider/model, planned clip count, duration, resolution, audio mode, estimated total cost, quote ID, and expiry.
- Do not upload full media until the quote and user consent flow is complete unless a secure upload reservation is explicitly needed.
- Quote is not authorization to generate.

## Create generation job

- Method: POST
- Path: /v1/jobs
- Require a valid unexpired quote ID, explicit confirmed cost, authenticated user, and idempotency key.
- Inputs: face/subject reference images (up to three where supported by selected model), environment images, optional environment video, optional audio, structured scene prompt, camera direction, duration, aspect ratio, quality preset.
- Return job ID and queued status.

## Job status, result, cancellation

- GET /v1/jobs/{job_id}: queued/running/succeeded/failed, progress, scene status, safe error code.
- GET /v1/jobs/{job_id}/result: authenticated short-lived MP4 download URL or stream.
- POST /v1/jobs/{job_id}/cancel: best-effort cancellation; report whether provider cancellation was accepted.

## Provider adapter

Google Flow is a product workflow reference, not an embeddable SDK. The first proposed provider adapter is Google Veo through a supported developer API such as Vertex AI. Keep provider code behind this contract so the app does not depend on one provider.

Build scene prompts from structured fields:
- subject action and identity-preservation constraints
- camera movement and framing
- environmental motion
- continuity of wardrobe, props, geography, and light
- negative constraints and safety settings

For image-to-video prompts, focus on desired motion rather than repeating what is already visible in the reference image. Model capabilities, input limits, supported reference counts, durations, resolutions, frame rates, regions, and prices must be checked against the selected live model before each release.

## Security and cost controls

- Provider credentials stay in backend secret manager, never in the APK or Git.
- Authenticate users with short-lived app tokens.
- Validate file type, size, duration, ownership, and content policy server-side.
- Keep media in private object storage; use signed expiring URLs.
- Require explicit cost confirmation before every billable generation or retry.
- Apply per-user quotas, spending caps, rate limits, idempotency, and billing alerts.
- Never silently retry a paid job.
- Publish a retention/deletion policy and implement user-requested deletion.
- Log job IDs and cost metadata, not unnecessary media contents.
- Keep the existing offline renderer available as fallback.

## Current blockers

No backend URL, Google Cloud project, API credentials, private storage bucket, auth provider, or deployed job service is configured. Do not expose a cloud-generation button as active until end-to-end testing succeeds and the owner explicitly approves the cost model.
