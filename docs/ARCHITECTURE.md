# Kirinuki — Architecture

> Long-form → short-form clip pipeline. Submit a YouTube URL; get back vertical clips of the strongest
> moments, each with per-platform copy, parked for human review. **Publishing is optional** — the core
> value is clip discovery and quality.

**Status: as-built.** M1–M6 ship; channel auto-ingest is not started. OCR is deliberately out of scope.
Anything below marked *(not built)* is design intent, not code.

Four decisions define the shape:

1. **Source: YouTube** — the creator submits a video URL; **yt-dlp** pulls it (ADR-0003).
2. **Orchestration: Spring-native** — a `PipelineOrchestrator` `@Service` drives the pipeline; no
   external workflow engine.
3. **Storage: local filesystem** — a directory per video is the blackboard and the source of truth.
4. **Inference: local** — nothing leaves the box (amended: the LLM
   is reached over an OpenAI-compatible endpoint, which Ollama serves at `:11434/v1`).

---

## Design principles

1. **Each ingested video is a long-running workflow.** It pauses indefinitely at human review.
2. **The filesystem is the source of truth; Postgres holds status and pointers.** If an artifact exists
   on disk, that stage is done — the database is a projection, not the authority on work completed.
3. **Every stage is idempotent, keyed by its artifact.** Skip-if-artifact-exists *is* the resume
   mechanism. There is no separate checkpoint table.
4. **AI is one service among many.** Deterministic media work does most of the job; the model is
   invoked only where judgement is required, and it never drives control flow.

---

## System shape

Strip the vocabulary and this is **a Spring-native orchestrator coordinating deterministic media
processing and local inference**. One `@Service` manages the long-running workflow, its retries, its
parallelism and its human pause. FFmpeg and Whisper transform media. The filesystem is the shared
blackboard every stage reads from and writes to. The model is consulted twice — once for judgement
(which moments), once for copy (what to say about them) — and never for control flow.

The consequence worth naming: adding a platform, a model, or an analysis stage is *adding one stage to
the orchestrator*, not redesigning the system.

```mermaid
flowchart TD
    UI["Thymeleaf dashboard<br/>videos · processing · review"]
    API["Spring Boot 4 REST API"]
    ORCH["PipelineOrchestrator<br/>@Service · virtual-thread fan-out"]
    PG[("PostgreSQL<br/>status · clip reviews")]
    FS[("Local filesystem<br/>kirinuki.storage.root")]
    PR["ProcessRunner<br/>timeout · stream drain · descendant kill"]
    YT["yt-dlp"]
    FF["FFmpeg"]
    ASR["whisper-ctranslate2"]
    LLM["Chat model<br/>OpenAI-compatible endpoint"]
    OTEL["OTLP → grafana/otel-lgtm"]

    UI --> API
    API --> PG
    API --> FS
    API --> ORCH
    ORCH --> PG
    ORCH --> FS
    ORCH --> PR
    ORCH -->|Spring AI ChatClient| LLM
    PR --> YT & FF & ASR
    YT & FF & ASR --> FS
    ORCH -.observations.-> OTEL
    API -.observations.-> OTEL
```

### Component inventory

| Component | Role | Built? |
|---|---|---|
| **Thymeleaf dashboard** | Submit a URL, watch progress, review/edit/approve/download clips | ✅ |
| **Spring Boot 4 REST API** (Framework 7) | REST surface, business logic, hosts the orchestrator | ✅ |
| **`PipelineOrchestrator`** | The state machine: Postgres-authoritative status, virtual-thread fan-out, artifact-keyed resume, startup recovery | ✅ |
| **Spring AI** (`ChatClient`, structured output) | Scoring and content generation over an OpenAI-compatible endpoint | ✅ |
| **PostgreSQL** + Flyway | Accounts, memberships, invitations, hashed lifecycle tokens, MFA recovery, throttles, workspace-owned media and editor state | ✅ |
| **Local filesystem** | The blackboard: source, audio, transcript, features, candidates, scores, clips | ✅ |
| **`ProcessRunner`** | Every external binary: virtual-thread stream drains, per-tool timeout, descendant kill | ✅ |
| **yt-dlp** · **FFmpeg** · **whisper-ctranslate2** | Acquisition, media transforms, ASR — external pinned binaries | ✅ |
| **OpenTelemetry** (Micrometer → OTLP) | One trace per video; timer metrics per stage and tool | ✅ |
| **Docker Compose** | Postgres + `grafana/otel-lgtm` for local infra | ✅ |
| **GitHub Actions** | CI: test → build | ✅ |
| **OpenCV visual analysis** | Face/speaker regions, mouth motion, screen-share regions, transitions | ✅ |
| **OCR service** | Text extraction; screen/code analysis uses deterministic visual features instead | Out of scope |
| **Spring Security** | Form sessions, HTTP Basic for non-MFA API clients, CSRF, verification/reset, TOTP MFA, persistent throttling and workspace isolation | ✅ |
| **YouTube Data API** | Detect new uploads on a connected channel — *detection only*, yt-dlp still downloads (ADR-0004) | ☐ M5 |
| **Publishing integrations** | YouTube · LinkedIn · TikTok · X · Instagram — workspace OAuth, upload, metadata, scheduling and durable retry | ✅ |

