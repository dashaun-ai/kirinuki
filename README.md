# Kirinuki

<p align="center">
  <img src="docs/images/kirinuki-banner.png" alt="Kirinuki — long stories, short masterpieces" width="100%">
</p>

<p align="center">
  <strong>Turn long-form video into clips worth sharing.</strong><br>
  Discover the strongest moments, render vertical shorts, and polish every detail in a visual editor.
</p>

<p align="center">
  <a href="#quick-start">Quick start</a> ·
  <a href="#the-finishing-editor">Editor</a> ·
  <a href="#api-in-a-minute">API</a> ·
  <a href="docs/ARCHITECTURE.md">Architecture</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java-25-22241f" alt="Java 25">
  <img src="https://img.shields.io/badge/Spring_Boot-4.1-6DB33F" alt="Spring Boot 4.1">
  <img src="https://img.shields.io/badge/Media_processing-Local-f05a36" alt="Local media processing">
  <img src="https://img.shields.io/badge/License-Apache_2.0-77796f" alt="Apache 2.0 license">
</p>

## Meet your clipping workspace

Paste a YouTube URL. Kirinuki transcribes the video, understands the conversation and visuals, scores
candidate moments, renders vertical clips with captions, and prepares copy for each social platform.

The generated clip is the starting point—not the finish line. Trim the story, reframe speakers, add
B-roll, tune captions, adjust the audio, and render your final export without leaving Kirinuki.

**Media files stay on your machine.** Whisper, FFmpeg, and OpenCV handle transcription and media
processing locally. AI scoring and writing use the OpenAI-compatible provider you configure. Nothing
publishes until you approve it.

## Why Kirinuki?

- **Moment discovery with context** — transcript signals, scene boundaries, silence, faces, and screen
  activity work together instead of relying on a single prompt.
- **Clips ready for every feed** — 1080×1920 H.264 output, burned-in captions, loudness normalization,
  and platform-specific titles, hashtags, and calls to action.
- **A real finishing editor** — timeline editing, custom fonts and colors, speaker-aware framing,
  B-roll, audio controls, autosave, undo/redo, and version history.
- **Designed for long-running jobs** — every completed stage is resumable, downloads expose live speed
  and ETA, partial files survive retries, and active downloads can be cancelled cleanly.
- **Your infrastructure, your choices** — local media storage, configurable AI providers, CPU or GPU
  transcription, and OpenTelemetry observability.
- **Publish on your terms** — workspace-owned OAuth connections for YouTube, TikTok, LinkedIn, X, and
  Instagram, with immediate posts, scheduling, per-platform auto-publish, retries, and visible post history.

## From source to story

1. **Ingest** — yt-dlp selects up to 1080p, prefers H.264/AAC, and resumes interrupted downloads.
2. **Understand** — Whisper transcribes; FFmpeg, OpenCV, scene analysis, and speaker diarization map
   what is said, shown, and heard.
3. **Discover** — candidate generation respects sentence and scene boundaries before AI scores hook,
   value, emotion, visual interest, and virality.
4. **Create** — Kirinuki renders captioned vertical clips and generates platform-ready copy and
   optional designed edits.
5. **Refine** — review, approve, open the editor, render your revision, and publish when you are happy.

If a stage stops, fix the cause and retry. Completed stages and their artifacts are reused automatically.

## Quick start

### Requirements

- Java 25
- PostgreSQL 17, or Docker Compose to run the included database
- `yt-dlp`, `ffmpeg`, and `whisper-ctranslate2` on `PATH`
- Credentials for your selected AI provider

```bash
pipx install yt-dlp whisper-ctranslate2
sudo apt install ffmpeg    # macOS: brew install ffmpeg
```

### Run locally

```bash
# 1. Start PostgreSQL
docker compose up -d postgres

# 2. Configure your environment
cp .envrc.example .envrc
# Add DEEPSEEK_API_KEY for the default profile, or configure another provider.
direnv allow                 # alternatively: source .envrc

# 3. Start Kirinuki
./mvnw spring-boot:run
```

