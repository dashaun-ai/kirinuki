# Kirinuki — project instructions

Long-form YouTube video → short-form clip pipeline. Storage, Postgres and ASR/ffmpeg are local; the
chat model is reached over an **OpenAI-compatible HTTP endpoint** (see *Inference* below). Read `docs/`
in order: PRD → FRD → ARCHITECTURE → DECISIONS.

## How we work

- I act as **senior engineer + product manager**: I own feature sequencing and reviews.
- **You research and implement** each feature; I review against the house conventions, then we proceed.
- **Tests are expected.** Unit tests beside the class, `*IntegrationTest` for anything crossing HTTP or
  the database. Integration tests run under failsafe (`verify`), not surefire (`test`).
- **No comments in the code.** Not even WHY comments, and no FRD/spec ids in comments.
- State the approach and let the user confirm before implementing non-trivial work. Name every new
  dependency and ask before adding it or any new abstraction.
- **Never start or stop the app** — I run it. Make the change and hand over the commands. Don't poll
  `GET /videos/{id}` in a loop either; it logs on every call and floods my console. Check the
  filesystem and Postgres directly instead.
- Verify with `clean compile`, not `compile` — an incremental build reports success against stale
  classes.
- **Never `git commit` or `git push`** unless I ask in that message. Draft the message; I commit.
  Never add a `Co-Authored-By: Claude` trailer.

## Current state

**M1–M6 are complete.** A YouTube URL goes in, finished vertical clips come out with per-platform content,
and the review dashboard edits, approves, schedules and publishes them to workspace-connected social accounts.

- Spring Boot 4.1.0 / Java 25, package `ai.dashaun.kirinuki`.
- Spine: `KirinukiApplication`, `config/` (`KirinukiStorageProperties`, `KirinukiYtDlpProperties`,
  `KirinukiPipelineProperties`, `KirinukiSocialProperties`), `storage/StorageService`, `common/` — base `KirinukiException` carries
  its `HttpStatus` + title, so each advice stays one handler method.
- Two exception advices: `common/GlobalExceptionHandler` is
  `@RestControllerAdvice(annotations = RestController.class)` and returns `ProblemDetail`;
  `dashboard/DashboardExceptionHandler` covers `DashboardController`, `EditorPageController` and
  `SocialConnectionController` and renders `dashboard-error.html`. A browser must never get a raw ProblemDetail body.
- `common/ProcessRunner` runs every external binary (yt-dlp, ffmpeg, whisper) with virtual-thread
  stream drains and a timeout. A missing binary throws `ToolNotAvailableException`, which is never
  retried.
- `pipeline/` — `PipelineOrchestrator` holds `List<PipelineStage>` and nothing else; each stage
  declares its artifact, status and `run(video)`. Skip-if-artifact-exists and status transitions live
  in one loop. Sibling stages sharing a status fan out on virtual threads; the first failure is thrown
  with the rest suppressed.
- `PipelineRecovery` re-drives on startup by filtering `PipelineStatus.isResumable()`. Idempotency
  comes from skip-if-artifact-exists inside the orchestrator, not from the recovery scan.
- Stages in order: `DownloadStage` → `MediaPreparationStage` →
  (`TranscriptionStage` ∥ `SceneExtractionStage` ∥ `AudioExtractionStage` ∥ `VisualFeatureExtractionStage`,
  all four on `FEATURE_EXTRACTION`) → (`SceneAnalysisStage` ∥ `SpeakerDiarizationStage`,
  both on `SCENE_ANALYSIS`) → `CandidateGenerationStage` →
  `ScoreCandidatesStage` → `RenderClipsStage` → `ContentGenerationStage` → `EditPlanningStage` → human review →
  `PublishStage`.
- Artifacts are written to a `.part` file and atomically committed by the orchestrator, so a killed
  subprocess never leaves a truncated file that `exists()` would trust. The marker goes **before** the
  extension (`audio.part.wav`) because ffmpeg and yt-dlp both derive the container from it.
- `POST /videos` returns `202` at `DOWNLOADING` in ~3s; the download is a pipeline stage.
  `GET /videos/{id}` carries `lastError`. `POST /videos/{id}/advance` re-drives (409 if not resumable).
  `DELETE /videos/{id}` removes database records and stored assets after commit (409 while in flight).
  `GET /videos/{id}/{transcript,candidates,scored,clips,content}` and `/clips/{index}` for the MP4.
- Review API under `/videos/{id}/review`: `GET`, `PUT /{clipIndex}`, `POST /{clipIndex}/{approve,
  reject,regenerate}`, `POST /approve`. Thymeleaf landing page at `/`, library at `/studio`, and review dashboard at `/videos/{id}/dashboard`.
