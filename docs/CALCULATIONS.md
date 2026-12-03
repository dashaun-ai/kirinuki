# Kirinuki — Calculations & Math Reference

Every number the pipeline computes, why it exists, and an honest verdict on whether it earns its
complexity. Guiding principle: this box is **CPU-only** and the LLM scoring call is the bottleneck
(~1 min/candidate), so the maths exists to do two things — **produce explainable, tunable rankings**
and **spend as few scoring calls as possible**. Anything beyond that is suspect.

Ordered by pipeline stage: candidate generation → scoring → rendering.

---

## 1. Candidate generation (`CandidateGenerator`)

Turns a flat word list into a handful of time windows worth scoring.

### 1.1 Sentence and pause splitting
A word ends a sentence if it ends in `.`, `?`, or `!`. Reliable silences also create potential segments for
unpunctuated speech, but visual scene cuts never create spoken-sentence boundaries. When terminal punctuation exists,
candidate starts follow a completed sentence and candidate ends extend to the next completed sentence. Internal pauses
cannot truncate a punctuated thought. Pauses remain the fallback where no sentence ending is available.

### 1.2 Overlapping windows into groups
Config: `min = 20s`, `max = 60s` (`candidates.min/maxDuration`).

For every valid segment index `start` that still has at least `min` remaining:
```
shortEnd = first complete sentence where sentence.end − start.start ≥ min
longEnd  = last complete sentence where sentence.end − start.start ≤ max
emit group(start, shortEnd, longEnd), then advance to the next valid start
```
Each group emits a **short** window (just past 20s) and a **long** window (as much as fits under 60s).
A sentence may extend beyond the preferred maximum rather than being cut in half. Two lengths let the ranker prefer the
tighter or more complete framing of the same moment. Windows may overlap, so a strong opening is not discarded merely
because it sits inside an earlier window. Silence intervals containing transcribed word midpoints are ignored.

**Why necessary:** short-form platforms want 20–60s. Starting at every valid sentence gives the scorer
access to clean openings and complete setup/payoff sequences instead of arbitrary block boundaries.

### 1.3 Timeline-balanced shortlisting (`shortlist`)
Config: `maxCandidates = 40`.
```
groupLimit = max(1, maxCandidates / 2)          = 20      (÷2 because each group emits up to 2 windows)
step       = groups.size() / groupLimit
bucket i   = groups[floor(i · step) … floor((i + 1) · step))
keep the group with the highest local boundary quality in each bucket
```
Local quality is deterministic and cheap: it rewards complete endings, early questions, numbers and concrete
explanation markers, and penalizes filler openings and continuation-word endings. Ties keep the earlier group.
It only chooses which windows reach the model; it does not assign a publication score.

**Why necessary:** this is pure **cost control**, while avoiding the old first-window-in-bucket choice.
40 candidates ≈ 40 independent scoring calls plus at most one comparative rerank. Without the cap, a long
video would be hours of inference. Timeline buckets preserve video-wide coverage.

---

## 2. Scoring (`CandidateScorer`, `CandidateScore`)

The model returns four sub-scores; we compute the weighted scores. The model **never** returns an overall
score — that is ours, so scoring stays explainable and tunable.

### 2.1 Feature availability and candidate windows
Visual, audio and speaker features carry independent availability flags. Missing artifacts are unavailable,
not measured zeroes, and the prompt tells the model not to penalize them. A silence ratio above 0.95 on a
candidate with a transcript is marked unreliable. Code detection is stored per screen sample and matched to
the candidate window rather than copied from the video-wide flag. The prompt defines every feature's units.

### 2.2 Clamp sub-scores
```
clamp(v) = max(0, min(10, v))          each of hook / educationalValue / emotion / virality
```
**Why necessary:** the LLM occasionally returns 11 or −1. Clamping keeps every dimension in the promised
0–10 range so the weighted sum can't blow past 100.

