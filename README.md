# My Baze Android MVP

An Android phone and Android TV starter for a film browsing app. The browse screen loads popular movie metadata and posters from TMDB. Playback sources remain separate and are not wired yet.

## Open and run

Open this folder in Android Studio and let it sync the Gradle project. Run the `app` configuration on an Android phone or Android TV emulator/device. The current shell does not include Gradle or an Android SDK, so a local build has not been run here.

## Configure the catalog

1. Request a TMDB API Read Access Token from your TMDB account's API settings.
2. Put it in the ignored `local.properties` file beside `settings.gradle.kts`:

   ```properties
   tmdb.read.access.token=YOUR_READ_ACCESS_TOKEN
   ```

3. Sync Gradle, rebuild, and reinstall the app.

The token is embedded in the APK for this local development build. Before distributing the app, move TMDB requests behind a backend so the token is not shipped in the client.

## Sample Add-ons for Testing

You can use the following Stremio-compatible add-on manifests in the app's Add-ons screen:

- **Torrentio**  
  `https://torrentio.strem.fun/manifest.json`
- **Torrentio Lite**  
  `https://torrentio.strem.fun/lite/manifest.json`

## Current scope

- Kotlin + Jetpack Compose UI
- Launcher entry for Android phones and Android TV
- Selectable film cards and a featured title panel
- Popular movie metadata and posters from TMDB

## Next slices

1. Choose a metadata provider and attribution approach.
2. Add a catalog repository and loading/search states.
3. Choose a verified public-domain/openly licensed or user-owned source for playback.
4. Add Media3 playback; later, evaluate adaptive renditions and an authorized peer delivery layer.
