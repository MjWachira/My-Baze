# Pre-Playback Network Speed Probe & Bitrate Matcher Walkthrough

We have implemented a fast pre-playback network speed test engine (`NetworkSpeedProbe.kt`) that measures current network download bandwidth in real time, calculates required video bitrates based on file sizes, and matches streams to your current connection capacity.

## Changes Made

### 1. `NetworkSpeedProbe.kt`
- **Real-Time Speed Test (`measureNetworkSpeedMbps`)**: Executes a fast 1-second HTTP download speed check to measure current network download bandwidth in Mbps (`measuredMbps`).
- **Required Bitrate Calculator (`calculateBitrateMbps`)**: Calculates estimated stream bitrate based on file size and movie duration.
- **Bandwidth & Seeder Matcher (`rankStreamsForNetwork`)**:
  - Filters & ranks streams to ensure required bitrate fits comfortably within measured network capacity (`requiredBitrate <= measuredMbps * 0.85f`).
  - **Slow Connections ($< 3\text{ Mbps}$)**: Auto-selects 480p/720p lightweight streams with high seeders.
  - **Fast Connections ($> 8\text{ Mbps}$)**: Auto-selects 1080p and Debrid instant streams.

### 2. `MainActivity.kt`
- **Asynchronous Auto-Play Launch**:
  - Integrated `NetworkSpeedProbe` into the Auto-Play launch flow.
  - Displays real-time speed measurement readout and status messages (*"Testing candidate 1/4 · searching peers…"*).

---

## Verification Results

### Build Verification
- Executed `./gradlew :app:assembleDebug` — Build finished successfully with zero errors.