### 2.3 Weighted overall score
Config weights: `hook 3, educationalValue 2, emotion 1, virality 3` → `total = 9`.
```
weighted     = 3·hook + 2·edu + 1·emo + 3·vir                   (max = 10 · total = 90)
overallScore = round( 100 · weighted / (10 · total) )           → 0 … 100
```
The `10` is the max sub-score. So `overallScore` is **the percentage of the best achievable weighted
score**. The normalisation is what lets you retune weights *without* rescaling `minScore` or breaking the
0–100 axis — which is exactly what happened when visual interest was dropped: the denominator fell from
100 to 90, so the same sub-scores now yield a score ~11% higher and `minScore: 50` admits more clips than
it used to.

**Why necessary:** hook and virality matter 3× more than emotion for short-form. Encoding that as tunable
weights (not baked into the prompt) means you change ranking priorities in config, and the number stays a
clean 0–100. Minimal and correct.

### 2.4 Overlap de-duplication
Const: `MAX_OVERLAP = 0.5`.
```
shared  = min(a.end, b.end) − max(a.start, b.start)      (seconds of intersection)
shorter = min(a.duration, b.duration)
a and b are "the same moment"  ⇔  shared / shorter > 0.5
```
Note it is **intersection-over-shorter**, not IoU. That is deliberate: the short+long windows from §1.2
are *nested* — the short one sits fully inside the long one, so `shared` = the short window's whole
length and the ratio is ~1.0. Plain IoU (`shared / union`) could fall under 0.5 and fail to catch the
nested pair. Intersection-over-shorter catches nesting correctly.

**Why necessary:** without it you'd ship two near-identical clips of the same 30 seconds. It's the cleanup
that makes the two-window strategy safe.

### 2.5 Independent shortlist and comparative rerank
Config: `minScore = 0`, `topClips = 8`.
```
drop anything with overallScore < minScore
sort by overallScore descending
keep only candidates that do not overlap (§2.4) an already retained candidate
shortlist at most 2 · topClips
ask the model to compare transcripts and return every shortlisted id, best first
keep the first topClips from that comparative order
```
A missing, malformed, duplicate-containing or failed rerank response falls back to weighted order. Comparative
reranking changes selection order, not the displayed weighted scores.

### 2.6 Full score audit
`score-audit.json` contains every successfully scored candidate in weighted order, including candidates below
the floor, overlapping duplicates and candidates outside the final top N. `scored.json` remains the final
reranked rendering manifest, so existing review, rendering and editing consumers are unchanged.

---

## 3. Rendering (`ClipRenderer`, `FfmpegClient`, `SubtitleWriter`)

### 3.1 Boundary padding
Config: `lead-in = 400ms`, `tail = 600ms`. The raw candidate boundary lands on a whisper word edge, which
snaps hard. Padding gives the cut room to breathe:
```
start = candidate.start − leadIn
end   = candidate.end   + tail
```
Asymmetric because endings feel more abrupt than starts. `leadIn > gapBefore` would pull a neighbouring
sentence's word into the clip (audio + caption bleed), so each pad is **clamped to the real gap**:
```
leadIn = min(400ms, gapBefore)     gapBefore = firstWord.start − previousWord.end
tail   = min(600ms, gapAfter)      gapAfter  = nextWord.start  − lastWord.end
```
This uses whisper's own word timings — the same clock the subtitles use — so captions never bleed.
**Necessary and minimal.**

### 3.2 Silence snapping (PROTOTYPE — see §4)
Config: `silence-threshold = -30dB`, `min-silence = 100ms`, `snap-window = 1s`.
One `silencedetect` pass over `audio.wav` yields silence intervals `[s, e]`. For each boundary, pick the
interval whose edge is nearest the whisper boundary (within the window) and snap into it:
```
start = max(silence.start, silence.end − leadIn)     (begin inside the pre-speech silence)
end   = min(silence.end,   silence.start + tail)     (end inside the post-speech silence)
```
Falls back to §3.1 when no silence sits within the window. **Verdict in §4 — this is the one that doesn't
pay off.**

