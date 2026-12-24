# Pool Live Trainer

Pool Live Trainer is a native Kotlin Android overlay for learning and reviewing 8 Ball Pool shots. It captures the screen only after Android's MediaProjection consent prompt and only draws a prediction when the visible table, balls, and aim guide pass confidence checks.

## Included features

- Foreground MediaProjection service with the Android 14+ media-projection type and callback lifecycle.
- Draggable green POOL bubble; tap it to pause or resume analysis.
- Separate full-screen transparent, non-touchable prediction window and touchable bubble window.
- Screen rotation resize for the virtual display and capture surface.
- OpenCV table candidate detection using cloth segmentation plus rectangularity and aspect checks.
- Six-pocket candidate checks using dark-region measurements near the detected table edges.
- Hough-circle ball candidates, color/stripe family classification, and confidence scores.
- Temporal nearest-neighbour ball tracks with smoothed positions and measured velocity.
- Cue direction from a visible bright in-game line that aligns with a detected ball. The app refuses to guess when it cannot find a reliable line.
- Normalized ghost-ball geometry, equal-mass impulse response, cue-ball and object-ball paths, rolling deceleration, cushion restitution, pocket capture, and up to three cushion contacts.
- Explicit capture-image to overlay-canvas mapping, including image crop offsets, display scaling, and the overlay's actual screen origin.
- Detection and prediction paths rendered over the game, with distinct cue/object paths, ghost ball, C1/C2/C3 cushion markers, confidence and blocking warnings.
- Optional alignment diagnostics for the detected table bounds, ball IDs/centers/radii, cue direction and coordinate transform.
- Live numerical debug panel with raw capture pixels, normalized table coordinates, overlay pixels, table bounds, all tracked balls, aim vector, target, ghost ball, predicted collision, and ordered C/Q cushion contacts.
- Copy latest coordinates from the app at any time; values are generated from the current analyzed frame used for rendering and prediction.
- Opt-in structured JSONL/CSV recording in the app-specific documents folder, with capture/crop/display geometry, density, pockets, detections, aim, predictions, model parameters and status. Structured recording is off by default.
- `SAVE DEBUG DATA` captures one selected annotated screenshot and its structured frame; it does not continuously record screenshots. `Export debug ZIP` writes a ZIP to a location the user selects. Data is never uploaded automatically.
- A blank `actual_outcomes.csv` template keeps observed outcomes separate from calculated paths for later calibration.
- Physics, tracking and coordinate-transform unit tests; GitHub Actions runs tests and uploads a debug APK.

## Build and install

Requirements: Android Studio or JDK 17 with Android SDK platform 35. The project includes Gradle 8.13 wrapper scripts.

```powershell
./gradlew.bat testDebugUnitTest assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Open the app, allow **Display over other apps**, approve Android's screen-capture dialog, then open 8 Ball Pool. Turn on **Show alignment diagnostics** to see live raw and normalized coordinates. Use **Copy latest coordinates** or **Export debug ZIP** in the app. Structured recording is opt-in; press **SAVE DEBUG DATA** to save one annotated diagnostic frame. Use **Stop** in the app or the foreground-service notification to end capture. GitHub Actions runs the tests and builds the same debug APK as a downloadable artifact.

## Model and technical limitations

- Ball type/number recognition is color and stripe based. It is not OCR of the number printed on a ball, and the visual classifier has not been validated against iQOO 12 gameplay frames.
- Cue direction requires a visible high-contrast in-game guide line. If the game hides it, the app reports that and suppresses the shot prediction instead of inferring an aim from ball placement.
- Spin, exact shot power, game-specific friction, and cushion behavior are not observable from a single screenshot. Defaults are exposed in `PhysicsConfig`; displayed paths are approximate and never claim 100% accuracy.
- Table and pocket confidence comes from image geometry and dark-region checks. Menus, unusual table skins, animations, effects, or an Android capture that excludes the game can lower confidence or prevent detection.
- Physics paths are now converted from table world coordinates to screen coordinates once. The simulator and coordinate transform have unit tests, but visible cushion alignment has not been checked against a recorded gameplay frame.
- The local project and GitHub Actions build pass. Touch pass-through, actual game capture, frame rate, and detection accuracy still require an iQOO 12 run; no phone is attached here.
- The review message arrived as text only; no 27-second video file was present in the available attachments, so frame-by-frame video validation could not be performed.

## Project status

See [PROJECT_STATUS.md](PROJECT_STATUS.md) for tested work, remaining device checks, errors, and next steps.
