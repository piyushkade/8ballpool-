# Pool Live Trainer Project Status

## Completed and verified

- Inspected the V5 source archive. Its previous bright-pixel scan was not a pool-ball detector and V5 did not include the requested POOL bubble.
- Replaced the ZIP-only repository structure with a root Android Studio Kotlin project while preserving application ID `com.practice.pooloverlay`.
- Fixed MediaProjection startup by starting the correctly typed foreground service and registering its callback before creating the virtual display.
- Added a draggable touchable POOL bubble and a separate full-screen transparent, non-touchable prediction layer.
- Added capture lifecycle handling, orientation resize, pause/resume, and a last-game-frame preview while the main activity is visible.
- Added OpenCV table and pocket candidate checks, Hough-circle ball candidates, color/stripe family classification, confidence checks, and temporal ball tracking.
- Added visible guide-line cue direction estimation. Predictions are withheld when the guide line is not confidently detected.
- Added deterministic normalized ghost-ball and equal-mass collision calculations, cue/object paths, rolling deceleration, pocket capture, cushion response, and a limit of three cushion contacts.
- Added 15 unit tests: 12 physics tests and 3 tracking tests.
- Added GitHub Actions to run tests, build the debug APK, and upload it as an artifact.
- Local and GitHub Actions builds succeeded. GitHub Actions run #12 passed all tests/build steps and uploaded `pool-live-trainer-debug`.

## Pending

- Validate MediaProjection capture, touch pass-through, detection accuracy, and performance on an iQOO 12. No Android device is attached to this workspace.

## Current errors and limitations

- No current local or CI compile/test errors. The first CI attempt exposed a removed Android SDK `tools` package in setup; workflow commit `021ab53` switched setup to `platform-tools`, and run #12 passed.
- Runtime behavior and vision accuracy have not been verified on an actual device.
- Cue direction requires the game to show a visible high-contrast aim guide. Ball identity is based on color/stripe family, not OCR of printed numbers.
- Spin, exact shot power, game-specific friction, and cushion parameters are approximations because those values cannot be recovered reliably from one screenshot.
- The local SDK manager prints an SDK XML version warning (installed metadata version 4 versus tool support through version 3); it does not prevent the build.
- The debug APK targets `arm64-v8a`, matching the iQOO 12 CPU architecture; other ABIs are not included.

## Last successful build/test

- Local command: `gradle --no-daemon testDebugUnitTest assembleDebug` — `BUILD SUCCESSFUL`.
- Unit tests: 15 passed (12 physics, 3 tracking).
- Toolchain: JDK 17, Gradle 8.13, Android SDK 35, OpenCV 4.9.0.
- GitHub Actions: run #12 on commit `021ab53261bfe423483daf9a574939d2e4939ab9` passed and uploaded the APK artifact.
- APK: `app/build/outputs/apk/debug/app-debug.apk` (22,461,050 bytes; package `com.practice.pooloverlay`, version 6.0).

## Exact next steps

1. Install the debug APK on an iQOO 12.
2. Grant display-over-other-apps access and approve Android's MediaProjection prompt.
3. Open 8 Ball Pool and verify capture, bubble pause/resume, touch-through, table/ball/aim detection, and prediction overlays.
4. Record any device-specific capture or detection failures and tune only against real gameplay frames.