**Deliberately absent:** a message broker (artifact-keyed stages already give resume and independent
retry) and a vector store / RAG layer (there is no retrieval requirement). Either can be added later
against a concrete need.

### Designed now, built later

- **Series packaging** (M7) — group clips into an ordered, themed release ("Part 1/2/3"): deterministic
  clustering plus the model for naming and ordering.
- **Analytics learning loop** (M8) — pull per-post performance, recommend what to make next, and feed
  priors back into scoring. This is what turns the one-way pipeline into a closed loop.
---

## The orchestrator in one page

`PipelineOrchestrator` holds `List<PipelineStage>` grouped by status, and nothing else. Every stage
implements three methods:

```java
public interface PipelineStage {
    PipelineStatus status();   // the status this stage runs at
    String artifact();         // the file that proves it finished
    void run(Video video);     // do the work, writing to the .part path
}
```

`advance(videoId)` loops: look up the stages for the video's current status, run them, move the status
to `next()`, repeat until a status has no stages. Then it stops and logs where it parked.

**Three mechanisms carry all the durability:**

**Artifact commit.** A stage writes to `{artifact}.part` — the marker goes *before* the extension
(`audio.part.wav`) because ffmpeg and yt-dlp both infer the container from the suffix. The orchestrator
atomically renames it on success and deletes it on failure. DownloadStage is the exception: it keeps
partial downloads so yt-dlp can resume them after a timeout or cancellation. After the source commits,
DownloadStage removes obsolete per-stream partials left by earlier format selections. A killed subprocess
never leaves a truncated file at the committed path that `exists()` would trust.

**Fan-out.** Stages sharing a status run on virtual threads. If several fail, the first is thrown and
the rest attached with `addSuppressed`, so a log line shows every failure rather than whichever
finished last.

**Recovery.** On `ApplicationReadyEvent`, `PipelineRecovery` queries Postgres for videos in resumable
statuses and re-drives them. It does not consult artifacts — idempotency lives in the orchestrator's skip
check, so re-driving a nearly-finished video costs one `exists()` call per completed stage. Recovery starts
and failures are counted separately; one failed video does not prevent the others from being recovered.

`startAsync` guards with an in-memory `Set<UUID>`, so a double-submit is a no-op **within one JVM**.
That guard does not survive a restart and does not span instances.

---

## Pipeline stages — what each one does and what it emits

Four extractors share `FEATURE_EXTRACTION` and fan out. Visual extraction is enabled by default and can
be disabled with `kirinuki.pipeline.visual.enabled=false`. The orchestrator joins every enabled extractor
before advancing, and startup recovery skips artifacts already committed.

```mermaid
flowchart TD
    A["DownloadStage<br/><i>DOWNLOADING</i>"] --> B["MediaPreparationStage<br/><i>MEDIA_PREPARATION</i>"]
    B --> C{"FEATURE_EXTRACTION<br/>fan-out"}
    C --> D1["TranscriptionStage"]
    C --> D2["SceneExtractionStage"]
    C --> D3["AudioExtractionStage"]
    C --> D4["VisualFeatureExtractionStage"]
    D1 & D2 & D3 & D4 --> S{"SCENE_ANALYSIS<br/>fan-out"}
    S --> S1["SceneAnalysisStage"]
    S --> S2["SpeakerDiarizationStage"]
    S1 & S2 --> E["CandidateGenerationStage<br/><i>CANDIDATE_GENERATION</i>"]
    E --> F["ScoreCandidatesStage<br/><i>AI_ANALYSIS</i>"]
    F --> G["RenderClipsStage<br/><i>CLIP_RENDERING</i>"]
    G --> H["ContentGenerationStage<br/><i>CONTENT_GENERATION</i>"]
    H --> I["READY_FOR_REVIEW<br/>parks here"]
```

