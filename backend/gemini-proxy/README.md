# Gemini transcription proxy

Keeps the Gemini API key on the server so it never ships in the APK.

1. `npm i -g wrangler`, then in this folder create a `wrangler.toml` with `name`, `main = "worker.js"` and a `compatibility_date`.
2. `wrangler secret put GEMINI_API_KEY`
3. `wrangler deploy`
4. Point the app at it: add `GEMINI_PROXY_URL=https://<your-worker>.workers.dev` to `local.properties` (or the CI environment) before building.

Without `GEMINI_PROXY_URL`, release builds have captions disabled; debug builds fall back to a `GEMINI_API_KEY` in `local.properties`.

Before launch, add abuse protection in front of the worker (Play Integrity attestation and/or per-device rate limiting), since the URL is visible in the APK.
