# MSM Memory Solver (Android)

Native Kotlin Android Studio project for assisting with the My Singing Monsters memory-card mini-game. It uses MediaProjection for screen frames, OpenCV for purple-card/grid detection and visual matching, and an AccessibilityService gesture for taps. No root access, web view, or HTML UI is used.

## Requirements
- Android Studio Ladybug or newer
- JDK 17
- Android SDK 35 (the app's `minSdk` is 29 / Android 10)
- Internet access on the first Gradle sync to fetch AndroidX, Material Components, and OpenCV 4.10.0

## Build
1. Unzip the project.
2. In Android Studio choose **Open** and select the `MSMMemorySolver` directory (the one containing `settings.gradle.kts`).
3. Allow Gradle sync and install the Android SDK 35 platform if prompted.
4. Select the `app` run configuration and build with **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
5. The debug APK is normally written to `app/build/outputs/apk/debug/app-debug.apk`.

## First-run setup
1. Install and open the app.
2. Tap **Разрешить захват экрана** and approve Android's MediaProjection dialog. Android requires this approval each time a new capture session starts.
3. Tap **Включить управление касаниями** and enable **MSM Memory Solver** in Android Accessibility settings. Return to the app.
4. (Optional) Grant display-over-other-apps permission and enable the floating panel.
5. Open My Singing Monsters, enter the memory mini-game, return to the solver if needed, and press **НАЧАТЬ АВТОПРОХОЖДЕНИЕ**. Keep the game visible and the screen awake.
6. Use **ОСТАНОВИТЬ** or the floating panel to stop.

## Recognition and calibration notes
- The detector thresholds saturated purple card backs in HSV, clusters card centers into a lattice, and reconstructs face-up positions from missing backs. It re-detects rows, columns, spacing, and card count from each board; it does not assume a fixed number of cards.
- The solver supports nine stages, starting with a 2×2 field (4 cards) and adapting as the field grows. The supplied level-9 screenshot appears to show a 10×5 field (50 positions); this is a reference observation, not a hard-coded board size.
- The level counter advances only after the current board is solved and a different board is detected, avoiding an increment merely because the same board was redrawn.
- The recognizer compares a central crop using a 2D HSV histogram and a normalized grayscale thumbnail. The thresholds are conservative to reduce false matches. Different game themes, strong animation overlays, unusual display color filters, or cards with near-identical art may require tuning in `MonsterRecognizer.similar()` and HSV bounds in `GameBoardDetector`.
- Set the action delay to a higher value (700–1000 ms) on slower devices or when card-flip animations are long. The game must accept ordinary screen taps at the detected card centers.
- Android may revoke MediaProjection after the user stops sharing, the process is killed, or the OS changes projection state. Re-grant capture from the main screen.

## APK conversion note
This ZIP is an Android Studio source project, not an APK. A generic “ZIP to APK” converter cannot reliably compile Android source projects. Build it with Android Studio / Android Gradle Plugin using the steps above. The installable package is `app/build/outputs/apk/debug/app-debug.apk`.

## Important limitations
This is a functional baseline, not a guarantee of unattended completion on every device/game build. The supplied reference screenshot shows one board layout only; no complete set of screenshots for all nine levels or the game's animation timing was supplied. The detector and matching thresholds therefore need on-device validation. The game can also present UI dialogs, ads, level transitions, or card layouts that differ from the reference; stop the bot before interacting with those screens. The service deliberately does not bypass Android's permission model.

## Project structure
- `MainActivity.kt` — setup and control UI
- `capture/ScreenCaptureService.kt` — MediaProjection foreground service
- `automation/AccessibilityAutomationService.kt` — tap gestures
- `vision/GameBoardDetector.kt` — card lattice and face-up detection
- `vision/MonsterRecognizer.kt` — visual signatures and matching
- `solver/MemorySolver.kt` — memory state machine
- `overlay/OverlayService.kt` — optional floating start/stop panel


## Build APK from a phone with GitHub Actions
1. Create a GitHub repository and upload the **contents** of this folder (including the hidden `.github` folder).
2. Commit the files to the `main` branch.
3. Open the repository's **Actions** tab and select **Build MSM Memory Solver APK**.
4. If prompted, tap **Run workflow**.
5. Open the completed run and download the artifact named `MSM-Memory-Solver-debug`.
6. Extract the downloaded artifact ZIP; install `app-debug.apk` on the Android phone.

The workflow uses JDK 17 and Gradle 8.9 to build the debug APK on GitHub's runner.
