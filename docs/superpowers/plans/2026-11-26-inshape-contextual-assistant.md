# InShape implementation plan for an icon-only assistant

**Goal.** From any ordinary InShape screen, the user can tap one familiar icon, type or speak Finnish, and get an answer or review an action relevant to what is open. Opening and closing the assistant preserves the user's place.

**Design decision.** Reserve the rightmost position in the pinned header for the existing outlined sparkle glyph. The closed launcher consists of the glyph alone. The word “Avustaja” may appear inside the open sheet and in settings. Its spoken and testable button name is “Avaa avustaja”.

**Architecture.** Place one assistant sheet beside the existing Navigation Compose host. Let the current screen supply its selection and any editor-specific operations. Use the existing assistant gateway, journal queries, workout transactions, routine proposal, import review and playlist planner. Keep Finnish interface copy in Android string resources.

**Delivery.** Build this in two increments. First make existing capabilities reachable from the common icon. Then let a request go directly from the common input to its answer or review. Both increments are required for the finished experience. This document describes future implementation and verification.

## 1. What the user should experience

| Starting point | Example interaction | Visible outcome |
| --- | --- | --- |
| Today | Tap the sparkle and write “Tee puolen tunnin treeni, jossa on soutulaite ja kolme voimaliikettä.” | A routine preview lists the rowing machine and three available strength exercises if the library supports that request. It distinguishes the requested 30 minutes from the estimated duration. One “Tallenna rutiini” button saves it to the library. |
| Active workout, leg press selected | Tap the sparkle, tap the microphone and say “25 kiloa, 12 toistoa”. | The transcript can be corrected. Submitting it shows “Jalkaprässi”, “25 kg × 12” and “Kirjaa sarja”. One tap records one set. The workout stays on the same exercise. |
| Completed workout open in the editor | Write “Korjaa soutulaitteen kestoksi 12 minuuttia.” | Show the workout name and date, the rowing machine and the old and proposed duration. “Käytä muutosta” fills the minutes field in that workout. The editor's existing “Tallenna” commits all edits together. |
| Exercise open in the library | Tap “Mitä tein tässä viimeksi?” | Show the date and most recent recorded performance for this exercise, or say that there is no recorded performance. The answer opens directly in the sheet. |
| Music library | Write “Tee puolen tunnin soittolista omista kappaleistani.” | Preview the tracks from the selected local collection and their known total duration. “Tallenna soittolista” saves the reviewed list. Playback continues during text entry and review. |
| Settings after a successful connection test | See a short success message directing the user to the sparkle in the upper right, then tap it. | The sheet opens immediately. The saved key already works here. |

### Header and sheet

1. Use `HeaderIconButton(Icons.Outlined.AutoAwesome, …)` with the normal header styling. Existing `Dimens.icon` and `Dimens.touch` provide a 24 dp glyph and a 48 dp touch target. Use a single theme ink color. Set the button's description to “Avaa avustaja”. Leave its visible text empty. Keep the glyph visible before and after a key is configured.
2. Put the icon at the right edge of the top action row, including on scrolled pages. On Today the action order ends with music, settings, assistant. On a pushed page Back stays first and existing actions precede the assistant. The active workout keeps its clock and Finish action. If its inline layout runs out of room, use its existing second action row for Finish and music while keeping the assistant in the first row.
3. A tap opens one modal bottom sheet over the current page. Its first view shows the title “Avustaja”, a close action, one context line when it identifies a useful target, a field labeled “Kirjoita tai puhu”, a microphone, a “Lähetä” action and zero to two suggestions. Examples of context lines are “Jalkaprässi” and “Koko vartalo laitteilla, 25.11.2026”. Use actual names and dates from the current page.
4. Keep the keyboard closed on opening. The first tap on the field opens it. Submitting from the keyboard and pressing “Lähetä” perform the same operation once. With the keyboard up, the field and submit action remain reachable and the response area can scroll. A self-contained suggestion such as “Mitä tein tässä viimeksi?” runs immediately. An incomplete suggestion such as “Kirjaa sarja” focuses the input with a relevant prompt. It must never record a default set.
5. A read-only answer appears in place. A change shows the exact target, values and one named action. Dismissing an unconfirmed proposal changes nothing in the journal or music library. Back dismisses the keyboard first when it is visible, then closes the sheet and reveals the original page with its scroll position, selection, expanded exercise and unsaved fields. On successful application return to the affected editor or exercise. Give brief feedback using the existing snackbar or inline status.

