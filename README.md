# ClipStream 🎬

**Long videos in. Captioned vertical shorts out.**

ClipStream is an AI video-clipping platform with a **Java 21 / Spring Boot 3** backend. Upload a podcast,
stream or lecture, and it finds the most engaging moments on its own. It then renders them as **9:16 clips with
word-by-word animated captions and a hook title**, ready for Reels, Shorts and TikTok.

![Java](https://img.shields.io/badge/Java-21-orange) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4-brightgreen)
![Spring AI](https://img.shields.io/badge/Spring%20AI-1.0-blue) ![FFmpeg](https://img.shields.io/badge/FFmpeg-✓-black)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

---

## How it works

```mermaid
flowchart LR
    U[Upload video] --> H[Stream to disk<br/>+ SHA-256 dedup]
    H --> Q[(Job queue<br/>QUEUED)]
    Q --> A[Extract audio<br/>FFmpeg → 16 kHz WAV]
    A --> T[Transcribe<br/>Whisper sidecar<br/>word timestamps]
    A --> L[Loudness curve<br/>pure-Java PCM RMS]
    T --> C[Candidate windows<br/>sliding window over sentences]
    L --> S
    C --> S[Score<br/>energy + pace + hook]
    S --> K[Top-K non-overlapping<br/>TreeMap interval check]
    K --> R[Optional LLM re-rank<br/>Spring AI + titles]
    R --> P[Parallel render<br/>virtual threads + Semaphore<br/>crop 9:16 + ASS captions]
    P --> D[Clips ready<br/>live progress via SSE]
```

| Stage | What happens | Key technique |
|---|---|---|
| **Upload** | File is streamed to disk and hashed in the same pass. Re-uploading the same video returns the existing job. | `DigestInputStream`, idempotency |
| **Extract audio** | FFmpeg produces a 16 kHz mono WAV, with live % progress parsed from FFmpeg's `-progress` output. | `ProcessBuilder`, stream draining on virtual threads |
| **Transcribe** | Whisper (faster-whisper, int8) returns every word with start/end times. Transient failures retry with exponential backoff. | HTTP client, retry with jitter |
| **Loudness** | WAV is parsed by hand (RIFF chunks) and RMS dBFS is computed per second in constant memory. | Binary I/O, DSP basics |
| **Highlights** | Sentence-aligned sliding windows (20–60 s) are scored on energy (loudness z-score), speech pace and hook phrases. The top-K clips that don't overlap are picked greedily with a `TreeMap`. | Two pointers, sorting, interval scheduling |
| **AI ranking** *(optional)* | An LLM (Groq / OpenAI / Ollama via **Spring AI**) rates the shortlist and writes hook titles. If it fails, the heuristic ranking is kept. | Structured output, graceful degradation |
| **Render** | Each clip renders on its own virtual thread, and a global `Semaphore` caps how many FFmpeg encoders run at once. Output is 1080×1920 with burned-in karaoke captions. | Bounded concurrency, fail-fast futures |
| **Live progress** | Progress from parallel renders is merged and pushed to the browser over **Server-Sent Events**, but only after the DB commit. | `@TransactionalEventListener(AFTER_COMMIT)` |

## Engineering highlights

- **Explicit job state machine.** `QUEUED → EXTRACTING_AUDIO → TRANSCRIBING → ANALYZING → RENDERING → COMPLETED`. An illegal transition throws instead of corrupting state.
- **Crash-safe and resumable.** Every stage writes its output under a temp name and *atomically renames* it, so no half-written file is ever left behind. On restart, interrupted jobs resume from their last finished stage. Already-rendered clips are not rendered again.
- **Real cancellation.** A per-job `CancellationToken` kills the running FFmpeg processes, including their child processes, right away.
- **Contention-free progress updates.** Parallel render threads update progress with one atomic, monotonic `UPDATE`, which avoids optimistic-lock collisions. Cancel and retry use `@Version` optimistic locking.
- **Java 21 throughout.** Virtual threads, records, sealed exception hierarchy + exhaustive pattern-matching `switch`, `SequencedCollection` APIs.
- **Security.** Stateless JWT auth and BCrypt password hashing. Ownership checks return 404 for other users' jobs, so nothing leaks. Path-traversal guard on file serving. Per-user daily processing quota.
- **API quality.** RFC 7807 `ProblemDetail` errors, OpenAPI docs at `/swagger-ui.html`, HTTP Range support so videos can be seeked.

## Tech stack

**Backend:** Java 21 · Spring Boot 3.4 · Spring Web MVC · Spring Security (JWT) · Spring Data JPA / Hibernate · Spring AI · Flyway · PostgreSQL / H2
**Media & AI:** FFmpeg · libass · faster-whisper (Python sidecar) · Groq / OpenAI / Ollama
**Quality & Ops:** JUnit 5 · MockMvc · AssertJ · Docker · Docker Compose · GitHub Actions

## Run it

### Option A: Docker (everything in one command)
```bash
docker compose up --build
# open http://localhost:8080
```

### Option B: Local
Requirements: **Java 21**, **FFmpeg** on PATH, **Python 3.10+**.

```bash
# 1. Transcription sidecar
cd transcriber
pip install -r requirements.txt
uvicorn app:app --port 8001

# 2. Backend + web UI (new terminal, repo root)
./mvnw spring-boot:run          # Windows: mvnw.cmd spring-boot:run
# open http://localhost:8080
```

By default it uses an embedded H2 database stored in `./data`. To use PostgreSQL, run with `SPRING_PROFILES_ACTIVE=postgres` and set `DB_URL`, `DB_USER` and `DB_PASSWORD`.

### Optional: AI ranking with Spring AI
```bash
# Groq (free tier works)
export LLM_PROVIDER=openai
export LLM_API_KEY=<your-groq-key>
# Or a local model via Ollama:
# export LLM_BASE_URL=http://localhost:11434  LLM_MODEL=llama3.1  LLM_API_KEY=ollama
```

## API

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/auth/register` · `/api/auth/login` | Get a JWT |
| `POST` | `/api/jobs` (multipart `file`, `clipCount`, `title`) | Upload a video and start a job |
| `GET` | `/api/jobs` · `/api/jobs/{id}` | List jobs / job detail with clips |
| `GET` | `/api/jobs/{id}/stream` | Live progress (SSE) |
| `POST` | `/api/jobs/{id}/cancel` · `/api/jobs/{id}/retry` | Cancel / resume |
| `DELETE` | `/api/jobs/{id}` | Delete job and files |
| `GET` | `/api/jobs/{id}/clips/{clipId}/file` | Stream or download (`?download=true`) a clip |

Full interactive docs: **`/swagger-ui.html`**

## Configuration

| Property | Default | Purpose |
|---|---|---|
| `clipstream.pipeline.max-concurrent-jobs` | 2 | Pipelines running at once |
| `clipstream.pipeline.max-concurrent-renders` | 3 | FFmpeg encoders at once (CPU guard) |
| `clipstream.clips.min-seconds` / `max-seconds` | 20 / 60 | Clip length bounds |
| `clipstream.quota.minutes-per-day` | 180 | Per-user daily processing limit |

## Tests

```bash
./mvnw test
```
The tests cover the highlight algorithms (window generation, scoring, non-overlapping top-K selection), WAV parsing (including
samples split across buffer boundaries), caption timing, the state machine, concurrent progress aggregation on
virtual threads, and an end-to-end Spring context test (auth, validation, error format).

## Project structure

```
src/main/java/com/aditya/clipstream
├── job/            # Job + Clip entities, state machine, pipeline orchestration, REST API
├── highlight/      # Candidate generation, heuristic scoring, top-K selection, LLM re-ranking
├── media/          # FFmpeg process runner, cancellation, loudness analysis, retry
├── render/         # ASS caption generation
├── transcription/  # Whisper sidecar client
├── realtime/       # SSE progress fan-out
├── security/       # JWT auth
└── user/           # Accounts
transcriber/        # Python faster-whisper microservice
```

## Roadmap

- Import from YouTube/Twitch URLs (yt-dlp)
- Face-tracking crop instead of a centre crop
- Resumable chunked uploads for multi-GB files
- Object storage (S3) for clips

---

Built by **[Aditya Sharma](https://github.com/Aditya-54)** · MIT License
