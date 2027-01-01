# Slow Network, 1080p Quality Cap & File Size Heuristics Implementation Plan

Optimize ExoPlayer buffering/timeouts and enhance stream auto-selection to cap maximum quality at **1080p**, parse and evaluate **file sizes** (preferring balanced sizes over giant remuxes), and support dynamic quality adjustment.

## Proposed Changes

### `StremioAddonRepository.kt`

#### [MODIFY] [StremioAddonRepository.kt](file:///C:/Users/Wachira/Desktop/Johnny/Projects/My Baze/app/src/main/java/com/openscreen/app/StremioAddonRepository.kt)
- **File Size Parsing**:
  - Extract file size from stream titles/descriptions (e.g., `2.1 GB`, `850 MB`, `4.2GB`) and store as `fileSizeMb: Float?`.
- **Quality Capping (Max 1080p)**:
  - Filter out or deprioritize `4K` / `2160p` / `REMUX` streams when Auto Play is used, capping the maximum preferred quality at `1080p`.

---

### `MainActivity.kt`

#### [MODIFY] [MainActivity.kt](file:///C:/Users/Wachira/Desktop/Johnny/Projects/My Baze/app/src/main/java/com/openscreen/app/MainActivity.kt)
- **Balanced Auto-Play Ranking (`rankAutoPlayCandidates`)**:
  - Prioritize `1080p` (balanced file size 1GB–3.5GB) and `720p` / `480p` with strong seeder counts.
  - Exclude files > 6 GB to prevent slow network choking.
- **ExoPlayer Buffering & Network Timeouts**:
  - Tune `DefaultLoadControl` (`bufferForPlaybackMs = 1,200ms`, `maxBufferMs = 90,000ms`).
  - Increase HTTP data source and torrent piece timeouts (`PIECE_TIMEOUT_MS = 300,000L`).

---

### `TorrentPlaybackEngine.kt`

#### [MODIFY] [TorrentPlaybackEngine.kt](file:///C:/Users/Wachira/Desktop/Johnny/Projects/My Baze/app/src/main/java/com/openscreen/app/TorrentPlaybackEngine.kt)
- **Extended Timeouts for Slow Networks**:
  - Increase `PIECE_TIMEOUT_MS` to `300_000L` (5 mins).

## Verification Plan

### Automated Tests
- Build and assemble debug APK via `./gradlew :app:assembleDebug`.

### Manual Verification
- Test Auto Play on titles with mixed qualities.
- Verify that `4K` streams are skipped, `1080p`/`720p`/`480p` streams with balanced file sizes are prioritized, and playback is resilient on slow networks.
