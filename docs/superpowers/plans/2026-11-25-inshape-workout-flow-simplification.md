# InShape implementation plan for simpler workout logging

**Handoff for the next chat | 25 November 2026 | C:\Dev\InShape**

Implement the 18 findings below in the existing Android app. The owner uses InShape personally, speaks Finnish and wants to prepare at home, start the clock with one tap at the gym, and open the exercises only when she chooses. A visit spent using the timer alone is a real gym visit. The implementation should make that journey possible while preserving detailed logging, program editing and all existing personal data.

The English prose is for the implementer. Quoted Finnish strings describe the intended UI. Reuse existing localized resources where they already express the action correctly.

## Start from the right baseline

1. Read the current project instructions and inspect the branch, status and affected diffs before editing. At drafting time the branch was `codex/inshape-ui-polish` with uncommitted changes across navigation, program preparation, persistence, UI layout and tests. Some required behavior exists only in the working tree. Carry that work forward. If the new chat opens another checkout, locate the correct working tree before implementing. Follow the owner's feature-branch, commit, push and PR rules.
2. Inspect `app/build.gradle.kts`, `AppContainer.kt`, `navigation/AppNavigation.kt`, `data/JournalRepository.kt` and their focused tests. Kotlin, Jetpack Compose, Navigation Compose, Room and the existing serialized write queue already support these flows. The supported personal device for this work is a Pixel 9 running Android 17. Use the existing build configuration.
3. Give the owner a brief Finnish update with the observed baseline and validation approach, then proceed with implementation if requested in the new chat. This document records planned work. Verify each result in that implementation session.
4. Recheck these existing behaviors first: all three bundled programs enroll in one tap with their supplied exercises, preparation can save optional loads and reps without starting a workout, and **Aloita treeni** leaves Today visible with a running timer. Tapping the active card opens tracking. Long-pressing the card opens the cancellation confirmation directly. **Jatka** dismisses it, **Peru treeni** discards only that session. The previous pass tested these behaviors on the Pixel using isolated data. Preserve them, including the accessible long-click action.
5. Use an isolated journal for every test that creates, completes, discards or restores a workout. The personal installation on the Pixel uses `com.emmah.inshape`. A prior authorization to remove one specific accidental workout does not apply to later sessions.

Unless otherwise stated, source paths below are relative to `app/src/main/java/com/emmah/inshape/`. Test class names refer to existing suites in `app/src/test`, `app/src/sharedTest` or `app/src/androidTest`.

## Product decisions used by this plan

| User action | Expected result |
|---|---|
| Use a program at home | Select it immediately. Start the clock only after an explicit start action. |
| Prepare a workout | Inspect or change optional targets, equipment or mode. Saving returns to Today with the program ready. |
| Tap start on Today | Create or reuse one active session and show the running clock in place. |
| Tap the active card | Open that session's exercise list. Back returns to the running clock. |
| Long-press the active card | Offer cancellation with the existing explicit destructive confirmation. |
| Tap a pending exercise | Make it current. Preserve every entered value and leave the previous exercise available. |
| Finish an exercise | Record the user's actual entries for this exercise, allow quick completion and leave the workout running, including after its last exercise. |
| Finish and save the workout | Save the visit and its duration. Ordinary valid sessions require one finish action in tracking. Any optional check-in remains available separately. |
| Switch program week | Change the training week explicitly. Program-day rotation follows the existing performed-work rule. |

Two proposed defaults resolve ambiguities in the review. A timer-only visit counts towards weekly attendance and leaves the scheduled program day available for the next visit. This avoids advancing a six-exercise program when no exercise was recorded. Existing historical note-only entries retain their original attendance semantics. These are implementation defaults, not claims about earlier user decisions.

## Phase A — Workout recording and completion

Implement findings 1–5 together at the data boundaries, then connect the UI. Changes to the meaning of a completed set or visit propagate to history, statistics, exports and integrations.

### 1. Save a timer-only gym visit and count it once

**Current behavior.** `feature/workout/FinishDraft.kt::nothingRecorded` and `JournalRepository.finishWorkout` require performed work or a note. `data/JournalModels.kt::qualifiesForAttendance` currently requires a completed session with performed work. Entering a note can save a timer-only session today but does not count it as attendance.

