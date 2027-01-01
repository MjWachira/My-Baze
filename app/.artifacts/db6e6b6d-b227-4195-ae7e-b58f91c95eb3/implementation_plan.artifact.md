# Pre-Playback Network Speed Probe & Bitrate Matcher Plan

Add a fast pre-playback network speed test that measures real-time download bandwidth, calculates required video bitrates based on file sizes, and selects the optimal candidate stream matched to the user's current network capacity.

## Proposed Changes

### Network Speed & Bitrate Probe Engine

#### [NEW] [NetworkSpeedProbe.kt](file:///C:/Users/Wachira/Desktop/Johnny/Projects/My Baze/app/src/main/java/com/openscreen/app/NetworkSpeedProbe.kt)
- Implement `NetworkSpeedProbe`:
  - Performs a 1-second background HTTP speed measurement to calculate real-time network download bandwidth in Mbps (`measuredMbps`).
  - Implements `calculateEstimatedBitrateMbps(fileSizeMb: Float, durationMinutes: Int = 110)`:
    $$\text{Bitrate (Mbps)} = \frac{\text{File Size (MB)} \times 8}{\text{Duration (seconds)}}$$
- Implements `rankStreamsForNetwork(streams: List<AddonStream>, measuredMbps: Float)`:
  - Filters & ranks streams to ensure `estimatedBitrate <= measuredMbps * 0.85` (with a 15% safety buffer).
  - On slow networks ($< 2 \text{ Mbps}$): Prioritizes 480p/720p light files ($< 1.5 \text{ GB}$) with high seeders.
  - On fast networks ($> 8 \text{ Mbps}$): Prioritizes 1080p and Debrid instant streams.

---

### UI & Player Integration

#### [MODIFY] [MainActivity.kt](file:///C:/Users/Wachira/Desktop/Johnny/Projects/My Baze/app/src/main/java/com/openscreen/app/MainActivity.kt)
- Integrate `NetworkSpeedProbe` into the Auto-Play launch flow.
- Show live speed test feedback on screen during Auto Play preparation:
  * *"Measuring network speed…"* $\rightarrow$ *"Speed: 4.8 Mbps · Selected 720p (1.4 GB, 45 seeders)"*

## User Review Required

> [!IMPORTANT]
> The pre-playback network test takes approximately 1 second before playback starts to accurately measure your connection and select a stream that will play without buffering.

## Verification Plan

### Automated Tests
- Build and assemble debug APK via `./gradlew :app:assembleDebug`.

### Manual Verification
- Tap **Auto Play** on a movie or episode.
- Observe the real-time speed measurement readout (e.g. `Measuring connection speed… 5.2 Mbps`).
- Verify that the stream selected matches your connection speed (light files for slow connections, high quality for fast connections).