- Candidates use overlapping sentence-aware windows, ignore speech-contaminated silence boundaries, and never use
  visual scene cuts as spoken-sentence boundaries. Punctuation-complete starts and endings take priority over pauses;
  pauses remain the fallback for unpunctuated speech. Timeline buckets retain the best local opening/completeness
  signals. Scoring makes one independent call per
  candidate via `ChatClient` (the model stays config, never in Java). The model returns sub-scores only;
  `overallScore` is a weighted sum computed in `CandidateScorer`, so scoring stays explainable and tunable via
  `scoring.weights`. Four dimensions — hook, educationalValue, emotion, virality. Per-candidate face, motion,
  code, scene-change, silence and speaker-count features carry availability flags and units; missing analysis
  is unavailable rather than measured zero, unreliable silence is ignored, and code is matched to timestamped
  screen samples. At most `2 · top-clips` distinct candidates enter one comparative rerank, with weighted-order
  fallback. `score-audit.json` retains every independent score; `scored.json` remains the rendering manifest.
- Content generation is per clip and must never drop one — a failed call writes a blank `ClipContent`
  carrying the clip's suggested platforms, because `ReviewService` seeds review rows from
  `content.json` and a missing entry makes a rendered clip invisible forever.
- Migrations run from `V1__video.sql` through `V11__social_publishing.sql`. Video deletion cascades
  through reviews, designed edits, clip projects, project revisions and social jobs. Later feature tables get `V<n>__`.
- `account/` owns signup, BCrypt password hashing, session principals, hashed single-use lifecycle/invite
  tokens, persistent auth throttles, TOTP MFA and recovery codes, and workspace invitations/switching.
  External SSO is deferred. The first account adopts the migrated legacy workspace; later accounts create
  independent workspaces. `AppUser.activeWorkspaceId` selects the
  current workspace, and password resets rotate `securityStamp` to invalidate existing sessions. All public
  video/artifact/review/editor paths enforce the authenticated workspace at the service layer. Background
  pipeline/render/recovery code stays internal and does not depend on a request security context.
  MFA-enabled accounts cannot use HTTP Basic. Local account mail is logged; production uses SMTP.
- Publication API under `/videos/{id}/publications`: `GET`, `POST /{clipIndex}` with `{platform, scheduledAt}`,
  `POST /jobs/{jobId}/retry`, `DELETE /jobs/{jobId}`. Owners alone manage OAuth connections. Public
  `/public/media/{jobId}/{token}` serves only active Instagram jobs with the exact encrypted random token.
- Observability: stages and external tools are wrapped in Micrometer `Observation`s, so a video is one
  trace (`kirinuki.pipeline` → `kirinuki.stage` → `kirinuki.tool` / `spring_ai chat_client`) with
  timer metrics per stage and tool. Spring AI also emits `gen_ai_*` token and latency metrics.
  `StorageMonitor` exports capacity and threshold gauges and rejects ingestion at the critical
  free-space threshold. `StorageMaintenance` runs hourly, cleaning only expired temporary entries and
  orphaned UUID directories while excluding active pipelines/renders; real media and editor assets are
  never automatically deleted. Grafana alert rules are provisioned from
  `docker/grafana/provisioning/alerting/kirinuki.yml`.

## Inference

The app talks to an **OpenAI-compatible endpoint** via `spring-ai-starter-model-openai`. There are no
credentials in the repo — `OPENAI_BASE_URL` and `OPENAI_API_KEY` have no defaults, so a missing one
fails at startup rather than silently reaching a hardcoded host. `CHAT_MODEL` defaults to
`llama4:latest`. Copy `.envrc.example` to `.envrc` and fill it in.

> **ADR-0001 still holds.** Ollama serves an OpenAI-compatible API at `:11434/v1`, so a local
> deployment satisfies it exactly as before — the client stopped being provider-specific, the hosting
> decision did not change. The corollary matters: pointing `OPENAI_BASE_URL` at a hosted gateway
> *would* violate ADR-0001, because transcripts then leave the box, and nothing in the code stops you.
> See the 2026-08-26 amendment in `docs/DECISIONS.md`.

## Hardware

**This laptop is CPU-only, 12 cores, 38GB, often on battery. The client's box has a 24GB 4090 + 32GB
5090** — size GPU config for the 4090 so it fits both. Local runs prove the pipeline works; judge clip
quality only on the GPU box.

If the endpoint is ever pointed back at a local Ollama, two numbers matter and cost hours to rediscover:
`num-predict` **must** be bounded, or a rambling reply runs to the context limit and costs minutes per
call; and `num-thread` belongs at 6 of 12 so the IDE and Docker stay usable. Scoring a 14-minute video
(28 candidates) took ~30 min on 6 CPU threads. Rendering is ~1.8x realtime.

## Infra

`docker-compose.yml` = Postgres 17-alpine + `grafana/otel-lgtm` (tag **not** pinned). No `Dockerfile`
in git — it is untracked, because ctranslate2 ships no musl wheels so an Alpine runtime cannot host the
ASR binary. **M5 account security is built:** form sessions, HTTP Basic for non-MFA API clients, CSRF,
email lifecycle, MFA, invitations, and workspace-scoped media/review/editor access. Channel
auto-ingest is still pending.