### 1. DownloadStage — `DOWNLOADING` → `source.mp4`

Runs yt-dlp twice: `--dump-json --no-playlist` first to read metadata (title, duration, uploader,
YouTube id) into the `video` row, then downloads separate adaptive streams and merges them to MP4. The
format chain caps height at 1080p and prefers H.264 before falling back to other MP4 codecs. `--continue`
resumes partial streams; structured progress lines feed the dashboard, and cancellation stops the
subprocess without triggering the single automatic retry.

**Output:** `source.mp4` — the muxed source at up to 1080p.

> No `@ConcurrencyLimit`, unlike every other stage. N concurrent submissions start N downloads.

### 2. MediaPreparationStage — `MEDIA_PREPARATION` → `audio.wav`

One ffmpeg pass: `-vn -ac 1 -ar 16000 -c:a pcm_s16le`. Mono 16 kHz PCM, because that is exactly what
Whisper wants — handing it anything else just makes it resample internally.

**Output:** `audio.wav` — mono, 16 kHz, signed 16-bit PCM.

### 3a. TranscriptionStage — `FEATURE_EXTRACTION` → `transcript.json`

`whisper-ctranslate2 --word_timestamps True --output_format json`. Word-level timestamps are not a
nicety: every later boundary decision (candidate windows, snap-to-silence, caption timing) is expressed
in word indices, so a segment-level transcript would collapse the whole downstream design.

**Output:** `transcript.json` → `List<Word>` of `{text, start, end}`, seconds as doubles.

### 3b. SceneExtractionStage — `FEATURE_EXTRACTION` → `scenes.json`

`-vf select='gt(scene,0.4)',metadata=print:file=-` and parse the printed timestamps. ffmpeg's own scene
score, no library.

**Output:** `scenes.json` → `List<Double>`, the timestamp of each detected cut.

### 3c. AudioExtractionStage — `FEATURE_EXTRACTION` → `audio-features.json`

`-af silencedetect=noise=-30dB:d=0.5` over `audio.wav`.

**Output:** `audio-features.json` → `{silences: [{start, end}]}`.

### 3d. VisualFeatureExtractionStage — `FEATURE_EXTRACTION` → `visual-features.json`

Enabled by default. In-process JavaCV (OpenCV) runs the SSD `res10_300x300` face detector on frames sampled
every `visual.sample-interval`, associates detections into stable tracks, and records per-sample mouth-region
motion. `ScreenAnalyzer` independently samples frames on `screen.interval`, detects screen/code-like regions,
marks whether each frame contains screen-share content, and records pixel changes plus screen-share entry/exit
transitions. Both use the same ffmpeg binary as the other media stages for AV1-safe frame decoding.

**Output:** `visual-features.json` → `{faces, screen, transitions}`. `faces` contains frame dimensions and
timestamped tracks in source pixels. `screen.samples` contains `{t, screenRegion, screenShare, code}` entries;
`screenChanges` and top-level `transitions` carry timestamps. Scoring, diarization, scene analysis and rendering
read this artifact through `VisualFeaturesReader`, which falls back to legacy `faces.json` and
`screen-analysis.json` for existing videos.

OCR/Tesseract is deliberately out of scope. Screen/code classification uses deterministic edge and motion
signals rather than extracted text.

### 4. CandidateGenerationStage — `CANDIDATE_GENERATION` → `candidates.json`

Deterministic, no model. Reads transcript and silence artifacts, splits the word stream at terminal punctuation and
reliable silence midpoints, then grows overlapping windows from sentence starts. Visual scene cuts never create spoken
boundaries. When punctuation is available, both window variants end at complete sentences even if that requires passing
the preferred maximum; pauses are the fallback for unpunctuated speech. Silence intervals containing transcribed speech
are ignored. If groups exceed `max-candidates` (40), timeline buckets retain the group with the best local opening,
concreteness and ending signals from each bucket. The cap exists because scoring cost is linear in candidates and
unbounded input means hours of inference.

