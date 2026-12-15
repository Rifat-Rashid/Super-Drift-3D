# Super Drift 3D for Android

A native Java and libGDX racing game for Android 7.0 and newer. Arcade races pit you against a rival. Time Trials lets you race the clock. Win Neon Good Times in Arcade to unlock the Testarossa.

The three courses, five cars, developer replay and music are included. The game works offline. Scores, medals and the car unlock are local to the app. Sponsor links open in the browser only when selected.

## Build

Use JDK 25, the included Gradle 9.6.0 wrapper, Android SDK platform `platforms;android-37.0` and Build Tools 36.0.0. Set `ANDROID_HOME` or configure the SDK in Android Studio. The project uses Android Gradle Plugin 9.5.3 and libGDX 1.14.2. The first build needs network access for dependencies.

```sh
./gradlew testDebugUnitTest lintRelease assembleRelease bundleRelease
```

On Windows use `gradlew.bat`. The default release targets arm64-v8a. For an x86_64 emulator use `./gradlew assembleRelease -Pabi=x86_64`. Copy the previous APK first if you need both variants.

* The APK is at `app/build/outputs/apk/release/app-release.apk`.
* The bundle is at `app/build/outputs/bundle/release/app-release.aab`.

Release builds enable R8 and resource shrinking. They use your local Android debug key for installation and testing. Configure your own release signing before distribution. The package name is `com.genius.superdrift3d`.

## Global best times

On the scoreboard or after a win, tap either arrow around **Local Best Times** to switch between local and global results. Tap the course tabs to change tracks on the scoreboard. The bottom arrows page through ten ranks at a time. A saved page remains visible during a refresh or if the connection fails. A page that has never loaded shows blank records until it succeeds.

The game only reads public results. It never registers a player or uploads scores. Local times, medals and unlocks stay separate. To connect a build to the [leaderboard Worker](server/README.md), set the Gradle property `leaderboardUrl` or environment variable `LEADERBOARD_URL` to its public HTTPS origin before building. For example, replace the example host below with the URL from Wrangler.

```sh
./gradlew assembleRelease -PleaderboardUrl=https://super-drift-leaderboard.example.workers.dev
```

Without an origin, Global shows blank rows and makes no network requests. The cache is private to the app and keyed by origin, course and page. Reopening a page within 15 seconds of a successful fetch reuses that result.

## Play

Tap Play. Select Arcade or Time Trials, then a course, car and drift mode. The landscape view uses the full display and keeps the original proportions. Touch the arrows to steer and hold Gas or Brake. In Easy mode, hold Gas and steer into a turn, then tap Drift to start a slide. Keep holding Gas and countersteer to control the slide. In Expert mode, lift off the gas at speed, steer hard and accelerate again.

Use Cam to cycle through the three views. Reset returns the car to the course. Pause offers Resume, Restart and Main Menu. The Controls screen includes the recorded developer replay.

Open **Options** on the main menu to choose **60 FPS** (default) or **120 FPS**. The choice is saved immediately. The 120 FPS mode smooths car and camera motion between physics updates. Both modes run the simulation at 100 Hz. Actual frame rate depends on the display, Android settings and available performance.

A keyboard also works. Use the arrows or WASD, Shift for easy drift, C for camera, Space for reset, P to pause and 1 to restart.

## Checks

The tests simulate wins and losses, lap and checkpoint handling, drifting, camera framing, collision, replay and saved records. Gradle checks every runtime asset against `app/runtime-assets.csv` before building. Update the corresponding path, byte count and SHA-256 when intentionally changing an asset. GitHub Actions also checks the packaged files, native ABI and media compression.

To check music cleanup on Android, open Arcade and stay on the course selection screen. Press the period key eight times to cycle through all four songs twice. Press Home, then reopen the game. Music should pause in the background and resume once. For a heap check, use a debug build and compare Android Studio heap dumps after garbage collection before and after the track changes. Only the current music player should remain reachable from the game. Check for retired `AndroidMusic` objects as well, since libGDX 1.14.2 retains them even after releasing the underlying player.
