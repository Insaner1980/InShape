# InShape

Offline personal workout journal for Android, Kotlin and Jetpack Compose. The journal follows the [implementation plan](docs/superpowers/plans/2026-11-13-inshape-implementation-plan.md), with the [visual redesign](docs/redesign/implementation-plan.md) and [monochrome redesign and workout clock](docs/redesign-monochrome/implementation-plan.md). See the [implementation verification](docs/verification/implementation-verification.md) and [monochrome verification](docs/verification/monochrome-verification.md) for checks and platform limitations.

Build with Android Studio or run the Gradle Wrapper with JDK 21 and Android SDK 37. Use `.\gradlew.bat` in Windows PowerShell or `./gradlew` on macOS and Linux. Run `:app:assembleDebug` to build `app/build/outputs/apk/debug/app-debug.apk`. Use `:app:testDebugUnitTest` for unit tests and `:app:lintDebug` for lint.

The verified build uses JDK 21. Install with `adb -s <device> install -r app/build/outputs/apk/debug/app-debug.apk` and open InShape. A normal installation starts with an empty journal. No account or internet access is required. The Android build tools download pinned dependencies on the first build.

Create exercises and machine settings in Library, then create a routine or start an empty workout. Exercise details show bundled equipment artwork or a previously saved photo. Completed sets, quick completion and manual duration are separate from planned targets. Optional Before, After and Next day check-ins keep missing scores distinct from zero. History supports past entries, corrections and deletion; Progress uses recorded work only.

### Programs

Open **Library → Routines → Programs** to browse the three Finnish eight-week programs and their movement guides. The catalog is based on the supplied Finnish program templates. It keeps the original workouts, timings, alternatives and source attributions. The 19 locally bundled WebP illustrations are shared by all programs. **Use program** saves the program with its current movements in one tap. **Edit program** lets you add or remove movements. **Today** starts the selected day in one tap. **Prepare workout** saves optional loads, repetitions, equipment and workout mode for that day in advance. Starting on Today keeps the timer on screen. Tap the running workout card to open its exercises, or long-press it to confirm cancellation. Standard, short and lighter workouts keep their planned targets separate from recorded sets. Complete a workout with performed work to advance the rotation.

Settings provides local reminders, a real home-screen widget, separate Health Connect capabilities, full backup/restore and selected CSV/PDF exports. Health Connect requires an available provider and explicit permissions. Reminders use inexact Android alarms and may be delayed. Restored reminders and external sharing require confirmation on the destination device. The full backup uses format version 5 and includes original photos and program data. InShape can restore backups from versions 1 through 4. CSV and PDF exports are reports.

Debug-only reference fixtures use a separate database and asset root, a fixed clock and disabled platform integrations. Open one explicitly with:

```powershell
adb -s <device> shell am start -n com.emmah.inshape/.demo.DemoActivity --es state TodayWithActiveWorkout
```

Other states: `ActiveWorkoutPartiallyDone`, `FinishSummary`, `ExerciseWithSetup`, `CheckInAfter`, `ProgressWithHistory`, `HistoryNovember`, `LibraryRoutineExpanded`, `SettingsConfigured`, `Empty`, `SparseHistory`, `FailedSave`. DemoActivity is excluded from release builds. The ordinary launcher always opens the user's journal.

Device tests: build `:app:assembleDebug :app:assembleDebugAndroidTest` and install both APKs on the selected test device. The opt-in `-PassistantTestInstall=true` builds a separate `com.emmah.inshape.assistanttest` installation and matching test APK, with its own storage and permissions. Run `adb -s <device> shell am instrument -w -r com.emmah.inshape.assistanttest.test/androidx.test.runner.AndroidJUnitRunner` for that build. The provider test requires exercise access, and the notification test requires notification permission. Use isolated data for fixture and recovery tests.

For supported-provider checks, run `HealthProviderTest#aDeniedHealthPermissionLeavesLocalJournalUsable` before granting access. Grant `android.permission.health.WRITE_EXERCISE` and `android.permission.health.READ_EXERCISE` to the test installation with `adb shell pm grant`, then run `HealthProviderTest#bRealProviderStoresUpdatesAndDeletesOneIdentity` in a separate instrumentation invocation after the grants have propagated. Revoke write access and rerun the denied case to check revocation. The full API 26 suite skips these two provider-only cases.

Toolchain: AGP 9.5.1, Gradle 9.8.2, Kotlin/Compose compiler 2.4.21, KSP 2.3.13, Compose BOM 2026.09.00, Room 2.8.5. Minimum Android API 26. Dependencies are pinned in `gradle/libs.versions.toml`; no preview libraries are used.

Version and compatibility sources: [AGP](https://developer.android.com/build/releases/agp-9-5-0-release-notes), [Kotlin](https://kotlinlang.org/docs/releases.html), [KSP](https://github.com/google/ksp/releases), [Compose BOM](https://developer.android.com/develop/ui/compose/bom), [Room](https://developer.android.com/jetpack/androidx/releases/room), [Health Connect](https://developer.android.com/jetpack/androidx/releases/health-connect). Selected versions were checked on 13 November 2026. AndroidX manifests and build metadata validate the API floor during assembly.

## Design system

The app supports System, Light and Dark appearance in Settings. The choice applies immediately, persists on this phone, and is deliberately excluded from journal backups. The launcher widget follows the system theme. Android forced dark is disabled.

`ui/theme/InShapeColors.kt`, `Type.kt`, `Dimens.kt`, `Shapes.kt` and `ui/components/` define the shared colours, typography, spacing, shapes and controls. InShape bundles [Inter](docs/redesign-monochrome/OFL-Inter.txt) for body text and [Anton Regular](app/src/main/assets/OFL-Anton.txt) for display headings and principal values, both under the SIL Open Font License. The workout timer uses tabular Inter figures. Both themes use greyscale surfaces and ink actions. The first unfinished set and the latest point in the workout trend use a brighter red than the error and destructive-action roles. Outlines, inset fills and hairlines replace shadows.

The bottom tabs are Today, History, Library and Music. Progress lives inside History. In Music, choose a folder, play songs directly or build playlists. The same player is available in an active workout, from the media notification and on the lock screen. Music stays on this device and is independent of journal backup and restore. See the [Music plan](docs/superpowers/plans/2026-11-18-inshape-music-player.md) and [verification](docs/verification/music-player/README.md).

The active workout clock derives from its recorded start and appears in the workout, Today, the ongoing system notification and the home-screen widget. Finish captures the end instant into a persistent draft, then Save workout confirms the timing and opens the optional After check-in. Notification dismissal is remembered for that workout.

Today offers the active workout or the least recently completed routine. Workout logging keeps its main action pinned below the scrollable content. History uses a calendar date picker and compact records. Progress separates recorded work from planned targets, draws missing observations as gaps, and distinguishes pain and stiffness with solid and dashed lines. Appearance, backup/restore formats, and journal data remain separate.