**Output:** `candidates.json` → `List<Candidate>` of
`{id, start, end, firstWordIndex, lastWordIndex, text}`.

### 5. ScoreCandidatesStage — `AI_ANALYSIS` → `scored.json` + `score-audit.json`

**One independent LLM call per candidate** via `ChatClient.entity(CandidateScore.class)`, at
`scoring.temperature: 0.0` so runs are comparable. The system prompt carries a 1–10 calibration scale
and three few-shot examples (weak / solid / strong) — without them a small model rates everything 5.
Feature availability distinguishes missing analysis from measured zeroes; feature units are explicit, and
code presence comes from samples inside the candidate window.

The model returns **sub-scores only**; it never returns an overall score. `CandidateScorer` clamps each
to 0–10, then computes:

```
weighted     = 3·hook + 2·educationalValue + 1·emotion + 3·virality      (max 10 · 9 = 90)
overallScore = round(100 · weighted / (10 · total))                      → 0 … 100
```

Weighted scoring therefore stays explainable and retunable in config without re-prompting. Candidates below
`min-score` are dropped, overlapping windows sharing more than 50% of the shorter one are deduped, and at
most `2 · top-clips` enter one comparative rerank call. The reranker compares complete transcripts and returns
candidate ids in publication order; invalid or failed responses fall back to weighted order. The first
`top-clips` (8) survive. A failed independent call skips that one candidate; every candidate failing throws.

**Output:** `scored.json` → final reranked `List<ScoredCandidate>` for rendering. `score-audit.json` contains
every successfully scored candidate in weighted order, including filtered and overlapping candidates.

### 6. RenderClipsStage — `CLIP_RENDERING` → `clips.json` + `clips/`

Three deterministic steps per clip.

**Boundary refinement** (`BoundaryRefiner`) snaps each start/end to a nearby silence or scene cut within
`snap-tolerance` (1200ms), then applies `lead-in` (400ms) and `tail` (600ms) so a clip does not open
mid-syllable.

**Subtitle generation** (`SubtitleWriter`) emits ASS, grouping words `words-per-caption` (3) at a time,
rebasing timestamps onto the clip start.

**The ffmpeg filtergraph** produces 1080×1920 from a source that is usually a 16:9 screen-share:

```
[bg] scale→crop→boxblur=8:2 → the blurred backdrop filling the frame
[fg] scale to width·zoom, centre-crop → the real video, overlaid
     subtitles=clip-N.ass                → captions burned in
```

Centre-cropping alone was tried and rejected: on a screen-share it slices code in half. `render.zoom`
trades dead space against cropped edges.

**Active-speaker reframing** (`render.framing=active-speaker`, using visual face tracks) picks the clip's
dominant speaker — for up to four speakers. It gathers every face sample overlapping the clip (across
all tracks, so track fragmentation is irrelevant), clusters them spatially, and scores each cluster by
mouth-region motion during the clip's speech. The winning cluster's centroid and face size size the
crop: `[fg]crop=W:H:X:Y` around the face (sized by `render.reframe.margin` / `aspect`, clamped to the
frame), scaled to width·zoom, over the blurred backdrop. Deterministic, no per-moment panning; if visual
extraction is disabled or finds no faces it falls back to the default layout.

**Output:** `clips/clip-{n}.mp4` and `clips/clip-{n}.ass`, plus `clips.json` →
`List<Clip>` of `{index, start, end, overallScore, reason, video}`.

> Clip mp4s are written directly, not through the `.part` commit scheme — a killed render can leave a
> truncated mp4 that the skip check trusts.

### 7. ContentGenerationStage — `CONTENT_GENERATION` → `content.json`

One LLM call per clip at `content.temperature: 0.7` (higher than scoring — copy wants variety, ranking
wants determinism), asking for a summary, keywords, tags, and a variant per suggested platform.

A failed call writes a **blank entry carrying the clip's platform list**, never nothing. `ReviewService`
seeds review rows from this file, so a missing entry would make a rendered clip permanently invisible in
the dashboard. Every clip failing throws.

