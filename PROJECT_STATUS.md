# Pool Live Trainer Project Status

## Completed and locally verified

- Inspected the V5 source archive. The previous bright-pixel scan was not a pool-ball detector and V5 did not include the requested POOL bubble.
- Replaced the ZIP-only repository structure with a root Android Studio Kotlin project while preserving application ID `com.practice.pooloverlay`.
- Fixed MediaProjection startup by starting the correctly typed foreground service and registering its callback before creating the virtual display.
- Added a draggable touchable POOL bubble and a separate full-screen transparent, non-touchable prediction layer.
- Added capture lifecycle handling, orientation resize, pause/resume, and a last-game-frame preview while the main activity is visible.
- Added OpenCV table and pocket candidate checks, Hough-circle ball candidates, color/stripe family classification, confidence checks, and temporal ball tracking.
- Added visible guide-line cue direction estimation. Predictions are withheld when the guide line is not confidently detected.
- Added deterministic normalized ghost-ball and equal-mass collision calculations, cue/object paths, rolling deceleration, pocket capture, cushion response, and a limit of three cushion contacts.
- Added 15 unit tests: 12 physics tests and 3 tracking tests.
- Added GitHub Actions to run the unit tests, build the debug APK, and upload it as an artifact.

## Pending

- Verify the pushed commit's GitHub Actions run.
- Validate MediaProjection capture, touch pass-through, detection accuracy, and performance on an iQOO 12. No Android device is attached to this workspace.

## Current errors and limitations

- No local compile or unit-test failures. The local SDK manager prints an SDK XML version warning (installed metadata version 4 versus tool support through version 3); it does not prevent the build.
- Runtime behavior and vision accuracy have not been verified on an actual device.
- Cue direction requires the game to show a visible high-contrast aim guide. Ball identity is based on color/stripe family, not OCR of printed numbers.
- Spin, exact shot power, game-specific friction, and cushion parameters are approximations because those values cannot be recovered reliably from one screenshot.
- The debug APK is built for `arm64-v8a`, matching the iQOO 12 CPU architecture; other ABIs are not included.

## Last successful build/test

- Command: `gradle --no-daemon testDebugUnitTest assembleDebug`
- Result: `BUILD SUCCESSFUL` (15 seconds; 41 tasks up-to-date).
- Unit tests: 15 passed (12 physics, 3 tracking).
- Toolchain: JDK 17, Gradle 8.13, Android SDK 35, OpenCV 4.9.0.
- APK: `app/build/outputs/apk/debug/app-debug.apk` (about 22.5 MB; package `com.practice.pooloverlay`, version 6.0).

## Exact next steps

1. Commit and push the final source, workflow, documentation, and this status file to `main`.
2. Confirm the GitHub Actions run for that pushed commit and fix any CI failure.
3. Copy the verified APK and a source archive to the workspace `outputs/` folder.
4. Install on an iQOO 12 and verify capture, overlay touch behavior, and live detection accuracy.