## 2. Implementation map

Kotlin paths below are relative to `app/src/main/java/com/emmah/inshape/`. Proposed new files are explicitly identified. Keep code that only serves one feature with its existing owner.

| File | Current behavior to reuse and proposed integration |
| --- | --- |
| `navigation/AppNavigation.kt` | Owns the root scaffold, navigation header, route groups and back stack. Add the sole sheet host, attach the launch callback to the correct header owner, and keep a one-time handoff when a request needs an existing full-screen editor. |
| `ui/components/Buttons.kt`, `ui/components/Controls.kt`, `ui/components/Editors.kt` | Reuse `HeaderIconButton`, `ScreenHeader`, `PushedHeader`, `Page(topBar = …)` and established sheet controls. A header should emit the launcher only when it owns that page's top actions. |
| `feature/today/TodayScreen.kt`, `feature/history/HistoryScreen.kt`, `feature/library/LibraryScreen.kt`, `feature/library/ExerciseScreen.kt` | Supply the actual tab, date, exercise or library selection. History already has a question icon. Give its evidence functionality to the common sheet and reclaim its header slot. |
| `feature/workout/WorkoutScreen.kt`, `feature/assistant/AssistantReview.kt`, `feature/assistant/WorkoutCommands.kt` | The live screen computes the displayed item with `workout.currentItem(pending)`. Its menu opens `AssistantReview`, which already interprets a request, persists a review draft and validates a confirmation. Separate its input shell from its reusable review content. |
| `feature/history/WorkoutDetailScreen.kt` | Owns `WorkoutEdits`, `updateSet`, duration overrides, staged additions/removals, revision checks and the single Save transaction. Deliver a proposed historical correction through the same field callbacks used for manual edits. |
| `feature/assistant/JournalEvidence.kt`, `feature/assistant/RoutineProposal.kt`, `feature/assistant/AssistantImportScreen.kt` | Reuse `journalEvidence`, existing routine selection/review/save and the equipment/program import preview. Only the specialized import needs a source picker before analysis. |
| `feature/music/MusicScreens.kt`, `feature/music/PlaylistAssistantScreen.kt`, `feature/music/PlaylistPlanner.kt` | Retain the current playlist ID, selected collection, duration matching, unknown-length indication, track review and guarded save. The current planner already accepts a target in minutes. |
| `feature/assistant/AssistantGateway.kt`, `feature/assistant/AssistantMicrophone.kt`, `feature/assistant/AssistantSettings.kt`, `feature/assistant/AssistantSpeech.kt` | Reuse the configured gateway, recording lifecycle, credential status, error messages and playback behavior. The connection test remains an explicit settings action. |
| **New** `feature/assistant/AssistantSheet.kt` and `feature/assistant/AssistantRequests.kt` | Put the shared UI/session state in the first file. Put request types, context-aware dispatch and validation in the second. Reuse the feature implementations above for actual reads and writes. |
| `app/src/main/res/values/strings.xml` (repository-relative) | Reuse existing Finnish resources, including `assistant_settings`. Add the launcher description, context-specific suggestions, missing information prompts and action labels as needed. |

## 3. Increment A — one way in

### Task 1. Put the icon in every application header