`docs/*.md` and this file are tracked. Runtime junk at the repo root (`*.log`, `*.pid`) is
gitignored; still prefer `git add -u` plus explicit paths over `git add -A`.

## Next feature

M1–M6 are shipped. Next is channel auto-ingest, followed by series packaging and the analytics learning loop.

- **M3 — full analysis**: transcript, scenes, audio and visual features fan out on virtual threads.
  `visual-features.json` contains timestamped face tracks, per-frame screen regions, screen-share state and
  transitions. OCR/Tesseract is deliberately out of scope; OpenCV is already provided by JavaCV.
- **M5 — accounts**: signup/login/logout, recovery, verification, MFA, invitations and workspace switching
  are built. Every account has a persisted active workspace. External SSO remains deferred.

Content uses platform-shaped variants for X, YouTube, LinkedIn and TikTok/Reels/Instagram.
`PlatformVariantDeserializer` also reads the legacy generic `(platform, title, caption, hashtags,
callToAction)` JSON so existing videos remain editable without regeneration.

Known limitation regardless: the source is a 720p screen-share, so a 9:16 crop gives 405×720 upscaled
to 1080×1920. Centre-cropping slices code in half (proven), so the renderer uses a blurred fill with
the video occupying ~40% of the frame. `render.zoom` trades dead space for cropped edges.

Publishing is **M6 and built**. `/connections/social` manages workspace-owned OAuth connections. Access and
refresh tokens are AES-GCM encrypted with `SOCIAL_TOKEN_ENCRYPTION_KEY`; auto-publish is off per connection.
`PublishStage` copies approved current-revision clips locally and queues automatic jobs. `publish/` supports
YouTube, TikTok, LinkedIn, X and Instagram with immediate/scheduled jobs, bounded transient retry, cancellation,
restart recovery and persisted post ids/URLs/errors. Each video/clip/platform has one durable job. Instagram
requires a professional account and public HTTPS `APP_BASE_URL` for its job-scoped media download. Provider
failures do not roll back local clips or other destinations.

The finishing editor lives at `/videos/{videoId}/clips/{clipIndex}/editor`. `editor/` owns the versioned
`ProjectDocument`, atomic autosave revisions, assets and background exports. Shots separate timeline timing
from `sourceIn`; never collapse those values, because reordering and duplication rely on the distinction.
The original designed-edit plan is read-only input, and each rendered project revision gets its own MP4.
`EditorExportService` lets publishing use only a ready export matching the current revision; never silently
publish an older render after newer edits. `active_render_revision` and `EditorRenderRecovery` make interrupted
jobs retryable while preserving successful exports. `DesignedEditRecovery` likewise marks interrupted automatic
renders as failed/retryable and removes only their untrusted output. Captions must apply to every segment type, and uploaded
video B-roll must remain playable in the draft preview. `FrameComposer` owns project-default and per-shot
landscape framing; code and screen share must not be aggressively cropped. Caption font uploads are editor
assets (TTF/OTF), resolved by `EditorProjectService` and supplied to FFmpeg by `SubtitleWriter.filter`.
Automatic edit plans never force an outro. `+ Outro` appends one customizable 2.5-second card after the complete source;
its text and duration are editable, export duration grows accordingly, and its audio is silent unless music is configured.

## Key decisions (see docs/DECISIONS.md)

- ADR-0001: inference is fully local (local ASR/OCR/audio/visual; LLM over a local OpenAI-compatible
  endpoint). Amended 2026-08-26 for the transport change — the hosting decision is unchanged.
- ADR-0002: no Temporal — Spring-native `PipelineOrchestrator` (Postgres-authoritative status,
  `@Retryable`, virtual threads, skip-if-artifact-exists resume).
- ADR-0003: YouTube ingest via yt-dlp (external pinned binary; Data API can't download).
- ADR-0004: channel auto-monitoring polls the uploads playlist (Data API detects, yt-dlp downloads);
  WebSub push deferred.
- ADR-0006: browser sessions + HTTP Basic API auth, with workspace ownership enforced in services.
- ADR-0008: encrypted workspace OAuth + durable per-platform social jobs; no new publishing dependency.
- Undrafted (ADR-0005): ASR as a long-lived local service rather than a per-invocation subprocess, so
  the model stays warm. Local-only either way; this is cold vs warm, not hosted vs local.

## Run

```bash
docker compose up -d                                # Postgres + Grafana LGTM
cp .envrc.example .envrc && direnv allow            # provider credentials are required
./mvnw spring-boot:run                              # :8080, `deepseek` profile by default
SPRING_PROFILES_ACTIVE=gpu ./mvnw spring-boot:run   # on the GPU box
./mvnw clean verify                                 # unit + integration suite (needs Docker)
```

Landing page is `/`, library is `/studio`, health is `/actuator/health`, Grafana is on **`:3001`** (mapped from the container's
3000). `yt-dlp`, `ffmpeg` and `whisper-ctranslate2` must be on PATH
(`pipx install yt-dlp whisper-ctranslate2`).