**Output:** `content.json` → `List<ClipContent>` of
`{clipIndex, summary, keywords, tags, platforms:[...]}`. Each platform entry has a `shape` and its own fields:
X tweet/thread/hashtags, YouTube title/description/SEO tags, LinkedIn post/carousel hook/hashtags/CTA, and
TikTok-shaped caption/hook/hashtags for TikTok, Reels and Instagram.

### 8. Review — `READY_FOR_REVIEW`, and the pipeline stops

`READY_FOR_REVIEW` is **not** resumable, so recovery leaves it alone and it parks indefinitely. On first
read, `ReviewService` seeds one `clip_review` row per clip from `content.json`; from then on that table
is the source of truth for edits and decisions, and `content.json` is only the seed. Seeding tolerates
losing a race — two first loads both insert, and the loser falls through to reading what the winner
wrote rather than dying on the unique `(video_id, clip_index)` index.

Edits are guarded by `@Version`. The version travels out on the response and back on the edit request,
so the service edits against the version the client was *holding*, not against a fresh read — otherwise
a form left open for minutes would still overwrite whatever landed in between. A mismatch is a `409`,
not a `500`. `regenerate` deliberately runs outside a transaction: it makes N model calls between the
read and the write, and `merge()` checks the version without pinning a connection for minutes.

Approving the video moves it to `READY_TO_PUBLISH`. `PublishStage` copies the approved, current-revision
clips locally and queues social jobs only for workspace connections whose auto-publish flag is enabled. The
video then reaches `PUBLISHED`; each external destination keeps its own job status independently.

### 9. Finishing editor — versioned clip projects

The review dashboard links each designed clip to `/videos/{videoId}/clips/{clipIndex}/editor`. The
Thymeleaf shell and vanilla JavaScript workspace provide a shot list, lightweight source preview,
contextual inspector and timeline with trimming, splitting, duplication, deletion and drag reordering.
Caption cues and styling, normalized crops, speaker layouts, uploaded B-roll and audio settings are
editable without rerendering after every interaction. Caption appearance supports reusable presets,
uploaded TTF/OTF assets, weight, color, outline, shadow and background-box settings. `FrameComposer`
provides project-level landscape framing defaults with per-shot overrides: auto, smart crop, blurred
fill, brand background, split layout, fit and manual crop. Auto preserves code and screen-share footage
instead of cropping it, and only uses face tracks for reliable speaker crops.

`EditorProjectService` stores a JSON `ProjectDocument` in `clip_project`. Every autosave atomically
increments its document revision and writes a restorable `project_revision`; stale saves return `409`.
Unlike `clip_review`, render-status updates do not advance the document revision, so background status
changes do not invalidate an open editor. The browser also keeps an in-memory undo/redo stack.

Each `Shot` has independent timeline `in`/`out` and `sourceIn` values. All source-aware layouts and the
mixer use `sourceIn`, while concatenation uses timeline positions. The mixer slices source audio per
shot, so reordering and duplication preserve matching sound; optional uploaded music loops beneath the
voice track. Caption cues use absolute source timestamps and are rebased into each rendered segment.

Rendering runs on a virtual thread behind a single-render semaphore. Revision N writes
`editor/clip-{n}/render-N.mp4` through a temporary MP4 and atomic rename. Earlier exports remain
available, and editing while a render runs leaves the completed older export intact while marking the
current project as a draft. `active_render_revision` identifies incomplete work; `EditorRenderRecovery`
marks interrupted jobs retryable at startup and removes only their temporary artifacts. `DesignedEditRecovery`
applies the same restart guarantee to automatic designed edits: queued/rendering rows become retryable and
their untrusted partial output is removed. The original `edit-plans.json` and project history are unchanged.

Caption cues are rebased and burned into source, B-roll, kinetic and designed-card segments. Uploaded video
B-roll plays in the draft preview with source narration. `EditorExportService` selects only a ready export
matching the current project revision for publishing; stale, failed, missing or in-progress exports fail with
an actionable message rather than silently publishing an older video.

### 10. Social connections and publishing

Owners connect YouTube, TikTok, LinkedIn, X and Instagram at `/connections/social`. OAuth state is bound to the
session, workspace and a ten-minute expiry; X also uses PKCE. Access and refresh tokens are encrypted with a
deployment-provided AES-256-GCM key. Auto-publish is disabled per connection by default. Disconnecting preserves
job history and nulls the credential reference, preventing further use.

