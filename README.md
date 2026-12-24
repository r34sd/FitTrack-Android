# FitTrack for Android

The Android version of FitTrack, rewritten in Kotlin and Jetpack Compose from the
[iPhone app](https://github.com/r34sd/FitTrack-iOS). Needs Android 8.0 or later. Your workouts are stored on the phone;
maps, track search and online music contact the services listed below.

**Developed by SA Brothers**

## Install on a phone

1. On the phone, download [FitTrack-1.3.apk](https://github.com/r34sd/FitTrack-Android/releases/download/v1.3/FitTrack-1.3.apk) and open it.
2. Allow installs from that app when Android asks.

Or, with USB debugging on: open this folder in Android Studio, choose the phone and press Run.

## Build

Needs Android Studio with the Android 37 SDK. On macOS and Linux use `./gradlew` instead of `gradlew.bat`.

```
set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
gradlew.bat :app:assembleRelease      installable, shrunken APK (ARM phones)
gradlew.bat :app:assembleDebug        also runs on the emulator
gradlew.bat :app:testDebugUnitTest    unit tests
```

## Publishing

`assembleRelease` signs with your computer's debug key, which is fine for your own phone. To share the app, use your own key
(Windows PowerShell):

```
powershell -ExecutionPolicy Bypass -File scripts\create-signing-key.ps1               once: asks for a password
powershell -ExecutionPolicy Bypass -File scripts\sign-release.ps1 -Out FitTrack.apk    each release
```

- The key is kept in `.fittrack-signing` in your user folder, outside the project. Back up `fittrack.p12` and
  `old-test-key.keystore`, and remember the password: without them you can't update the app on people's phones.
- FitTrack 1.0 to 1.2 were signed with a debug key. The signed APK carries proof of the switch to the new key, so phones
  with those versions can update and keep their workouts.
- Raise `versionCode` in `app/build.gradle.kts` for each release.
- Google Play wants an app bundle (`gradlew.bat :app:bundleRelease`) signed with your key, not this APK.

## Floating map

Leave the app while a GPS session is recording and the live map stays on screen in a small window (picture-in-picture),
with the time, the distance and how far is left when following a line. Tap it for pause, full screen and close. Closing
it doesn't stop the recording.

## Your own music

**My Music** lists the songs downloaded to the phone, wherever they were saved, once you allow access to music and audio.
FitTrack only reads them; it never changes, deletes or uploads them. Sounds under 30 seconds and chat apps' voice messages
are left out. Songs saved inside other apps, such as Spotify or YouTube Music downloads, can't be read.

## Finding the way back

- While recording, **Take me back the way I came** guides you to the start along your own track: a dashed line, an arrow
  that turns with the phone, the distance left, and a buzz if you stray more than 40 m from it. It needs GPS, not internet.
- The track is saved to the phone about every 10 seconds, so it survives the app being closed or the battery dying.
- When a session starts with internet, the map within about 6 km is saved for offline use (about 20 MB in a big city; the
  last five areas are kept). Outside it, the track is drawn on a plain background.
- Finished walks keep their line, start and end. Open one in Workouts > History to follow it again, or back to its start.

## Where things are

| File | What it does |
| --- | --- |
| `Models.kt`, `Stats.kt`, `WorkoutStore.kt` | Workouts, all the formulas, saving |
| `GymPlans.kt`, `GymProgress.kt` | Exercise list with form tips, gym plans, progress per exercise |
| `MotionTracker.kt`, `StepLog.kt`, `AutoTracker.kt` | Steps, movement recognition, automatic sessions |
| `RouteTracker.kt`, `TrackFinder.kt`, `ui/InkMap.kt` | GPS recording, track search and directions, the map |
| `WayBack.kt`, `OfflineMaps.kt` | Guidance along a line, saving the current track, offline maps |
| `Live.kt`, `FitWidget.kt`, `WaterReminders.kt` | Live notification, home screen widget, reminders |
| `MusicPlayer.kt`, `YouTubeController.kt`, `MusicLibrary.kt`, `WiFiTransferServer.kt` | Music |
| `ui/` | Screens |

## Different from the iPhone app

- **Maps** come from OpenStreetMap (OpenFreeMap tiles, Overpass, Photon and OSRM), not Apple Maps. These are free public
  services with fair-use limits: switch to a paid or self-hosted one before a large launch.
- **Apple Music** can't play full songs inside an Android app like this one, so the choices are YouTube, 30-second
  previews and your own songs. Playlists can still be opened in Spotify, YouTube Music or Apple Music.
- **Steps** count from the moment you allow access. Android has no earlier history to read.
- **Floors** need a barometer and only count while FitTrack is open.
- **Automatic sessions** use Google Play services and recognise walks, runs and rides, but not hikes.
- **Live Activity** is an ongoing notification; on Android 16 and later it's a Live Update with a clock in the status bar.
- Data doesn't move over from the iPhone app.