**Implementation.** Resolve and validate the real timing using existing start, end, zone, correction and manual-duration logic. Allow an explicit finish with positive duration and zero logged exercises, both for a free workout and for a program full of untouched planned exercises. Use actual elapsed seconds for this decision. The display formatter rounds to minutes and must not reject a short positive visit. Keep the existing route for times that genuinely need review. Preserve the ability to save a note-only entry with unknown duration. A blank past draft with neither time, work nor note is still a draft.

Record the distinction between an intentionally saved timed visit and historical note-only data. A default-false persisted flag on the workout row is sufficient if the current model still cannot express it. Set it as part of the same successful finish transaction for a newly saved duration-only visit, including one with an optional note. Count a completed visit with performed work or a qualifying saved duration once. Use the same rule on Today, in History summaries and in visit-count charts. Keep exercise statistics, progression evidence, records and set exports based on actual work. A timed visit has zero completed exercises. A cancellation contributes nothing. Check how correcting or clearing the only qualifying duration affects attendance.

Trace every consumer of `qualifiesForAttendance`, particularly `HealthSharing.eligible`, assistant journal evidence, previous-workout selection and library summaries. Preserve existing external-sharing eligibility for workouts without performed exercises in this change. Counting a gym visit locally must not silently enqueue a new category of Health Connect uploads. Leave `advanceProgram` tied to performed program work.

**Acceptance.** Start a six-exercise program, advance the test clock by 30 minutes, finish without entering data. History contains one 30-minute session, the week's count increases by one, no set or check-in is invented and the same program day is ready. Repeat with a 20-second free workout, with a manual past duration and with two rapid finish taps. Reopen the database and verify the result.

### 2. Give finishing the workout and finishing an exercise distinct actions

**Current behavior.** In `feature/workout/WorkoutScreen.kt`, the header opens the finish flow. The bottom action calls `completeCurrentExercise` and also opens finish when the queue is exhausted. On the last exercise both controls can read **Lopeta**.

**Implementation.** Use one workout-level **Lopeta ja tallenna** action in live tracking. Use **Liike tehty** whenever the bottom action completes a current exercise, including the last one. After completing the last exercise, show completion progress with the session still active and the finish action reachable. Preserve **Lisää liike** for an empty workout. Keep the past-entry editor's existing save semantics separate.

Route the ordinary finish through the existing repository transaction with a captured tap timestamp, double-submit protection and navigation on success. Reuse the finish editor for an actual timing error, an unresolved note conflict, or an explicitly requested correction. Keep notes, corrections and optional post-workout feedback reachable. Explicitly handle an existing finish draft on upgrade or re-entry so manual times or notes survive. Opening a notification or a deep link to the finish screen is navigation only. A screen being displayed must never commit a workout. On a write failure, retain the active session and offer retry.

**Acceptance.** With one untouched exercise remaining, finishing the session saves it with that exercise unperformed. Completing that exercise instead keeps the timer running until the user finishes the session. Back, rotation, a stale notification and repeated taps cannot insert a second visit or mark an unrelated workout finished.

### 3. Start any pending exercise by tapping its row

**Current behavior.** `WorkoutScreen.kt::RemainingWorkoutItems` shows read-only pending rows. **Ohita nyt** changes order or disposition. `Workout.currentItem()` already honors `WorkoutEntity.currentItemId`.

**Implementation.** Make pending rows actionable and expose a descriptive accessibility action. In the repository, atomically select an item by its stable ID after verifying workout ownership, active state and pending disposition. Update the current item and normal revision bookkeeping. Preserve list order, drafts, completed sets, duration input and previous dispositions. Reuse existing scroll/focus behavior to bring the newly selected exercise into view. Keep skip, substitute and reopen as distinct operations.

**Acceptance.** In **Rauhallinen aloitus**, type a value for Jalkaprässi, tap Ylätalja, complete or partly record it, then return to Jalkaprässi. Its draft is intact and neither exercise was accidentally skipped. Reopening the app restores the selected exercise. A stale tap on a removed item cannot select another row.