- [ ] Extend the existing shared navigation tests with a fixture that starts on Today. Assert there is exactly one clickable node named “Avaa avustaja”, then scroll and tap it. Establish the failing baseline before wiring the launcher.
- [ ] Walk the route registrations in `AppNavigation.kt`. The root already decides which pages own their headers through `destinationOwnsHeader`. Supply the icon from the existing root `NavigationHeader` on root-owned routes. On destination-owned pages supply it from the existing page header. For main pages whose header scrolls with the content, move that same action row into the pinned top slot and preserve its page padding and system insets.
- [ ] Cover these header groups. Check both first entry and navigation back to each group.

| Header group | Placement and context |
| --- | --- |
| Today, History and Library | Pin the rightmost icon on all three tabs. History supplies its current filter and selected date, including selections made since entering the tab. Library supplies the selected section. |
| Active workout, past-entry logging, finish and check-in | Include the custom `WorkoutHeader` and its past-entry branch. Recalculate its inline width threshold with the added touch target and spacing. Active-set logging is available only for a current, eligible live item. Finish, check-in and past entry can offer questions relevant to the workout. |
| Completed-workout editor and timing correction | Use the visible workout ID. Only the editor that owns editable recorded fields accepts historical changes. Keep the existing Save, Back and overflow controls accessible. |
| Exercise detail/editor, routine editor, program details/setup/next/day editor and exercise guide | Use a real exercise or program reference when available. An unsaved new exercise can receive general help. It has no recorded history of its own. |
| Music home, playlist detail, Now Playing and track energy | Use the current collection and selected playlist where applicable. The mini-player is independent of assistant visibility. |
| Settings, assistant settings, export and existing assistant workflows | Include the same icon on ordinary app pages. On a dedicated assistant review/import page the icon returns to the current assistant interaction, preserving its draft. While a sheet, destructive confirmation, system picker or permission prompt owns input, its close/return path leads back to the page. Do not stack another sheet over it. |

- [ ] Share the single header action without inserting a second top bar, an overlay over a form or a fourth bottom tab. Use a single semantics node for the icon. Verify rapid double taps present a single sheet.

### Task 2. Open the shared sheet and surface existing features

- [ ] Place the host alongside the existing `NavHost` so opening it does not push a route. Bind the visible screen to the current navigation entry. Supply editors with a small callback for their own actions. Invalidate that binding when the entry leaves composition. A previous tab must never receive an event meant for the current tab.
- [ ] Define an opening context with the navigation entry identity, screen kind and the relevant subset of workout ID/revision, displayed workout-item ID, expanded recorded item, library exercise ID, selected history date and playlist ID. Read the current selection when the icon is tapped. The history editor must supply its effective items, including pending additions and removals. Resolve display names locally.
- [ ] Use the following initial shortcuts. Select at most two according to data available. These are accelerators. A person can type a request directly when the sheet opens.

| Context | First shortcut | Second shortcut or condition |
| --- | --- | --- |
| Today | “Ehdota treeniä” | “Miten treeniviikkoni on mennyt?” |
| Live exercise | “Kirjaa sarja” for a strength exercise or “Kirjaa kesto” for a timed exercise | “Mitä tein tässä viimeksi?” when the exercise can be identified |
| A completed workout | “Korjaa kirjausta” | “Näytä treenin yhteenveto” |
| History | “Näytä treeniyhteenveto” for the selected date or range | “Vertaa suorituksia” when an exercise is selected |
| Library | “Ehdota treeniä” in routines, “Tuo ohjelma” in programs, or “Tuo laitekortti” in exercises | “Mitä tein tässä viimeksi?” on a specific saved exercise |
| Music | “Ehdota soittolistaa” when local tracks exist | On an open playlist offer “Muokkaa tätä soittolistaa”. With an empty library offer the existing folder-selection action. |
| Other screens | “Mitä voin tehdä tässä?” | Offer one applicable action only when its target exists. |