Approved clips expose immediate and scheduled publishing in the dashboard. `PublishableClipFactory` is shared by
local and social flows and calls `EditorExportService.currentForPublish`, so only the original or the successful
export matching the current revision is eligible. `PublishJobService` snapshots content and source into a unique
per-clip/platform `social_publish_job`. `SocialPostService` claims queued jobs atomically and executes them on
virtual threads. Transient HTTP/network failures receive bounded exponential backoff; permanent failures retain
an actionable error. Queued jobs can be cancelled, failed jobs retried, and stale processing jobs recovered.
Provider ids, URLs and outcomes are visible per clip and never gate local downloads or other destinations.

YouTube and TikTok upload directly, LinkedIn finalizes video parts before creating a post, and X uses chunked
v2 media upload before creating a post. Instagram creates a Reel from a job-specific public media URL, polls
processing and publishes the container. That URL requires public HTTPS `APP_BASE_URL`; the other providers do
not. Provider app review, scopes, quotas and paid API tiers remain external prerequisites.

---

## Status model

`video.status` is a `PipelineStatus` enum; `next()` is ordinal arithmetic, so **enum order is the
pipeline order** and inserting a constant mid-list changes the flow.

```mermaid
stateDiagram-v2
    [*] --> DOWNLOADING
    DOWNLOADING --> MEDIA_PREPARATION
    MEDIA_PREPARATION --> FEATURE_EXTRACTION
    FEATURE_EXTRACTION --> CANDIDATE_GENERATION
    CANDIDATE_GENERATION --> AI_ANALYSIS
    AI_ANALYSIS --> CLIP_RENDERING
    CLIP_RENDERING --> CONTENT_GENERATION
    CONTENT_GENERATION --> READY_FOR_REVIEW
    READY_FOR_REVIEW --> READY_TO_PUBLISH: creator approves
    READY_TO_PUBLISH --> PUBLISHED: local assets ready + automatic social jobs queued
    PUBLISHED --> [*]
```

`resumable` decides what recovery re-drives: every status above is resumable **except**
`READY_FOR_REVIEW` and `PUBLISHED`, the two that wait on a human or are terminal.

`last_error` holds the failure message, truncated to 1024 chars. It is cleared whenever a video is
re-driven, and persisted immediately even when no stage runs.

---

## Storage layout

Rooted at `kirinuki.storage.root`, one directory per video. Artifact names are the constants in
`pipeline/Artifacts.java` — the filename *is* the completion marker, so these are API, not convention.

```
{kirinuki.storage.root}/{videoId}/
├── source.mp4              # DownloadStage
├── audio.wav               # MediaPreparationStage — mono 16kHz PCM
├── transcript.json         # TranscriptionStage    — List<Word>, word-level
├── scenes.json             # SceneExtractionStage  — List<Double>, cut timestamps
├── audio-features.json     # AudioExtractionStage  — {silences:[{start,end}]}
├── candidates.json         # CandidateGenerationStage — List<Candidate>
├── scored.json             # ScoreCandidatesStage  — final comparative ranking
├── score-audit.json        # ScoreCandidatesStage  — every independent weighted score
├── clips.json              # RenderClipsStage      — List<Clip>
├── content.json            # ContentGenerationStage — List<ClipContent>
└── clips/
    ├── clip-1.mp4
    ├── clip-1.ass
    └── ...
```

**Cleanup is deliberately conservative.** `StorageMaintenance` runs hourly after a one-minute startup
delay. It deletes temporary entries older than 24 hours and orphaned UUID video directories whose
newest file is older than seven days. Active pipelines, editor exports and designed renders are skipped;
non-UUID directories are ignored. Source videos, committed clips, editor projects, uploaded assets and
other real media are never automatically deleted. `DELETE /videos/{id}` remains the explicit way to
remove a video and all its stored data.

`StorageMonitor` exposes total, usable and used bytes plus warning/critical threshold gauges. Storage
health is down at the critical threshold, and new ingestion fails with `507 Insufficient Storage`
before yt-dlp is called. Existing videos can still be retried so an operator can finish in-flight work
after freeing space. Thresholds, cleanup intervals and age limits are configurable through the
`STORAGE_*` environment variables documented in the README.

---

## Interfaces

