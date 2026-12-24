# Pool Live Trainer Project Status

## Completed

- Inspected the GitHub repository and V5 source archive.
- Confirmed V5 draws bright-pixel candidate circles rather than detected pool balls and has no clickable POOL bubble.
- Moved the app project to a normal Android Studio Gradle layout while preserving package `com.practice.pooloverlay` for app update compatibility.
- Added the V1/V2 overlay and MediaProjection foundation, target SDK 35 foreground service declaration, orientation-aware capture resize, debug frame preview, Gradle wrapper, and APK workflow.
- Migrated the foundation into the repository root with the V5 app ID `com.practice.pooloverlay` preserved.
- Registered the MediaProjection stop callback before creating the virtual display and added the separate touchable bubble and non-touchable drawing window.

## Pending

- Replace heuristic-free V5 candidate drawing with real table and ball detection.
- Add temporal ball tracking and cue direction detection.
- Add the pure Kotlin deterministic collision and trajectory engine.
- Connect detection output to transparent cue, object-ball, rebound, and pocket rendering.
- Add and run physics unit tests.
- Validate actual game capture and touch-through behavior on iQOO 12.
- Publish the final APK artifact from GitHub Actions after the source is pushed.

## Current errors and limitations

- OpenCV-backed detection, physics, and physics tests are not implemented yet.
- Android runtime behavior is unverified because no iQOO 12 is attached to this workspace.
- V5's bright-pixel candidates are not used as detections or predictions.

## Last successful build/test

- Repository-root foundation build: `assembleDebug` succeeded with JDK 17, Gradle 8.13, and Android SDK 35. This build contains overlay/capture only; no physics tests exist yet. No device test was performed.

## Exact next steps

1. Add OpenCV table/ball analysis, temporal tracking, and cue-line confidence checks.
3. Implement and test normalized deterministic pool physics, pockets, blocked paths, and up to three cushion rebounds.
4. Wire analysis into the non-touchable overlay and status UI.
5. Run all unit tests and assemble the release/debug APK.
6. Update this file, commit the completed source and workflow, and push to `main`.