- [ ] Route existing assistant menu entries through the same opening path with their intended target or action preselected. Preserve specialist features such as adapting a live workout and importing a program. If moving an existing question icon into the common slot, keep its former question available there. Give any remaining duplicate menu action a distinct purpose or remove that duplicate.
- [ ] For a full-screen import, capture the origin, close the sheet, then open the current import screen with the correct kind. Return on cancellation to the originating page. Importing documents and equipment cards is a deliberate operation initiated by the user. An ordinary assistant request must not open the camera or offer to attach exercise display photos.
- [ ] Rename the settings entry and page title to the existing “Avustajan asetukset” resource. After connection success, show “Yhteys toimii. Avaa avustaja oikean yläkulman tähtikuvakkeesta.” Keep key management, Finnish speech preferences and usage information in settings.

**Increment A check.** In one tap on each main tab, show an assistant surface that offers a useful next action. From the surface, reach the existing workout review, journal evidence, routine builder, relevant import and playlist flow. Closing them returns to the correct caller. Increment B completes the direct free-text experience below.

## 4. Increment B — ask once, use the result in place

### Task 3. Route a Finnish request to one supported operation

- [ ] Give each submission an ID and a snapshot of its opening context. Model the visible states as input, recording, transcribing, waiting for an answer, clarification, answer, review, applying and recoverable error. Generate a new submission ID for a new request. Retain the reviewed command ID on a repeated confirmation attempt.
- [ ] A suggestion with a known action dispatches straight to its owner. Resolve obvious date ranges, the displayed exercise, explicit local journal questions and “Mitä voin tehdä tässä?” on device. Use the app clock and the workout's journal date where appropriate. For other free text, use the existing gateway with a bounded structured response. Route only to supported operations: journal evidence, live workout command, historical field correction, propose/adapt a routine, plan/edit a playlist, start a named import, or clarify. Generate the action payload in the same interpretation call when the feature schema already provides it. Avoid a redundant classification call for a known action.
- [ ] Expose only eligible targets to the interpreter using temporary candidate tokens. Map the token back to a stable ID on device. Use the feature's own numeric, measurement-basis, range and revision checks. Accept Finnish inflections, common units and decimal commas. A given unsupported command produces a short explanation and one relevant next step. Never reinterpret an unsupported change as a different write.
- [ ] Prefer an explicitly named object over an implicit one when matching. If it conflicts with the open workout or identifies multiple possible entries, ask one specific question. For two workouts on the same date, show their names and recorded times where available. For two rowing entries in one workout, identify their positions or existing values. Let the user select the target once. Use the resulting ID for the entire review.
- [ ] Outside an editor, “Korjaa eilisen treenin…” may resolve to an existing workout. Open that workout's normal editor with the proposed change after the user chooses the identified workout. Carry the original request and display its review without asking the user to retype or resend. If another editor has unsaved changes, respect its normal leave/discard behavior before navigating.
- [ ] For cloud-bound requests send only the user's input, the feature-specific instructions and the minimum relevant candidate information. Keep the journal, credentials, audio and request contents out of diagnostic logs and navigation URLs. Local evidence and in-app help must work without a configured key or network.

Use the following cases to settle routing and validation before connecting the UI. Quoted text is an example of the Finnish input. The acceptance condition is the operation and data it produces, independent of the phrasing of the reply.

| Input and context | Required interpretation |
| --- | --- |
| “42,5 kiloa, kahdeksan toistoa” on a live strength item measured in kg | Prepare one set with a load of 42.5 and eight repetitions. Format the load as 42,5 kg in the Finnish preview. |
| “12 minuuttia” on a live rowing item | Prepare a duration of 720 seconds for the displayed item. In a completed-workout editor the same input targets its minutes field only if a timed item is unambiguously selected. |
| “Korjaa toinen sarja kymmeneen toistoon” on an expanded recorded exercise | Resolve the second displayed set to its stable set ID. Preserve its existing load. If there is only one set, explain that and leave the draft untouched. |
| “Mitä tein tässä viimeksi?” on a library exercise | Request the local LAST evidence metric for this exercise. Do not scope it to the current day. With only a catalog guide and no matching local exercise, explain that no matching history is available. |
| “Miten tätä liikettä tehdään?” on an exercise with a guide | Offer the guide for the displayed exercise by its existing key. When a guide is unavailable, say so. |
| “Tee samanlainen” on Today with no preceding assistant result | Ask what the user wants to use as the example. Show eligible named choices if the page identifies them. Do not create anything from an assumed target. |