### 4. Record an explicitly entered result when finishing the exercise

**Current behavior.** Program preparation, routines and previous values can prefill `SessionSet.rawLoad/rawReps`. `SetRow.kt` also stores manual input there through `saveSetDraft`. The checkmark calls `setSetCompleted`, whereas `markItemDone` can record a quick completion with none of those values recorded as results.

**Implementation.** Track which fields the user actually edited during this session. Use explicit persistent edit provenance per set, such as two boolean columns for load and reps, defaulting to false. Comparing a raw string with a suggestion is insufficient because the user may enter the same value intentionally. Mark the corresponding field on real user edits. Initial population, copying a previous set, repeat, program preparation, substitutions and progression suggestions must initialize or reset the relevant provenance correctly. Preserve provenance through switching exercises, process recreation and active-session backup/restore. Reopening or undoing a completed set must not automatically re-complete the old result.

On **Liike tehty**, validate the pending rows with explicit nonblank input and commit their actual fields, then complete the movement in one transaction. A touched-and-cleared field contributes no value. Use the existing decimal and positive-rep parsers. When the user typed only reps, do not silently record an untouched suggested load. The explicit row checkmark may still confirm its displayed values as today. Already checked rows keep their timestamps and values. If no set was entered, retain quick completion. For work entered on other pending exercises, finishing the entire visit must preserve valid explicit results without marking those exercises done. Put invalid input in focus with its specific error before committing. A retry must not duplicate sets or count work twice.

**Acceptance examples.**

| Prepared values | Gym action | Persisted result |
|---|---|---|
| 20 kg and 12 reps | Only run the timer | No performed set |
| 20 kg and 12 reps | Tap **Liike tehty** without editing a row | Quick movement completion, no invented 20 kg set |
| 20 kg and 12 reps | Explicitly enter 10 reps, then complete the exercise | 10 actual reps, no inferred actual load |
| 20 kg and 12 reps | Enter both 20 kg and 12 reps again, then complete | One performed set with both values |
| Two empty sets | Enter 12,5 kg and 8 reps in one, check it, then complete | One performed set, normalized load, untouched row stays unperformed |
| One valid and one invalid edited row | Complete the exercise or finish the session | Show the invalid field, retain drafts, commit neither the batch nor the finish |

### 5. Make post-workout feedback genuinely optional

**Current behavior.** `feature/workout/FinishScreen.kt` supplies `EffortLevel.JustRight` when effort is missing. Its save code may then create an AFTER check-in. A workout note alone also participates in the check-in-content decision.

**Implementation.** Give the saved-session detail a clear **Kirjaa vointi** action that opens the existing AFTER editor. Direct finish saves the session with no implicit rating, pain response or check-in. Store a workout note on the workout. Respect an explicitly recorded or edited AFTER check-in and its observations. Preserve prior drafts and stored scores, including genuine **Sopiva** values. Keep BEFORE and NEXT DAY entry routes reachable. Ensure optional feedback and corrections remain accessible for timer-only visits.

**Acceptance.** Finish without opening feedback, then inspect both Room and the detail view. There is no new AFTER row. Open feedback, select **Sopiva**, save and reopen. The value is present exactly once. Back out of an untouched editor and verify that no observation appeared.

### Storage upgrade checkpoint for Phase A

The inspected journal Room schema is **4**. Its migrations are in `data/JournalMigration.kt` and registered in `AppContainer.kt`. The separate music database has its own schema. If the baseline matches, put the new attendance and manual-input fields in a single additive journal **4 → 5** migration. Match Kotlin and SQL defaults, register it in production and test builders, and generate the new Room schema under `app/schemas`. Existing recordings remain authoritative. Old pending rows keep their raw values visible for manual confirmation, since their provenance cannot be recovered safely.

`transfer/BackupArchive.kt` currently writes **format 3** and accepts **1–3**. Its JSON writer encodes defaults, and older readers validate supported versions. For an exported shape with the new persisted fields, write the next format, retain readers for 1–3 with defaults and update counts/validation where needed. Inspect `BackupService.kt`, `BackupValidation.kt` and restore paths using the real serialized entities. Keep enrollment, overrides, active sessions, notes and photos intact. Test migration of a populated database containing one completed set, one legacy note-only visit, an active prepared set and a program override. Test an old archive restore and a new archive round trip. No destructive migration fallback.

