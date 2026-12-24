# Reference 8 Ball Pool APK Analysis

## Scope and identity

The user supplied `base.apk` and `split_config.arm64_v8a.apk`. Analysis was limited to local package metadata, DEX-visible Android lifecycle code, archive entries, and non-invasive file-format checks. No app was installed or run, and no packer/protection was bypassed.

| Item | Evidence |
|---|---|
| Package | `com.miniclip.eightballpool` |
| App/version | 8 Ball Pool 56.36.3, version code 4100 |
| SDK | min 23, target 36, compile 36 |
| Native split | `arm64-v8a` |
| DEX | 18 numbered `classes*.dex` files plus an audience network DEX |
| Base APK SHA-256 | `FACB976C48E0FF6A5816CD084EC15A10180E8C8A94003AFFC91992338596FDAA` |
| ARM64 split SHA-256 | `4598904C8405DC03F73FB9EE8A6B5B55BD5F9DF689B3C68EC82583A96065025A` |

The launcher `EightBallPoolActivity` derives from `EightBallPoolBaseActivity`, which derives from Miniclip's `nativeJNI.cocojava`. In `onCreate`, the base activity passes `game-BPM-GooglePlay-Gold-Release-Module-4100` to `setNativeLibraryName` and selects a native renderer. The shared JNI activity creates a background loading thread. Its DEX-visible helper calls obfuscated native protection hooks around `System.loadLibrary` for the configured name. This identifies the Android Java layer as a lifecycle/loader bridge, not the billiards implementation.

The ARM64 split contains an 81,720,512-byte entry named `libgame-BPM-GooglePlay-Gold-Release-Module-4100.so`. Its first bytes are `E4 E5 97 90`; it does not have the ELF header (`7F 45 4C 46`) required for ordinary native-library disassembly. A sample had approximately 8 bits/byte Shannon entropy and yielded no meaningful printable strings. The exact format was not established; it may be encrypted, compressed, or otherwise transformed. `libloader.so` is a 7,656,904-byte AArch64 ELF, exports `JNI_OnLoad`, imports `mprotect`, and contains crypto-library strings including ChaCha20 and Poly1305. Those strings show crypto code is present in the loader, but do not prove how it is used for this game module. The large payload was not unpacked or decrypted.

The base APK includes UI/resource assets such as `.ccbi`, `.plist`, images, and localized text. A filename scan found no plainly named physics configuration for restitution, friction, trajectory, or collision. That does not prove such values are absent from opaque/native data.

## What the APK does and does not reveal

### Directly observed

- Package/version, architecture split, DEX layout, JNI activity inheritance, native renderer setup, native library entry names and sizes, and the non-ELF header of the large game payload.
- The user-provided APK is available for analysis locally. There is no attached device/runtime trace from the reference app.

### Inferred, with limits

- The core game/renderer is native and not recoverable from the visible Java activity code alone.
- The large non-ELF payload is transformed in a way that prevents ordinary disassembly. The DEX bridge calls protection hooks around loading it. Exact loader behavior and payload contents were not established.
- Pool physics likely executes inside the native game module, but the package evidence does not identify the exact algorithm or whether any particular shot calculation is client- or server-authoritative.

### Unknown from these files

- Ball mass, rolling/spin friction, restitution, cushion contact model, rail geometry, pocket capture logic, power-to-speed curve, spin coupling, discrete timestep, and the trajectory prediction/drawing algorithm.
- Whether the game's aiming guide is a physical path, a geometric guide, or a hybrid approximation.
- Any numerical calibration constants. No hidden values were inferred from asset names or substituted as facts.

## Current Pool Live Trainer model

The project already contains a generic, testable billiards model. It is not an extraction of 8 Ball Pool's proprietary algorithm.

1. Convert the aim direction into unit table-world coordinates.
2. Find the first object-ball circle intersected by the cue path; keep the guide detector's target ID and suppress prediction if another nearer ball shadows it.
3. Compute the contact normal and ghost-ball/collision point.
4. Resolve a normal impulse using `j = -(1 + e) * vRelNormal / (1/m1 + 1/m2)`. Tangential impulse, spin transfer, and throw are not modeled.
5. Integrate motion using `vNext = max(0, |v| - a*dt)` and `xNext = x + vNext*dt`; this constant-deceleration approximation yields ideal stopping distance near `v²/(2a)` before table boundaries.
6. At cushions, reverse the wall-normal velocity component and multiply it by cushion restitution. Stop after the configured contact limit (up to three).
7. Convert world points to overlay coordinates once and record Canvas visibility separately from predicted geometry.

Current `PhysicsConfig` values (`initialSpeedWidthsPerSecond=1.35`, rolling deceleration `0.78`, ball restitution `0.92`, cushion restitution `0.84`, timestep `1/120 s`) are provisional engineering defaults. They are not measured from the reference APK or calibrated against real 8 Ball Pool outcomes. Live shot-power detection is not available, so the app explicitly reports `POWER NOT DETECTED` and withholds speed-dependent travel/stopping paths. Spin input and spin physics are not implemented.

## Tests and comparison status

Existing physics tests cover straight equal-mass hits, cut shots and cue deflection, no impulse while separating, 1/2/3 cushion contact limits, coordinate bounds, pocket capture, blockers, and target mismatch suppression. An additional test verifies that calibrated speed samples change stopping distance approximately quadratically; it does not assume the HUD percentage itself is speed.

The newest app debug ZIP contains 1,476 frames. It has 53 aim/prediction frames with unit aim vectors, matching target IDs, and visible cue-to-collision lines. Those are Pool Live Trainer outputs, not reference-app predictions or observed outcomes. Its `actual_outcomes.csv` is blank, so it cannot establish error against actual ball travel. The single saved screenshot is a Game Over result screen, not a shot-power calibration frame.

Therefore no reference-versus-prediction error, friction fit, power curve, spin fit, or cushion calibration can honestly be reported yet. The APK alone does not supply output/ground-truth pairs, and the opaque game payload did not expose the physics implementation through the inspected files.

## Next evidence needed for calibration

- Run representative shots in the reference app and capture each initial ball state, selected direction/power/spin, plus the settled final ball positions. Do not use a Game Over/menu capture as a shot sample.
- Include a range of shot powers, straight and cut collisions, and 1–3 cushion cases. Record the table crop/transform for each sample.
- Fit power-to-speed, rolling deceleration, ball restitution, cushion restitution, and any spin terms to measured outcomes; keep training and held-out shots separate.
- Validate the instrumented overlay on the iQOO 12. No device was connected during this APK analysis.