### Task 4. Connect results to their actual owners

| Operation | Implementation and confirmation contract |
| --- | --- |
| Journal evidence | Build the existing `EvidenceRequest` with its metric, range and any exercise/workout ID. Run `journalEvidence` on the current snapshot. Display its finding and available source date in the sheet. An explicit “Avaa treeni” may open the matching editor. Last-performance answers must use performed work for the matching exercise/equipment/basis. If no record qualifies, say so. |
| Live workout logging | Reuse `workoutCommandSchema`, `workoutProposal`, saved review validation and the existing apply/receipt path. Display the current item's name, load unit and repetitions or duration. Recheck that the same workout and item are eligible on confirmation. A duplicate tap or resumed review must produce exactly one entry. Existing supported notes, settings and other workout commands keep their current review rules. |
| Completed workout correction | Support duration on a recorded timed item and the load/repetitions of an identifiable recorded set. Show the date, item, set number when relevant, current effective value and proposed value. “Käytä muutosta” passes the result to the open editor. Reuse `updateSet` and share the existing manual duration-update callback. Other fields continue to work through their current manual controls. |
| New routine | The current screen initially has no selected candidates for a new routine. For a request from the common field, seed a bounded pool from available exercises. Prioritize named matches such as “Soutulaite” before the existing 24-candidate limit. Preserve exclusions and available equipment. Generate a usable editable title and show the actual selected exercises, requested duration and estimate when known. If a required exercise or count cannot be satisfied, say which requirement is missing. One confirmation saves the routine using the existing save path. |
| Adapt active workout | Reuse the live workout and the existing adaptation eligibility, ordering and group checks in `RoutineProposal.kt`. Show the proposed changes to the remaining exercises. Keep performed work intact and reject confirmation if the live revision has changed. |
| Create or edit a playlist | Pass the submitted request into the current playlist interpretation, `playlistRequest` and `planPlaylist`. Reuse the review's name, track order, duration and save checks, including collection changes. Use the selected playlist ID only for an explicit edit. With an empty collection, leave the request available while the user selects a folder. |
| Program or equipment card import | Select the correct existing import kind. The user chooses the source, reviews extracted fields, and explicitly saves them in the existing flow. Source permission denial or cancellation returns cleanly. |

- [ ] Implement the completed-workout case against the live `WorkoutEdits` state. For rowing minutes, compare against the draft override first and the original row second. If an accepted value equals the original, remove that override as the manual field does. For a set correction preserve its ID, unaffected fields and all unrelated dirty edits. Check the stored revision and the effective target value again on application. If the user has changed or removed that target, show the new situation and require a fresh review.
- [ ] After applying a historical change, close the sheet, expand the affected exercise and bring its field into view. Show its new value and let the existing dirty-state logic enable “Tallenna”. If the change is a no-op, say that the value already matches. Only the editor's existing `saveRecordedWorkout` transaction commits historical data. Back/discard and stale-revision handling continue to work with a mixture of manual edits and assistant edits.
- [ ] Reuse dedicated review content in the shared sheet when the result fits. For a long editable routine or playlist preview, its existing full-screen review is acceptable. Hand it the prepared result and command identity so the user lands directly on review. A navigation recreation must not reissue the interpretation request. A valid change has one business confirmation. In the historical editor, distinguish applying a field suggestion from saving the workout.

### Task 5. Finish voice, cancellation and recovery

