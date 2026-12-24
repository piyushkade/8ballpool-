# Pool Live Trainer Project Status

## Completed and verified locally

- Fixed the physics path coordinate conversion that applied the table aspect ratio twice, and added regression coverage for bounded paths and cushion contacts.
- Maps captured crop pixels to the overlay using capture/display dimensions, crop offset, and the overlay's measured screen origin.
- Added live alignment and pipeline diagnostics: raw capture pixels, table-local normalized coordinates, overlay pixels, table bounds, tracked ball centers/radii, aim vector, selected target, ghost ball, collision point, prediction confidence, and ordered object/cue cushion contacts.
- Added **Copy latest coordinates**. The copied values come from the same analyzed frame submitted to the prediction renderer.
- Added opt-in structured recording with JSONL, ball CSV, trajectory CSV, physics parameters, timestamps, capture and display geometry, pockets, detection status, and a blank actual-outcomes CSV template.
- Added one-shot annotated screenshot capture via **SAVE DEBUG DATA**. Routine structured recording does not save screenshots. ZIP export uses Android's user-selected document destination; there is no automatic upload.
- Bumped the Android app to version 6.2, version code 8.
- Added a recorder/export unit test. Local suite: 20 passed (14 physics, 3 tracking, 2 capture transform, 1 recorder/export); 0 failures and 0 errors.
- Local Android build completed successfully with JDK 17, Gradle 8.13, Android SDK 35, and OpenCV 4.9.0.

## Pending

- Push the current source and workflow update to GitHub and verify its Actions run.
- Install and visually validate on iQOO 12. No Android device is attached to this workspace.
- Replay the gameplay review as video if the video file is uploaded; only its pasted text is currently available.

## Current errors and limitations

- No current local compilation or unit-test failures.
- The Gradle wrapper download timed out in this environment; the already-installed local Gradle 8.13 was used successfully.
- Android SDK tools report an SDK XML v4 metadata warning; it does not block the build.
- Real gameplay detection and line alignment have not been visually verified. Unit tests cannot establish the visual detector's accuracy on an iQOO 12 frame.
- Table detection uses axis-aligned bounds and does not correct perspective skew. Cue direction depends on a visible high-contrast game aim guide.
- Ball identity is based on color/stripe appearance, not OCR of printed numbers. Spin, exact shot power, and game-specific friction/cushion response are not recoverable reliably from a single screenshot, so physics paths remain approximate.
- The debug APK is built for arm64-v8a, matching iQOO 12; other ABIs are not included.

## Last successful build/test

- Command: local Gradle 8.13 `--no-daemon testDebugUnitTest assembleDebug` — `BUILD SUCCESSFUL`.
- Tests: 20 passed; 0 failures; 0 errors.
- App version: 6.2 (version code 8), debug APK.

## Exact next steps

1. Push this commit to `main` and confirm GitHub Actions completes the unit tests and APK build.
2. Install the APK on iQOO 12, grant overlay and capture permissions, then inspect live coordinates and line alignment during actual gameplay.
3. Use **SAVE DEBUG DATA** and **Export debug ZIP** to share a selected frame when detector or physics calibration is needed.