## Phase B — Today, programs and the library

### 6. Keep the program recognizable after start

In `TodayScreen.kt`, keep **Rauhallinen aloitus, päivä A** as the active card heading and put **Koko vartalo laitteilla** beneath it. Derive identity from the active workout's saved `row.program.programId`, catalog version and day key. Use the workout's stored title as the fallback if the matching catalog is unavailable. Selecting another program later must not relabel an earlier session. Free workouts, repeats and personal routines should have meaningful titles even without a program source. Test headings before start, after start, on recreation and with an unavailable catalog.

### 7. Make the selected workout the main action on Today

Keep **Aloita treeni** primary and **Valmistele treeni** secondary for the enrolled program. Replace the competing **Vapaa treeni**, routine creation and duplicate alternate-start paths with one **Valitse muu treeni** entry for available alternatives. Selecting a routine or a free workout there starts it on Today and preserves enrollment. Routine creation belongs in Library. With no enrollment and no routines, a free workout must still be one tap away. Hide alternate-start controls during an active session. Test zero, one and multiple routines, plus double-tapping start.

### 8. Show the current program first in Library

`feature/library/LibraryScreen.kt` renders the routine list and its **Ei rutiineja** empty state ahead of `feature/program/ProgramScreen.kt::ProgramList`. Display **Oma ohjelma** with the enrolled program at the top of the training collection. Give program browsing and **Omat rutiinit** distinct labels. Show the selected program once or mark it unambiguously in the catalog. An empty personal routine list must not imply the program library is empty. Opening the selected program shows its details, with preparation available. Opening another program shows its details before the user explicitly enrolls. Test enrollment, re-entry, switching and the first-run empty state.

### 9. Separate reading a movement guide from changing equipment

A movement in program detail opens a guide. In preparation, a similar row can open an equipment sheet offering **Luo mallista**. Use **Katso ohje** for reading instructions and **Vaihda laite** for changing the association, with the exercise name in accessibility labels. Show the current equipment or program default. Describe the template choice in user terms such as **Käytä ohjelman oletuslaitetta** if that is its actual effect. Reuse the existing link resolution and movement guide. For a personal exercise, open the available personal details and show equipment actions only when supported. Viewing a guide or dismissing a picker must never create an exercise, reset a load or start a session. Test viewing a guide and changing one device as separate paths.

### 10. Reveal preparation fields one exercise at a time

In `feature/program/ProgramSetupScreen.kt`, initially show a concise list of the day's movements with current targets or program prescriptions. Tapping a row expands its load and rep fields, guide and relevant equipment action. Default to collapsed rows. Opening a second row may collapse the first. Store edited values by stable slot ID outside row composition, so collapsing, scrolling or rotating preserves them. Keep the selected week and mode legible. Put short/light options and short set count behind a single mode control. Preserve edits to hidden exercises when changing modes. Retain the current equipment-dependent load reset where the load's meaning changes.

Use one **Tallenna valmistelu** action. Blank targets use the program defaults. Expand and scroll to an invalid edited row on save. Launching from Library or Today produces the same prepared day. Test an edit to only the sixth exercise, clearing a previously saved target, saving everything blank, mode switching and immediate start from Today with the stored values.

### 11. Put the week control beside the week number

`ProgramSetupHeader` currently places the week change in an overflow menu. Display **Viikko 1/8** with an adjacent **Vaihda viikko** control or make the labelled value itself actionable. Allow direct selection of a valid program week, with the current week selected. Reuse `setProgramWeek`, the enrollment identity guard and the catalog's week limits. Keep manual week choice independent of day rotation. Indicate the training guidance for the chosen week and preserve any current preparation edits. Avoid overwriting newer enrollment state when later saving the day. Test weeks 1, 2 and 8, returning to week 1, dismissing and re-entering.

### 12. Edit catalog and personal movements in one program editor