Open **[localhost:8080](http://localhost:8080)** and create your account. The first signup adopts any
videos migrated from an earlier unauthenticated installation; later signups receive independent workspaces.
Use `/login` for subsequent visits and the studio's **Log out** action to end the session.

The health endpoint is available at `http://localhost:8080/actuator/health`.

## Accounts and workspace isolation

Kirinuki uses Spring Security with BCrypt password hashes, server-side sessions, CSRF protection for
session-authenticated changes, secure production cookies, and generic login failures. Basic-authenticated
API requests bypass the browser CSRF requirement. Videos, media artifacts, reviews, designed edits, and
finishing projects are scoped to the authenticated workspace. Background pipelines and recovery continue
without requiring a browser session.

Accounts support single-use email-verification and password-reset links, authenticator-app MFA with
one-time recovery codes, and persistent login/recovery throttling. Password resets invalidate older
sessions. MFA-enabled accounts must use interactive sign-in rather than HTTP Basic. Owners can invite
editors or read-only viewers from **Account & workspaces**; invited users can switch workspaces without
sharing credentials.

Local account emails are logged by default so recovery and invitation links remain testable without a
mail server. Production uses SMTP and requires `APP_BASE_URL`, `MAIL_FROM`, and `MAIL_HOST`; port `587`,
STARTTLS, and optional `MAIL_USERNAME`/`MAIL_PASSWORD` are supported. Set `REQUIRE_VERIFIED_EMAIL=true`
to require verified email before password sign-in (the production default).

API clients authenticate with HTTP Basic; use HTTPS outside local development. External SSO is deliberately
deferred so the account flow stays focused on email/password authentication.

## Social publishing

Open **Social connections** in the studio to connect YouTube, TikTok, LinkedIn, X, or Instagram. OAuth
credentials belong to the active workspace, and access/refresh tokens are encrypted with AES-GCM before
storage. Owners manage connections; editors can publish approved clips. Auto-publish is off for every
connection until an owner enables it.

Approved clips can be published immediately or scheduled from the review dashboard. Each destination has an
independent durable job, retry state, error, and returned post ID/URL. Disconnecting an account preserves post
history but prevents its credentials from being reused. Only a successful editor export matching the current
revision can be published.

Set `SOCIAL_TOKEN_ENCRYPTION_KEY` to a Base64-encoded 32-byte key (`openssl rand -base64 32`) and provide
`SOCIAL_<PLATFORM>_CLIENT_ID` and `SOCIAL_<PLATFORM>_CLIENT_SECRET` for each provider. Register the callback
`APP_BASE_URL/connections/social/<platform>/callback` in that provider's developer console. YouTube privacy
defaults to `private`; TikTok defaults to `SELF_ONLY` while the app is unaudited.

Instagram requires a professional account and a public HTTPS `APP_BASE_URL` because Meta downloads the reel
from Kirinuki's short-lived, job-specific media URL. Provider app review, scopes, quotas, and paid API plans
remain external prerequisites.

## The finishing editor

Choose **Open editor** on a designed clip to refine a separate, autosaved project while preserving the
original generation plan.

- Trim, split, duplicate, delete, and drag shots on a source-aware timeline
- Choose speaker, code, two-person, three-person, mixed, or kinetic layouts
- Use auto, smart-crop, blur-fill, brand, split, fit, or fully manual framing
- Customize caption templates, TTF/OTF fonts, colors, outlines, shadows, and safe areas
- Upload image or video B-roll, background music, and other project assets
- Balance source and music volume, then preview before rendering
- Restore earlier revisions and download a separate export for each finished version

The browser preview is deliberately lightweight. **Render video** produces the full-quality FFmpeg
output. New edits never silently replace an older successful export.

## API in a minute

```bash
# Use the email and password created through /signup
export KIRINUKI_AUTH="you@example.com:your-password"

# Submit a video
curl -u "$KIRINUKI_AUTH" -X POST http://localhost:8080/videos \
  -H "Content-Type: application/json" \
  -d '{"url":"https://youtu.be/..."}'

# Check pipeline status and live download progress
curl -u "$KIRINUKI_AUTH" http://localhost:8080/videos/{id}

# Resume a stalled stage
curl -u "$KIRINUKI_AUTH" -X POST http://localhost:8080/videos/{id}/advance

# Cancel an active download without discarding partial files
curl -u "$KIRINUKI_AUTH" -X POST http://localhost:8080/videos/{id}/cancel

# Remove the video, its records, and its stored artifacts
curl -u "$KIRINUKI_AUTH" -X DELETE http://localhost:8080/videos/{id}
```

Artifacts are available from `/transcript`, `/candidates`, `/scored`, `/clips`, and `/clips/{index}`
under `/videos/{id}`. The review UI and editor sit on top of the same services.

## Configuration

Environment-specific values and secrets live outside the repository. Start with `.envrc.example` and
the profile files under `src/main/resources`.

| Profile | Purpose |
|---------|---------|
| `deepseek` | Default AI provider; configure `DEEPSEEK_API_KEY` and optionally `DEEPSEEK_MODEL` |
| `sekisho` | Sekisho gateway authentication and model selection |
| `gpu` | CUDA transcription with `large-v3` and shorter media/analysis timeouts |
| `prod` | Environment-required database and AI settings, reduced trace sampling, external storage root |

Activate a profile with `SPRING_PROFILES_ACTIVE=gpu ./mvnw spring-boot:run`. The Sekisho integration
also uses the Maven profile: `./mvnw -Psekisho spring-boot:run`.

Rendering, scoring, caption appearance, visual extraction, framing, storage, and download behavior are
configurable under `kirinuki.*`. See [TOOLS.md](docs/TOOLS.md) and [ARCHITECTURE.md](docs/ARCHITECTURE.md)
for the reasoning behind the defaults.

## Observability

Kirinuki exports traces, metrics, and logs through OpenTelemetry. To run the included Grafana LGTM stack:

```bash
docker compose up -d lgtm
```

Grafana is available at **localhost:3001**. Each video trace contains pipeline, stage, external-tool,
and AI-call spans so slow or failed work can be traced to its actual cause. Provisioned alerts cover
critically low disk space, pipeline stalls and recovery failures, and repeated external-tool failures.
Alerts are visible in **Alerting → Alert rules**. Configure a Grafana contact point and notification
policy to deliver them to email, Slack, or a webhook; no notification credentials ship with the project.

Set `OTEL_EXPORTER_OTLP_ENDPOINT` to use another OTLP/HTTP backend. `OTEL_TRACES_SAMPLING` controls
trace sampling (`1.0` locally, `0.1` in production by default).

## Storage and recovery

The storage health indicator reports total, usable, and used space. New ingestion returns **507
Insufficient Storage** at the critical free-space threshold rather than failing later inside a media
tool. Existing videos are not blocked from retrying.

Scheduled cleanup runs every hour after a one-minute startup delay. It removes temporary files older
than 24 hours and orphaned UUID video directories older than seven days. Active pipelines and renders
are excluded, non-UUID directories are ignored, and source videos, final clips, editor projects, and
uploaded assets are never automatically deleted. Use `DELETE /videos/{id}` to remove real video data.

| Environment variable | Default | Purpose |
|---|---|---|
| `STORAGE_WARNING_FREE_SPACE` | `2GB` | Warning threshold exposed through health and metrics |
| `STORAGE_CRITICAL_FREE_SPACE` | `1GB` | Critical health threshold and ingestion guard |
| `STORAGE_CLEANUP_ENABLED` | `true` | Enable scheduled temporary/orphan cleanup |
| `STORAGE_CLEANUP_INTERVAL` | `1h` | Delay between cleanup runs |
| `STORAGE_TEMPORARY_MAX_AGE` | `24h` | Minimum age before temporary files are removed |
| `STORAGE_ORPHAN_MAX_AGE` | `7d` | Minimum age before orphaned UUID directories are removed |

On startup, unfinished pipelines resume from committed artifacts. Interrupted editor exports and
designed edits become retryable without deleting successful earlier exports.

## Explore the project

- [Architecture](docs/ARCHITECTURE.md) — pipeline, storage, rendering, and recovery
- [Designed edits](docs/DESIGNED-EDITS.md) — shot planning and visual composition
- [Calculations](docs/CALCULATIONS.md) — scoring, timing, cropping, and layout details
- [Decisions](docs/DECISIONS.md) — architecture decision records
- [Modules](docs/MODULES.md) — package-by-package guide
- [Tools](docs/TOOLS.md) — yt-dlp, FFmpeg, Whisper, and ProcessRunner

## License

Apache 2.0. See [LICENSE](LICENSE).