- [ ] Start recording only after the user taps the microphone. Reuse `AssistantMicrophone` for permission, the bounded clip, recording cancellation and the existing music gain/release behavior. In the shared composer, “Valmis” ends recording and starts transcription in that same action. Show that behavior in the recording control. “Peruuta” discards the clip. Remove the current extra transcription tap from this new path.
- [ ] Place the Finnish transcript in the same editable field. Preserve text already typed by appending the transcript with a space. Let the user press “Lähetä” after checking it. If microphone permission is denied, recording fails or transcription fails, display the matching existing error and keep the field editable. Keep the user's existing speech-output preference.
- [ ] Cancel unconfirmed in-flight interpretation and release recording resources on dismissal or loss of the originating entry. Ignore a late response whose submission or context no longer matches. A confirmed transaction already running must finish through its existing operation owner. Disable repeated confirmation until the result is known.
- [ ] Preserve input and selection across configuration changes and a deliberate detour to key settings. Reuse existing persisted workout-review drafts where available. Restore a pending review only after revalidating its target. Reopening after a deliberate close starts a fresh request. Opening the sheet, reading help or returning from settings must never itself trigger a paid request.
- [ ] For missing or unreadable credentials offer “Avaa avustajan asetukset” beside the recoverable error. After return, restore the input and let the user retry. For quota/network errors show the existing Finnish error and offer retry when appropriate. Preserve the original request on failures.

## 5. Verification and release criteria

### Automated checks

- [ ] Add a focused shared Compose test named `ContextualAssistantFlowTest` in `app/src/sharedTest/java/com/emmah/inshape/feature/assistant/`. Use the existing Compose fixture conventions and a fake `AssistantGateway` with a request counter. Cover the icon, direct answer, single confirmation, old-workout draft and origin restoration. Extend existing feature tests for the specific owner behavior changed. Run a failing check before its implementation and rerun after wiring the normal entry point.
- [ ] Verify local evidence with seeded visits on different dates, including an unperformed item. For “Mitä tein tässä viimeksi?” assert the date, load and reps of the latest qualifying visit and zero gateway calls. A request for an empty date range has an explicit empty result.
- [ ] Verify an active set produces zero new sets before confirmation and exactly one after a double tap. Change the selected exercise or finish the workout while a fake reply is delayed. A late result must not be able to write to the new target.
- [ ] Seed a completed workout with a 10-minute rowing item and a strength set. Manually edit its note, then propose 12 minutes. Assert that before Apply both the field and database still show 10. After Apply the field shows 12 and the database still shows 10. After “Tallenna”, reopen and assert 12 and the manually edited note. Repeat through Discard and verify the originals. Include a missing item, duplicate exercise names and a concurrent revision change.
- [ ] Verify routine and music requests reach populated previews from a single input. For a routine use a named candidate beyond the initial candidate window. For a playlist use a fixture with known and unknown track lengths. Verify cancel leaves the catalog unchanged and confirm saves the reviewed selection once. Assert that opening an import proceeds only for the chosen import type.
- [ ] Verify empty input, denied microphone, canceled recording, transcription correction, offline mode, missing key and return from settings. Use fakes for interpretation, transcription and narration. Test both a free-text submission and its equivalent shortcut, including request counts. Exercise Help with all gateway functions unavailable.