**REST** — `POST /videos` returns `202` at `DOWNLOADING`; the download is a stage, not a blocking call.
`GET /videos/{id}` carries `lastError`. `POST /videos/{id}/advance` re-drives (409 if not resumable).
`GET /videos/{id}/{transcript,candidates,scored,clips,content}` serve artifacts; `/clips/{index}` serves
the mp4. Review lives under `/videos/{id}/review`.

**Dashboard** — server-rendered **Thymeleaf**, not a SPA: `videos.html`, `processing.html` (live stage
progress plus a retry button when `lastError` is set), `dashboard.html` (per-clip player, transcript,
sub-score bars, edit/approve/reject/regenerate/download).

**Errors** — two advices, deliberately. `GlobalExceptionHandler` is scoped
`@RestControllerAdvice(annotations = RestController.class)` and returns RFC 9457 `ProblemDetail`;
`DashboardExceptionHandler` covers `DashboardController` and `EditorPageController` and renders
`dashboard-error.html`. A browser must never receive a raw ProblemDetail body. Both stay single-handler because `KirinukiException`
carries its own `HttpStatus` and title.

**Accounts** — `/signup` creates a BCrypt-hashed user, workspace and owner membership, then establishes a
server-side session. `/login` and `/logout` use Spring Security form authentication; existing API clients use
HTTP Basic. The landing page, account pages, static assets, health/info and error dispatch are public;
everything else requires authentication. Session-authenticated changes require CSRF; Basic API requests
bypass that browser requirement. HTML failures redirect to `/login`, and non-HTML failures receive `401`. Production cookies are secure, HttpOnly and SameSite=Lax.

`CurrentWorkspace` resolves the authenticated principal's single active workspace. `VideoService` scopes
every public video and artifact operation, and review, designed-edit and editor services enforce the same
boundary before accessing their own tables or files. Other workspaces receive `404`, and YouTube deduplication
uses `(workspace_id, youtube_id)`. `V9` migrates existing videos to a legacy workspace adopted only by the
first signup. Background pipelines, rendering and recovery deliberately use internal repository access.

**Observability** — stages and external tools are wrapped in Micrometer `Observation`s, so one video is
one trace: `kirinuki.pipeline` → `kirinuki.stage` → `kirinuki.tool` / `spring_ai chat_client`, exported
over OTLP to `grafana/otel-lgtm`. Stall, recovery and cleanup counters join storage capacity/threshold
gauges. `docker/grafana/provisioning/alerting/kirinuki.yml` provisions low-disk, pipeline/recovery-failure
and repeated-tool-failure alerts. Notification delivery is configured through Grafana contact points,
not hardcoded in the application.

---

## External tools

Every binary runs through `common/ProcessRunner`: virtual-thread stream drains (a full pipe buffer
deadlocks the child otherwise), a per-tool timeout, and descendant-kill on timeout. A missing binary
raises `ToolNotAvailableException`, which is deliberately **never retried** — retrying a binary that is
not installed just delays the same failure.

| Tool | Used by | Timeout |
|---|---|---|
| `yt-dlp` | DownloadStage | 60s metadata / 2h download |
| `ffmpeg` | audio extract, scene detect, silence detect, render | 30m |
| `whisper-ctranslate2` | TranscriptionStage | 2h |

---

## Known limitations

**Source resolution.** A 720p screen-share cropped to 9:16 yields 405×720 upscaled to 1080×1920. The
blurred-fill layout is the deterministic fallback; speaker and code-aware cropping exist, but low-resolution
sources still limit legibility. Screen classification is heuristic and needs real-video quality validation.

**External identity.** SSO is deliberately deferred; accounts use email/password authentication with optional
MFA. Local account-email logging must be replaced by SMTP for shared deployments.

**Unbounded downloads.** `DownloadStage` carries neither `@ConcurrencyLimit` nor `@Retryable`.

**`@ConcurrencyLimit(1)` is per bean-method**, so the four `FEATURE_EXTRACTION` stages run whisper and
multiple ffmpeg passes simultaneously. It serialises across videos, not within one.

---

## Open decisions

- **Per-role models** — which local LLM and ASR model; driven by the quality gate and VRAM budget.
- **Retention policy** — what "done" means for a processed video: keep clips and drop the source? TTL?
- **Message broker / vector store** — deliberately absent. The artifact-keyed stages already provide
  resume and independent retry, and there is no retrieval requirement. Add only on a concrete need.
