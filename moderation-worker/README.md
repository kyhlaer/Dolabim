# Dolabım Edge Media Moderation Worker (`dolabim-moderation`)

Fail-closed Cloudflare Worker visual & video-frame moderation service for Dolabım.

## Features
- **Endpoint:** `POST /moderate` (default production URL: `https://dolabim-moderation.dolabim-api.workers.dev/moderate`)
- **Cryptographic Firebase ID Token Verification:** Verifies RS256 signatures with Web Crypto against Google's official Firebase JWK/X.509 public keys (`Cache-Control` cached in memory), enforcing `aud == "dolabim-stats"`, `iss == "https://securetoken.google.com/dolabim-stats"`, `exp > now`, and valid `sub` (UID). Supports Email/Password, Google, Facebook, and existing guest/share sessions.
- **Per-UID Rate Limiting:** Sliding window (default: max **30 requests / 10 minutes** per UID, HTTP `429` with `Retry-After`).
- **Payload Caps:** Max **4 images** per request (base64 data URI, max `350 KB` decoded each), max `1.6 MB` total body, optional `context` (`post`, `video_frames`, `avatar`, `comment`, `dm`, `showcase`, `share`), optional `text` (max `1000` chars).
- **Zero-Tolerance Visual Safety + Fashion False-Positive Protection:** Uses Google Gemini Vision (`GEMINI_MODEL`, default `gemini-2.5-flash`) via `x-goog-api-key` header with automatic Vertex AI Express (`AQ.*` key) fallback and active Cloudflare Workers AI (`env.AI`) free-tier backup. Blocks `nudity`, `violence`, `hate_or_weapon`, `child_safety`, `graphic`, and `safety_blocked` while explicitly allowing normal wardrobe, outfit selfie, sportswear, and non-explicit swimwear product photography.
- **Fail-Closed Guarantee:** Any Gemini safety block, malformed JSON, upstream timeout, or service error returns `allowed: false` (never silently passes).
- **Strict CORS:** Only `https://kyhlaer.github.io`, `http://localhost:*`, `http://127.0.0.1:*`, and native mobile Android requests (no `Origin` header).

## Deployment

> **Security:** Never commit API keys to `wrangler.toml` or source code. Always store `GEMINI_API_KEY` as a Wrangler secret.

```bash
cd moderation-worker

# 1. Authenticate Wrangler (if not already logged in)
npx wrangler login

# 2. Store your Google Gemini API key as an encrypted Worker secret
npx wrangler secret put GEMINI_API_KEY

# 3. Deploy to Cloudflare Workers
npx wrangler deploy
```

### Optional Configuration
- To change the Gemini model without touching code, edit `GEMINI_MODEL` in `wrangler.toml` (e.g. `gemini-2.5-flash`).
- Cloudflare Workers AI (`[ai] binding = "AI"`) is enabled in `wrangler.toml` as an automatic fallback when Gemini is unavailable.
- Health check: `GET https://dolabim-moderation.dolabim-api.workers.dev/health`
