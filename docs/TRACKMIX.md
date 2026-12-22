# TrackMix

Endless mix started from the current track (button right of "Repeat" in the player bar).
Works with any extension and with local files. No catalog-wide embedding model is available
on desktop, so TrackMix is a hybrid of the extensions' own recommendations and a local scorer.

## Pipeline

```mermaid
flowchart LR
  S[Seed track] --> R[Extension radio]
  S --> T[Related shelves]
  S --> A[Artist feed] --> SA[Similar artists feeds]
  S --> L[Local library: shared artists / genres]
  S --> H[History: shared artists / genres]
  R & T & A & SA & L & H --> P[Candidate pool, deduplicated by title + artist]
  P --> F[Filters: played, skipped, artist gap 3, album gap 4]
  F --> SC[Hybrid score] --> SM[Softmax sampling, temperature 0.12, top 20]
```

| Signal | Weight | Origin |
|---|---|---|
| Source trust (radio > related > artist > similar > local > history), rank decay, multi-source bonus | 0.35 | extension APIs |
| Artist graph (seed artist, artists the sources link to the seed) | 0.25 | collaborative proxy |
| Genre tokens (Jaccard) | 0.15 | tags |
| Era (release year distance) | 0.05 | tags |
| Personal affinity (artist plays, log-scaled) | 0.10 | listening history |
| Session context (similar to the last listened picks) | 0.10 | session |
| Skip penalty (artists / genres skipped < 30 s) | up to -0.8 | session feedback |
| Discovery penalty (track played ≥ 3 times) | × 0.7 | history |

- Same song locally and on a service: the local file wins (when "prefer local files" is on).
- Dead end: cooldowns are halved, then dropped (MusicBee-like relaxation).
- Refill: when fewer than 3 mix tracks are left, 10 more are picked; new candidates are fetched from
  the latest listened pick (the mix drifts with what the user keeps).
- The mix stops when a new queue is played, the queue is cleared, or the button is pressed again.
  It is not restored after a restart (the queued tracks are).

Code: `core/.../playback/mix/` (`TrackMixSession` pure scoring, `TrackMixer` fetching),
`PlayerController` (toggle, refill, skip feedback), `OfflineExtension.mixCandidates`, `TrackMixButton`.

## Tests

- `TrackMixSessionTest`: no repeats, artist cooldown, local copy preferred, relaxation at a dead end,
  skip feedback, expansion seed drift, title matching across versions and accents.
- `PlayerControllerTest`: the button fills the queue from the current track, a new queue ends the mix,
  toggling off keeps the queued tracks.
- `PlayQueueTest`: `replaceUpcoming` keeps the played part and turns shuffle off.