`ProgramDayEditor.kt::ProgramDayMovements` currently gates target editing on `localExerciseId`. The nested personal-target editor also has its own save step. Offer the same editable set count and rep range for both kinds of slot. Keep the selected slot's ID, per-side setting, guide, equipment link, alternatives and other prescription metadata. Edit the existing program-day draft directly, using inline fields or a single contextual editor that writes to the draft. Use one durable **Tallenna ohjelma** action for all edited days. Retain add, remove, undo and discard-unsaved-changes behavior. Preserve bundled catalog definitions, the original supplied exercise lists, personal overrides and the snapshot of any already started workout. Test both slot kinds, removal/undo, multi-day edits, invalid ranges, duplicate prevention, stale overrides and starting the edited day.

### 13. Make routine autosave visible and exiting safe

In `feature/library/RoutineEditor.kt`, valid changes to an existing routine are saved during editing, while the bottom action starts it. Keep autosave. Show **Tallennettu** only after the latest valid revision has actually persisted. Provide a clear **Valmis** or Back path to Library. Starting a routine must be a distinctly labelled intentional action. Reuse the current write/submission result or persisted snapshot so an older success cannot label newer invalid input as saved. Preserve drafts and errors if a write fails. Keep the explicit first save for a new routine. Test immediate Back after editing, failed validation, app recreation, reopening the saved routine and verifying that no workout was started.

## Phase C — History, feedback, creation and permissions

### 14. Add a past workout on the date already selected

In `feature/history/HistoryScreen.kt`, the add action currently resets the date to today and demands a title. Use the selected eligible date, falling back to today when no date is selected. Use the existing localized **Treeni** default for a blank title and allow a custom title. Carry the date and name into the existing past-entry workflow. Keep the date editable, preserve date validity rules and show the same month/day on return. Verify yesterday, a prior month, no selection, manual renaming and Back. A past entry must never replace an ongoing live timer.

### 15. Open a day in History from the Today week strip

Make the seven day controls in `TodayScreen.kt::TodayWeek` actionable. Pass the ISO date to the existing History calendar destination, initialize its visible month and selected day and display entries for that day. Retain the Progress/exercise deep links and ordinary History-tab behavior. Give each day an accessible full date, attendance state and open action. An empty day shows its empty selection. Apply normal past-entry eligibility to future days. Back returns to the previous Today state with the same active workout if there is one. Test a week spanning two months, a day with multiple sessions and an empty day. Pressing the History plus after entering through the strip must use that date as specified in finding 14.

### 16. Choose pain intensity immediately after selecting a body area

In `feature/checkin/PainInput.kt`, selecting a new region currently inserts a mild observation before the user opens the editor. Both the map and list picker should open the same area editor immediately. Stage a new observation locally until the user supplies an actual value and accepts it. Existing observations open with their saved values. Closing a new untouched editor must leave the observations list unchanged. Keep stiffness-only input, previous observations, existing notes and the normal remove/clear flows. Avoid layering the area editor over an open picker. Test both selection methods, a cancelled new region, editing an existing region and saving an explicit intensity in an AFTER check-in.

### 17. Make plus perform ordinary creation consistently

In Library the header plus opens a menu containing another add action. In `feature/music/MusicScreens.kt` its behavior depends on the active tab. On the routines/program collection, one tap on plus opens the ordinary new-routine editor. On the exercise tab it opens the ordinary new-exercise editor. In Music, plus opens the standard new-playlist editor from either tab. Move assistant-assisted creation, program import and equipment import into a clearly labelled secondary menu in the appropriate context. Keep the ability to add a song to a playlist, folder selection and existing permission handling. Test the four plus entry points and each relocated action. Backing out of an untouched creation editor should not create an empty record.

### 18. Display the effective Health Connect permission state

`health/HealthControls.kt::HealthCapabilitiesCard` currently draws its switch from stored preferences even when the platform grant is missing. Derive each row from provider availability, its capability-specific grant and the user's preference. Apply the behavior independently to workout sharing, steps, sleep and heart rate using the existing `HealthCapability` mapping.

