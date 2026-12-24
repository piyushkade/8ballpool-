# Pool Live Trainer

Native Android foundation for the staged 8 Ball Pool practice overlay. The project uses Kotlin, Java 17 bytecode, Android SDK 35, and a Gradle wrapper.

## Implemented

- **V1:** green POOL bubble, drag positioning, tap to pause or resume capture, transparent full-screen overlay window marked non-touchable, and start/stop controls.
- **V2:** user-approved MediaProjection capture, foreground service notification, orientation resize handling, and a downscaled preview shown when the user returns to the app.
- **Build:** GitHub Actions workflow builds a debug APK and uploads it as an artifact for each push, pull request, or manual workflow run.

The transparent layer does not draw prediction lines. Ball detection, aim estimation, physics, cushions, and pocket prediction are not implemented yet. This avoids presenting fabricated trajectories as results.

## Build

Open this folder in Android Studio, or run:

```powershell
./gradlew.bat assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The first build downloads Gradle and the Android build plugins. The GitHub Actions workflow installs SDK platform 35 and publishes the same APK as `pool-live-trainer-debug`.

## Device check for V1 and V2

1. Install and open the app on Android 8.0 or later.
2. Tap **Start overlay** and allow **Display over other apps**. Return to the app and tap **Start overlay** again.
3. Approve Android's screen capture prompt.
4. Open 8 Ball Pool. Confirm the POOL bubble appears, drag it, and tap it to pause and resume capture.
5. Try the game's aiming and shot controls while the overlay is present.
6. Return to Pool Live Trainer and check that the latest screen frame appears.
7. Rotate the device and repeat the capture and touch checks.
8. Tap **Stop** and confirm the bubble and notification disappear.

The touch-through check and capture of the actual game still need a physical-device run, including the iQOO 12. Android versions and OEM overlay behavior can affect the result. The current workstation did not expose Java, Gradle, ADB, or an Android SDK on PATH, so no local APK build or device run has been recorded.

## Next stages

1. Verify V1/V2 behavior on the target phone.
2. Add table calibration and ball detection with confidence reporting.
3. Add the platform-independent deterministic physics engine and synthetic geometry cases.
4. Connect detected positions and cue direction to calculated trajectory drawing.
5. Calibrate friction, cushion response, and pocket capture using recorded gameplay.
