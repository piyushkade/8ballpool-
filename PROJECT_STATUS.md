# Pool Live Trainer Project Status

## Completed and verified locally

- Rejected overfull candidate scenes instead of feeding more than 16 ball-like detections into tracking and shot physics. The rejection is explicit and clears stale tracks.
- Tightened circle radii, cloth/color appearance checks and duplicate rejection. Tracks older than two missed frames no longer appear as current detections; matching uses velocity-predicted positions.
- Aim vectors are now converted from the legacy table-normalized axes to a unit table-world vector before reaching physics. Physics uses the same selected target as the guide detector and suppresses a prediction if that target is blocked or missing.
- Fixed render visibility diagnostics: path visibility compares mapped coordinates with the full overlay view bounds, and reports actual `Canvas.drawPath` calls, mapped points inside the table/view, plus static test-line draw status.
- Added a compact pipeline panel and an independent dashed `OVERLAY TEST LINE · NOT A PREDICTION` setting. The line does not depend on ball detection or physics; it still requires detected table bounds for placement.
- Added a conservative central-dialog gate. It suppresses shot analysis when a large dark panel covers the table center but keeps table geometry for the independent overlay test line.
- Added explicit power-aware physics input and calibration interpolation from measured power/speed samples. When power is not available, the app shows `POWER NOT DETECTED`, draws the direction-to-collision geometry, and withholds travel/stopping paths rather than using an invented speed.
- Added unit coverage for recorded aim-vector conversion, target mismatch suppression, missing power behavior, calibration interpolation, tracked-frame rejection rules, overlay coordinate mapping, renderer report export, and existing physics behavior.
- App version is 6.4 (version code 10).
- Added [REFERENCE_APK_ANALYSIS.md](REFERENCE_APK_ANALYSIS.md) with verified package/DEX/native-payload facts, the current model equations, provisional parameters, and what cannot be learned from the supplied files.

## Input data findings (JSONL/CSV only)

- The two supplied sessions contain 1,220 and 941 structured frames. The screenshots the user identified as invalid were excluded from this review.
- Recorded ball counts have medians of 47 and 45, with maxima of 73 and 83. These counts exceed the 16-ball physical limit and would now be rejected at the live-analysis safety gate.
- Of frames with aim and prediction target IDs, the recorded IDs disagree in 13/39 and 14/23 cases. The current engine now ties prediction selection to the cue-guide target and suppresses target switching.
- The old logged aim magnitudes were approximately 0.002, because their components were divided by independent table width and height. New aim vectors are unit table-world values; a regression test uses frame 1213's recorded vector and table aspect.
- Recorded cue-initial paths commonly had only two points. That is the direct line to first collision; recorded object paths often stopped after two to five points because the stored track set contained many candidates and blockers.
- These are baseline dataset measurements. They do not prove new image detections are accurate; invalid screenshots were not used to rerun vision.
- The supplied reference APK is 8 Ball Pool 56.36.3, ARM64. Its Java launcher configures the 81.7 MB game payload and calls obfuscated native hooks around `System.loadLibrary`; the payload itself is not a standard ELF file. `libloader.so` exposes `JNI_OnLoad` and crypto-library strings, but these do not expose the game physics. No equations or calibration constants were found in visible DEX/assets/loader strings.

### New session `session-20261224-165500-428`

- Contains 1,476 structured frames. Table detection succeeded in 1,432; ball-count median was 3 and maximum was 15; no frame exceeded the 16-ball gate.
- There were 53 aim/prediction frames. Every recorded aim vector had magnitude 1.0, and all 53 aim target IDs matched the prediction target IDs.
- All 53 cue-to-collision paths made a Canvas call and recorded two visible mapped endpoints. Object-ball travel paths were absent because shot power was unavailable; this is the expected safe behavior until calibration exists.
- The independent test line was enabled throughout. It made a Canvas call with two visible endpoints on all 1,433 renders where table bounds were available.
- The one saved screenshot (frame 1463) is a Game Over dialog. It has table detection and two non-cue candidates, but no cue, aim or prediction. The test line is visibly mapped across the table. A central dark-dialog suppression gate was added from this evidence.
- The dialog's table-center ROI measured 0.76 dark-pixel fraction at 2800x1260 and 0.742 after the app's 960-pixel analysis resize; both exceed the 0.62 suppression threshold. This confirms the new gate for this saved result screen only.

## Pending features and validation

- No reliable shot-power bar detector can be established from the available input: structured records contain no power-bar pixels, and the newest saved screenshot is a Game Over panel with no meter. The app currently reports power as unavailable. No calibrated speed-dependent object/cue travel, rebound distance, or stopping point is shown until a valid meter reading and measured calibration are available.
- A measured calibration profile is not yet configurable in the Android UI. `ShotPowerCalibration` only interpolates between provided observations and refuses extrapolation.
- Install and visually validate capture, transparent pass-through, test-line placement and trajectory visibility on the iQOO 12. No physical phone is attached to this workspace.
- Validate table and ball detection against a valid gameplay frame/video before claiming detection accuracy or tuning thresholds further.

## Current errors and limitations

- Final local run for version 6.4 after the reference-analysis note and power-distance test: `testDebugUnitTest assembleDebug` passed, 32 tests, 0 failures, 0 errors.
- GitHub Actions run #21 for commit `b10b21d143302d431973200b5d440cfa336835a7` passed tests/build and uploaded `pool-live-trainer-debug`.
- GitHub Actions run #24 for commit `d4db700a7b261557b4f13a184e555a3d01255882` passed tests/build and uploaded `pool-live-trainer-debug` (artifact 17787813293).
- GitHub Actions run #19 for commit `819edba25a06f8f65c46e22dc78f0ba153308a32` passed the same test/build job and uploaded `pool-live-trainer-debug`.
- Android SDK tools emit an SDK XML v4 metadata warning; it has not blocked builds.
- Table geometry is axis-aligned and does not correct perspective skew. Cue direction needs a visible high-contrast in-game aim guide. Ball identity uses color/stripe appearance, not printed-number OCR. Spin is not detected.
- Pool friction and cushion restitution are not calibrated to observed outcomes. Even with future speed calibration, paths remain approximations until game-specific friction, spin and rebound behavior are measured.
- Android runtime behavior and actual iQOO 12 line alignment remain unverified on a physical device.
- `adb devices -l` returned no attached device, and this SDK installation has no Android emulator/system-image package. The reference APK was therefore not run dynamically.

## Last successful build/test

- Command: local Gradle 8.13, JDK 17, Android SDK 35: `testDebugUnitTest assembleDebug`.
- Last successful result: `BUILD SUCCESSFUL`; the latest local `testDebugUnitTest assembleDebug` completed in 15s. The tasks were up-to-date; the full local test report contains 32 tests, 0 failures, 0 errors. GitHub Actions run #24 passed for commit `d4db700a7b261557b4f13a184e555a3d01255882` and uploaded the debug APK artifact.
- APK: version 6.4 debug, arm64-v8a.

## Exact next steps

1. Commit and push the reference-analysis note and test, then confirm its GitHub Actions run.
2. Install on the iQOO 12 and verify MediaProjection startup, pass-through touch behavior and real trajectory visibility.
3. Reference calibration needs real reference-app shot captures and settled outcomes; the supplied APK alone did not expose equations or outcomes.
