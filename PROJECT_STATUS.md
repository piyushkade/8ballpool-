# Pool Live Trainer Project Status

## Completed and verified locally

- Rejected overfull candidate scenes instead of feeding more than 16 ball-like detections into tracking and shot physics. The rejection is explicit and clears stale tracks.
- Tightened circle radii, cloth/color appearance checks and duplicate rejection. Tracks older than two missed frames no longer appear as current detections; matching uses velocity-predicted positions.
- Aim vectors are now converted from the legacy table-normalized axes to a unit table-world vector before reaching physics. Physics uses the same selected target as the guide detector and suppresses a prediction if that target is blocked or missing.
- Fixed render visibility diagnostics: path visibility compares mapped coordinates with the full overlay view bounds, and reports actual `Canvas.drawPath` calls, mapped points inside the table/view, plus static test-line draw status.
- Added a compact pipeline panel and an independent dashed `OVERLAY TEST LINE · NOT A PREDICTION` setting. The line does not depend on ball detection or physics; it still requires detected table bounds for placement.
- Added explicit power-aware physics input and calibration interpolation from measured power/speed samples. When power is not available, the app shows `POWER NOT DETECTED`, draws the direction-to-collision geometry, and withholds travel/stopping paths rather than using an invented speed.
- Added unit coverage for recorded aim-vector conversion, target mismatch suppression, missing power behavior, calibration interpolation, tracked-frame rejection rules, overlay coordinate mapping, renderer report export, and existing physics behavior.
- App version is 6.3 (version code 9).

## Input data findings (JSONL/CSV only)

- The two supplied sessions contain 1,220 and 941 structured frames. The screenshots the user identified as invalid were excluded from this review.
- Recorded ball counts have medians of 47 and 45, with maxima of 73 and 83. These counts exceed the 16-ball physical limit and would now be rejected at the live-analysis safety gate.
- Of frames with aim and prediction target IDs, the recorded IDs disagree in 13/39 and 14/23 cases. The current engine now ties prediction selection to the cue-guide target and suppresses target switching.
- The old logged aim magnitudes were approximately 0.002, because their components were divided by independent table width and height. New aim vectors are unit table-world values; a regression test uses frame 1213's recorded vector and table aspect.
- Recorded cue-initial paths commonly had only two points. That is the direct line to first collision; recorded object paths often stopped after two to five points because the stored track set contained many candidates and blockers.
- These are baseline dataset measurements. They do not prove new image detections are accurate; invalid screenshots were not used to rerun vision.

## Pending features and validation

- No reliable shot-power bar detector can be established from the available input: structured records do not contain power-bar pixels, and the user asked that the supplied screenshots not be checked. The app currently reports power as unavailable. No calibrated speed-dependent object/cue travel, rebound distance, or stopping point is shown until a valid meter reading and measured calibration are available.
- A measured calibration profile is not yet configurable in the Android UI. `ShotPowerCalibration` only interpolates between provided observations and refuses extrapolation.
- Install and visually validate capture, transparent pass-through, test-line placement and trajectory visibility on the iQOO 12. No physical phone is attached to this workspace.
- Validate table and ball detection against a valid gameplay frame/video before claiming detection accuracy or tuning thresholds further.

## Current errors and limitations

- Final local run: `testDebugUnitTest assembleDebug` passed, 30 tests, 0 failures, 0 errors.
- GitHub Actions run #19 for commit `819edba25a06f8f65c46e22dc78f0ba153308a32` passed the same test/build job and uploaded `pool-live-trainer-debug`.
- Android SDK tools emit an SDK XML v4 metadata warning; it has not blocked builds.
- Table geometry is axis-aligned and does not correct perspective skew. Cue direction needs a visible high-contrast in-game aim guide. Ball identity uses color/stripe appearance, not printed-number OCR. Spin is not detected.
- Pool friction and cushion restitution are not calibrated to observed outcomes. Even with future speed calibration, paths remain approximations until game-specific friction, spin and rebound behavior are measured.
- Android runtime behavior and actual iQOO 12 line alignment remain unverified on a physical device.

## Last successful build/test

- Command: local Gradle 8.13, JDK 17, Android SDK 35: `testDebugUnitTest assembleDebug`.
- Result: `BUILD SUCCESSFUL`; 30 tests passed; 0 failures; 0 errors. `git diff --check` also passed. GitHub Actions run #19 also passed and uploaded the APK artifact.
- APK: version 6.3 debug, arm64-v8a.

## Exact next steps

1. Install on the iQOO 12 and verify MediaProjection startup, pass-through touch behavior, static test-line placement and real trajectory visibility.
2. Power-meter detection requires a valid gameplay capture that shows the meter. Calibrated speed/stopping predictions also require observed shot outcomes at multiple power settings.
