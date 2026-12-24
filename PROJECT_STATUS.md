# Pool Live Trainer Project Status

## Completed and verified

- Re-read the gameplay review and inspected the existing V6 source. The review was provided as text; no 27-second video file was present in the available attachments.
- Found and fixed a physics coordinate bug: simulated world-space path points were converted to normalized screen coordinates inside the simulator and converted a second time by its caller. Vertical coordinates could therefore be multiplied by the table aspect ratio twice and end up outside the table.
- Added one explicit capture-to-overlay transform using captured image size, display size, crop origin, and the overlay view's measured on-screen origin. Capture crops are preserved when the ImageReader image is converted to a bitmap.
- Added a persisted alignment-diagnostics switch showing table bounds, ball centers/IDs/radii, aim vector, capture/display dimensions, overlay origin/scale, and cushion contact labels C1/C2/C3 (Q1/Q2/Q3 for the cue's post-collision path).
- Rendered each tracked ball's measured radius and displayed the ghost-ball position.
- Added regression coverage for world-to-screen physics conversion, cushion contacts staying on the playable bounds, and capture/overlay scale, crop, and inset mapping.
- MediaProjection lifecycle and POOL overlay fixes remain integrated; Android Studio project and GitHub Actions workflow remain in the repository.

## Pending

- Install and validate the new APK on iQOO 12 with actual 8 Ball Pool gameplay. No Android device is attached to this workspace.
- Replay the user's 27-second video as a repeatable input if the video is uploaded; the current attachment contains only the review text.

## Current errors and limitations

- No current local compile or test failures.
- The latest fixes have not been visually validated on real gameplay frames. Unit tests cannot establish that the detected table, balls, or cue guide align with the game artwork.
- Table detection currently uses the green-cloth contour's axis-aligned bounds and does not apply a perspective homography. A skewed or unusual table view may require a corner-based transform once real frames are available.
- Cue direction requires a visible high-contrast in-game guide. Ball identity uses color/stripe classification, not OCR of printed numbers.
- Spin, exact shot power, game-specific friction, and cushion response remain approximate because those inputs cannot be reliably inferred from a static frame.
- The local SDK manager emits an SDK XML version warning (metadata v4 versus tool support through v3); it does not prevent the build.
- The debug APK targets `arm64-v8a`, matching iQOO 12; other ABIs are not included.

## Last successful build/test

- Command: `gradle --no-daemon testDebugUnitTest assembleDebug` — `BUILD SUCCESSFUL` in 55 seconds.
- Unit tests: 19 passed (14 physics, 3 tracking, 2 coordinate transform); 0 failures and 0 errors.
- Toolchain: JDK 17, Gradle 8.13, Android SDK 35, OpenCV 4.9.0.
- This build includes the coordinate/physics fixes, diagnostics, and app version 6.1. A GitHub Actions run for the updated commit is pending.

## Exact next steps

1. Commit and push the tested V6.1 code and status update to `main`.
2. Confirm GitHub Actions passes and uploads the V6.1 APK.
3. Copy the version 6.1 APK and complete source archive into `outputs/`.
4. Install on iQOO 12; enable alignment diagnostics and verify capture/overlay mapping, table and ball centers, cue/object paths, and every visible cushion contact.
5. If uploaded, replay the actual gameplay video and tune detection against its real frames rather than synthetic assumptions.