Run these targeted host checks from the repository root after implementing the new test class. Gradle also includes the shared tests in the debug unit-test source set.

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*ContextualAssistantFlowTest" --tests "*NavigationTest" --tests "*AssistantSettingsFlowTest"
.\gradlew.bat :app:testDebugUnitTest --tests "*AssistantReviewFlowTest" --tests "*WorkoutReviewPersistenceTest" --tests "*WorkoutHistoryCoverageTest" --tests "*JournalEvidenceFlowTest" --tests "*RoutineProposalFlowTest" --tests "*PlaylistPlannerTest" --tests "*AssistantMicrophoneFlowTest"
.\gradlew.bat :app:assembleDebug
```

### Pixel 9 walkthrough

- [ ] Use the physical Pixel 9 at its current width and font scale. Record the effective values with read-only ADB queries. Run this walkthrough without an emulator, TalkBack, width overrides or font-scale changes.
- [ ] Protect personal records and the stored API key. Use the existing `-PassistantTestInstall=true` debug variant and fixture data for device checks that write. Select the Pixel serial explicitly. Use a fake gateway for scripted examples. On the personal installation, verifying the launcher and dismissing the sheet is sufficient for a smoke check after a separately requested update.

```powershell
adb devices -l
# Set this to the serial of the connected physical Pixel returned above.
$pixelSerial = '<Pixel 9 serial>'
adb -s $pixelSerial shell getprop ro.product.model
adb -s $pixelSerial shell wm size
adb -s $pixelSerial shell wm density
adb -s $pixelSerial shell settings get system font_scale
```

For the shared flow suite on the physical device, follow the `AssistantReviewFlowTest` fixture pattern: a dedicated test database, an `AppContainer` with `assistantFixture`, and a request counter. Build both APKs with the same test-install flag. Check the app APK's application ID in its generated output metadata before installing. It must be `com.emmah.inshape.assistanttest`. Stop on a mismatch. Use the SDK's platform-tools copy of ADB if it is outside the shell path.

```powershell
.\gradlew.bat "-PassistantTestInstall=true" :app:assembleDebug :app:assembleDebugAndroidTest
$appOutput = 'app/build/outputs/apk/debug'
$testOutput = 'app/build/outputs/apk/androidTest/debug'
$appMeta = Get-Content -Raw "$appOutput/output-metadata.json" | ConvertFrom-Json
$testMeta = Get-Content -Raw "$testOutput/output-metadata.json" | ConvertFrom-Json
if ($appMeta.applicationId -ne 'com.emmah.inshape.assistanttest' -or
    $testMeta.applicationId -ne 'com.emmah.inshape.assistanttest.test') {
    throw 'Unexpected package ID for the isolated Pixel check.'
}
adb -s $pixelSerial install -r -t (Join-Path $appOutput $appMeta.elements[0].outputFile)
adb -s $pixelSerial install -r -t (Join-Path $testOutput $testMeta.elements[0].outputFile)
adb -s $pixelSerial shell am instrument -w -e class com.emmah.inshape.feature.assistant.ContextualAssistantFlowTest com.emmah.inshape.assistanttest.test/androidx.test.runner.AndroidJUnitRunner
```

- [ ] On Today, scroll until the first card is offscreen. Tap the still-visible sparkle once. Close the panel and verify the scroll position. Repeat on History, Library, a long exercise page, the completed-workout editor, an active workout, Music, Now Playing and Settings. Inspect the remaining header groups in Task 1 for exactly one launcher.
- [ ] At the actual phone width, check long workout names, timer, Finish, music, overflow, favorite/edit controls and the fixed Save bar. The 48 dp assistant target must fit without overlap, clipping, covered fields or a persistent text label. Test the sheet once with the keyboard visible and once with an expanded exercise containing a full-width photo.
- [ ] Perform the five domain examples in section 1 with fixture data. Also open the sheet from a screen with unsaved text, scroll, expand an exercise, open/close the assistant and verify the editor still holds the same draft. In Music, confirm that a text request does not interrupt playback and that stopping/canceling recording releases its temporary gain change.
- [ ] If implementation delivery later includes a personal debug update, rebuild `:app:assembleDebug` **without** the test-install property after the isolated build. Verify the resulting APK identifies as `com.emmah.inshape` and install that APK with `adb -s $pixelSerial install -r`. Open the updated app and check the launcher in place. Preserve installed data throughout.

**Done when** the launcher is an icon everywhere it is needed, a first-time user with a saved key can find it from Today, and every example in section 1 can be completed without finding a feature-specific menu or typing the request twice. The walkthrough must demonstrate both one-confirmation live logging and draft-only historical corrections. Report the host and Pixel checks actually run, with any unverified case identified explicitly.