### 3.3 Vertical frame geometry (`verticalFilter`)
Config: `width = 1080`, `height = 1920`, `zoom = 1.0`, `crf = 23`.
```
blurWidth  = max(2, width / 8)  = 135     downscale the background before blurring — boxblur on 135×240
blurHeight = max(2, height / 8) = 240     is far cheaper than on 1080×1920, then scale back up
zoomed     = round(width · zoom / 2) · 2  = 1080     foreground width, forced EVEN (H.264 requires it)
overlay at ((W−w)/2, (H−h)/2)             centre the foreground over the blurred fill
```
**Why necessary:** the source is a 720p 16:9 screen-share; a 9:16 crop would slice code in half, so the
frame is a blurred fill with the sharp video centred. The `/8` blur downscale is a real CPU saving; the
`round(·/2)·2` even-rounding is a hard H.264 encoder requirement, not a nicety.

### 3.4 Subtitle timing (`SubtitleWriter`)
Config: `wordsPerCaption = 5`.
```
words in clip:   word.end > clipStart  AND  word.start < clipEnd
caption time  =  wordTime − clipStart                    (re-base to clip-relative 0)
  start = max(0, first.start − clipStart)
  end   = min(clipEnd − clipStart, last.end − clipStart)  (clamp so a padded caption can't run past the clip)
group every 5 words into one caption line
timestamp H:MM:SS.cc:  total = ⌊sec⌋,  centis = round((sec − total) · 100)
```
**Why necessary:** ASS subtitles are clip-relative, so every word time must be re-based and the format is
centisecond-precision. All of it is required by the format; nothing extra.

---

## 4. Over-engineering audit

| Calculation | Verdict |
|---|---|
| Sentence windowing (§1.2) | **Necessary** — the 20–60s product constraint, minimally expressed. |
| Timeline-balanced `shortlist` (§1.3) | **Necessary** — the only thing standing between us and hours of inference. |
| Clamp (§2.2) | **Necessary** — one-liner guarding against a misbehaving model. |
| Weighted 0–100 score (§2.3) | **Necessary & well-judged** — tunable priorities on a stable scale; not baked into the prompt. |
| Overlap dedup (§2.4) | **Necessary, but coupled** — exists mainly to clean up the two-window strategy below. |
| Comparative top-N rerank (§2.5) | **Necessary** — compares complete moments after cheap deterministic filtering; safe weighted fallback. |
| Padding + gap-clamp (§3.1) | **Necessary & minimal** — clean soft-ish cuts, no bleed. |
| Frame geometry (§3.3) | **Necessary** — forced by the 720p source and the H.264 even-dimension rule. |
| Subtitle timing (§3.4) | **Necessary** — all required by the ASS format. |
| **Short + long dual windows (§1.2)** | **⚠️ Questionable** — doubles the *most expensive* operation (scoring) to try two framings of one moment, and §2.4 then throws one away. On a CPU box that's real minutes for a marginal ranking gain. Worth measuring: does the long window ever actually win over its short twin? If rarely, generate one window per group and the dedup mostly disappears too. |
| **Silence snapping (§3.2)** | **⚠️ Doesn't earn its keep** — proven on real clips: it only helps the 2 of 5 boundaries that sit at a genuine pause; where the speaker talks through the cut there's no silence to snap to, and at −30 dB it snapped to −27 dB soft-speech and reintroduced caption bleed. The right layer for "cut at a pause" is candidate *selection*, not render-time nudging. Recommend revert. |
| **`media.frameInterval` (config)** | **☠️ Dead** — declared, defaulted to `10s`, referenced nowhere since thumbnail generation was dropped. Delete it. |

### Bottom line
The core maths is **not over-engineered** — almost every calculation maps directly to a product
constraint (clip length, 0–100 ranking, 9:16 framing, ASS format) or the CPU-cost constraint. Two things
are worth trimming: **revert the silence-snapping prototype** (wrong layer, we have the evidence) and
**delete the dead `frameInterval`**. One thing is worth a measurement before the next phase: whether the
**short+long dual-window** generation justifies doubling the scoring cost.
