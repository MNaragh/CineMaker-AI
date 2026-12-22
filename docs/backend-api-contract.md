# CineMaker AI backend contract (initial)

This is the provider-neutral contract for the future GPU backend. No paid provider is selected or contacted by this change.

## Health check

- Method: `GET`
- Path: `/v1/health`
- Required transport: HTTPS
- Success: HTTP 200 with JSON such as:
  `{"status":"ok","service":"cinemaker-ai","version":"1"}`

The Android app currently performs only this health check. It does not upload media or submit generation jobs yet.

## Planned generation job API

The backend implementation must be added and tested before enabling cloud generation:

- `POST /v1/jobs` — create a job using multipart media fields and a JSON options field.
- `GET /v1/jobs/{job_id}` — return queued/running/succeeded/failed state and progress.
- `GET /v1/jobs/{job_id}/result` — return a short-lived authenticated MP4 download URL or stream.
- `DELETE /v1/jobs/{job_id}` — cancel a job where supported.

Planned media inputs: `face_image` (optional), repeated `environment_images`, `environment_video` (optional), `audio` (optional), and `prompt` (optional). Options include camera path, duration, output aspect ratio and quality preset.

## Security and cost controls

- Provider credentials and model keys stay on the backend, never in the APK.
- Authenticate users with short-lived app tokens.
- Validate file type, size, duration and ownership server-side.
- Return a price/credit estimate before starting paid inference.
- Require explicit user confirmation before any billable job.
- Use expiring media URLs and a documented deletion/retention policy.
- Keep provider-specific GPU implementation behind this API so the provider can be changed without rewriting the Android client.