| Effective condition | Display and permitted action |
|---|---|
| Provider available, feature disabled | **Pois käytöstä**. Enabling uses the existing grant or requests only the required permission. |
| User requested the feature, grant missing or revoked | **Lupa puuttuu**, with one obvious grant/retry action. The control must not look ON. Allow withdrawing the preference. |
| Provider available, feature enabled and granted | **Käytössä**. Turning it off stops that integration even if Android retains the grant. |
| Provider unavailable or grants still loading | Show unavailable or pending state as applicable. Claim access only after a successful grant read. |

Refresh after the permission callback and on returning from Android settings. Handle denial, partial grants and revocation without automatic re-prompts. Keep read and write permissions independent. Respect existing sharing preferences, restore holds, pending operations and deletion rules. Test with the project's gateway or fixtures, including a denied request followed by a grant and a later revocation. Use test records only for any real provider verification.

## Verification and handoff

**Execution order.** First verify the existing start, open and cancel paths. Implement Phase A's persistence and migration tests before wiring the finish UI. Deliver B6–B8 together, then B9–B12 and B13. Pair C14 with C15, and C16 with the optional feedback flow. C17 and C18 are independent. Re-run the complete first-gym-visit scenario after integration.

**Automated checks.** Extend the closest existing suites. Useful starting points are `JournalRepositoryTest`, `JournalPersistenceTest`, `ProgramMigrationTest`, `ProgramBackupTest`, `ProgressCalculatorTest`, `HealthSharingTest`, `EndToEndJournalTest`, `WorkoutPlanCoverageTest`, `ProgramFlowCoverageTest`, `LibraryWorkflowCoverageTest`, `WorkoutHistoryCoverageTest`, `MusicUiTest`, `NavigationTest` and `ReferenceLayoutTest`. Update assertions that encode the superseded UI behavior, including tests that currently expect an untouched AFTER effort of 6. Retain assertions covering timing correction, draft recovery, deletion confirmation, note conflict handling, history and actual recorded values. Add focused cases above wherever coverage is absent.

The shared UI tests run in both the debug unit-test source set and instrumentation. From the repository root, examples for the implementation session are:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*JournalRepositoryTest" --tests "*ProgramMigrationTest" --tests "*ProgramBackupTest" --tests "*EndToEndJournalTest"
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat -PassistantTestInstall=true :app:assembleDebug :app:assembleDebugAndroidTest
```

For device tests, identify the connected Pixel with `adb devices -l`, inspect both APK output metadata files and existing installed packages, then target the isolated `com.emmah.inshape.assistanttest` application and its instrumentation runner explicitly. The isolated and normal builds reuse output paths. Rebuild the normal artifact and verify its application ID before any requested personal update. Install a personal update in place with the same installed package and signing identity. An uninstall or data reset would defeat the user's purpose. Clean up only session-owned test packages, scratch files and temporary processes.

**Visual and touch checks.** Check the actual Finnish UI at normal Pixel width and 100% font, 320 dp and 100%, normal width and 200%, and 320 dp and 200% together. Use the existing viewport fixtures for repeatability and actual device input for the long press, keyboard, scrolling and return from settings. Verify Today and both card states, the final exercise, collapsed and expanded preparation, program editing, Library plus, calendar date selection, pain intensity and permission status. Check long Finnish labels, control spacing, error text, accessible actions, focus order and that the keyboard does not cover the field or its save action. Prefer wrapping or stacking controls to shrinking text. Preserve existing design tokens, themes and user-defined spacing preferences.

**Final end-to-end evidence.** On isolated data, enroll in **Rauhallinen aloitus**, prepare just one exercise at home, close and reopen the app, start from Today and observe the clock advance there. Open the workout, choose a different machine, enter actual results, switch back and finish. Verify the saved actuals, attendance and optional feedback. Start a second session and save the duration alone. Start a third session, long-press its card, dismiss once, then confirm cancellation. Verify that only two visits exist, that preparation survived and that the third session changed neither attendance nor program rotation. Exercise program/routine/free starts and a history repeat at least once across the suites.

Report completion in Finnish with the outcome for each of the 18 findings, the actual checks and viewport combinations run, the migration/restore results and any unresolved limitation. Distinguish fixture results from any personal-device installation. A successful build alone does not prove the first-gym-visit journey.
