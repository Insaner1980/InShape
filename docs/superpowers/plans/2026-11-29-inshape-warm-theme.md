# InShape warm light and dark themes — implementation plan

**Goal**  
Give InShape the appearance of the November 29 concepts while preserving how a person starts, records, reviews and edits a workout. The implementation covers Today, History, Library, exercise progress and active workout entry. The app continues to use Finnish interface text. This plan is written in English.

**Implementation basis**  
Use the current Kotlin and Jetpack Compose Material 3 implementation, its bundled Anton and Inter fonts, its semantic color palette and its existing Android test fixtures. Work from the local working tree. Several relevant UI files already contain edits. Recheck them before applying each step. The checkboxes describe future implementation and verification.

## 1. Visual references and their interpretation

The eight images are copies of the concept PNGs, stored with the documentation. Open the light and dark images at the same displayed width. Compare the position of each section, the relative emphasis of the text and the distinction between surfaces. The mockups use different raster sizes. Use the Android dimensions below for the implementation.

| Screen and state | Light | Dark | What to match |
| --- | --- | --- | --- |
| Today before starting a saved routine | [Today, light](../../references/warm-theme-2026-11-29/today-light.png) | [Today, dark](../../references/warm-theme-2026-11-29/today-dark.png) | Date below the heading, workout name beside equipment art, prominent start action, one strip for the week, one recent workout row |
| History with the calendar open | [History, light](../../references/warm-theme-2026-11-29/history-light.png) | [History, dark](../../references/warm-theme-2026-11-29/history-dark.png) | Month grid, current day and logged days, monthly figures, chronological list |
| Library on the workouts tab | [Library, light](../../references/warm-theme-2026-11-29/library-light.png) | [Library, dark](../../references/warm-theme-2026-11-29/library-dark.png) | Program names and frequency, a separate group of personal routines, modest equipment art |
| History showing a selected exercise's progress | [Progress, light](../../references/warm-theme-2026-11-29/progress-light.png) | Derive from the History dark palette | Latest recorded figure, conditional record caption, change, readable plot and comparison control |
| Workout in progress with a partially recorded set table | [Workout, light](../../references/warm-theme-2026-11-29/workout-light.png) | Derive from the Today dark palette and the active-set colors below | Previous result, current load and reps, three distinct set states, pinned primary action |

The November 29 images guide the visual treatment. The current source owns the data, available actions, conditions, text resources and navigation. Dates, exercises, weights and counts in the images are examples. Use the existing exercise artwork and photos. Keep these documentation PNGs outside the Android resources.

**Decisions where the pictures differ from the running design**

1. Keep Today, History and Library as the three top-level destinations. Progress remains the second tab inside History. Show the exercise detail in the existing scrollable History page. The standalone heading and back arrow in the Progress concept illustrate a detail view, and do not require a new route.
2. Use the same rounded-square add control in History and Library. Use ink fill with on-ink content in both themes, including Library in Dark. The dark Library image gives this control a quieter fill than the dark History image.
3. Give Today its own localized page title and show the existing dynamic date below. Keep routine, program, exercise and equipment names exactly as supplied by the current model. Use mixed case for the new display headings.
4. Keep the visible workout music and finish actions, the state-specific bottom action and the existing menus. The top-right ellipsis in the workout concept does not justify moving actions into a new menu.
5. Keep the project’s chart definitions, calendar counts, duration rules and selection states. Include the comparison control only when the existing model supplies multiple comparable equipment/basis combinations. The solitary selector shown in the example is illustrative.

## 2. Shared visual specification

### Color roles

Use the following sRGB values as implementation targets. They translate the reviewed images into stable Android colors. The PNGs include antialiasing and lighting in the equipment photos. Sample flat UI surfaces when comparing screenshots.

| Existing role | Light | Dark | Use |
| --- | --- | --- | --- |
| `background` | `#F6F4EF` | `#151412` | Page canvas, space between groups and main header |
| `surface` | `#FFFFFF` | `#242321` | Grouped rows, calendar, metric card, workout card, navigation surface |
| `surfaceStrong` | `#EFEDE7` | `#2B2A27` | Quiet inset, alternative field fill, selected unrecorded date |
| `text`, `ink`, `outline` | `#171614` | `#F3F0E9` | Primary text, primary fill, selected tabs, completed marks and strong outlines |
| `onInk` | `#FFFFFF` | `#151412` | Labels and icons on an ink fill |
| `textSecondary` | `#625F58` | `#BEBAB2` | Units, dates, instructions, durations |
| `textTertiary` | `#6A6760` | `#A49F97` | Inactive navigation and lower-emphasis readable labels |
| `divider` | `#E3DFD7` | `#42403C` | Decorative 1 dp rules and optional quiet panel borders |
| `fieldBorder`, `markRing` | `#878078` | `#88837B` | Interactive boundaries and unfilled day markers |
| `currentSet` | `#E6372D` | `#FF7064` | First unfinished set action and outline for the current unrecorded date |
| `onCurrentSet` | `#FFFFFF` | `#151412` | Check glyph on the filled current-set action |
| `currentSetText` | `#B02C25` | `#FF7064` | Small current-set number on a neutral surface |
| `error` | `#B3261E` | `#F2B8B5` | Existing invalid-input messages and destructive actions |

Keep the existing scrim opacity for modal surfaces. Use the divider color only for decoration. Give editable fields, keyboard focus, selected controls and checked states distinguishable boundaries or shapes. Light secondary text on the canvas is about 5.79:1. Dark secondary text on a card is about 8.12:1. White on the light current-set red is about 4.24:1 and is suitable for the check icon. Use `currentSetText` for small red text. Verify actual rendered pairs after opacity, focus and disabled treatments are applied.

### Type, shape and space

These are starting dimensions at 100% font scale. Express text in sp and geometry in dp. Complete the large-type checks before accepting them.

| Element | Implementation target |
| --- | --- |
| Top-level titles | Anton Regular 36/44 sp, mixed case. Exactly one page title. Give trailing header actions their own 48 dp hit areas. |
| Today routine name and current exercise | Anton 36/44 sp. The current exercise can wrap. This slightly reduces its current 44/52 sp emphasis and gives the active numbers room. |
| Major section headings | Anton 24/30 sp for the week, recent workout, calendar/list group, programs and own routines. Supporting headings and dialog titles retain their existing Inter roles. |
| Program and routine titles | Anton 22/28 sp in the featured Library lists. Use Inter 16/22 sp semibold for ordinary History rows and standard exercise lists. |
| Progress figure and workout numbers | Anton 48/54 sp for the main progress value, 32/40 sp for editable current values, 22/30 sp for completed values and 24/32 sp for the previous result. Use smaller adjacent units on a shared baseline. Keep the clock and running figures stable with the current numeric styles. |
| Supporting text | Existing Inter 16/22 sp for body or action text and 13/18 sp for metadata. Keep dates, decimal commas, units and longer Finnish names readable. |
| Page and group geometry | Retain 20 dp horizontal page padding, 16 dp top inset inside the app header and the 600 dp content cap. Use 12 dp within related content and 24–32 dp between sections. Count existing page spacing before adding new padding. |
| Panels, rows and controls | Use 16 dp rounded grouped panels, 12 dp field corners and the existing 14 dp primary-button radius. Aim for 16 dp panel padding, 64 dp minimum height for two-line rows and 56 dp for the main action. Keep heights flexible. Use flat fills with at most a 1 dp rule. |

Retain the natural color of equipment photos. Text and actions receive width first. The existing artwork gate allows a two-column composition only at a local width of at least 300 dp and font scale below 1.3. Reuse its width reservation and hide optional art at constrained sizes. Keep section emphasis typographic. Decorative side stripes and inline dot separators are outside the design.

## 3. Implementation order

Source links below open the owning module in this repository. Kotlin filenames and functions identify where to work even if line numbers change.

### Task 1 — Theme, page surfaces and common controls

**Owners**  
[Theme and type](../../../app/src/main/java/com/emmah/inshape/ui/theme/), [shared components](../../../app/src/main/java/com/emmah/inshape/ui/components/) and [navigation shell](../../../app/src/main/java/com/emmah/inshape/navigation/AppNavigation.kt).

- [ ] Apply the palette to `LightColors` and `DarkColors` in `InShapeColors.kt`. In `InShapeTheme.kt`, keep the application/scaffold background on the canvas color and map Material surfaces and containers used by menus, dialogs, fields and sheets to appropriate neutral surface levels. Inspect callers that currently assume both page and card use `background`. Keep instant theme switching and transparent system bars under the existing `ActivityTheme` and `ThemeSettings`.
- [ ] Add only the missing text roles in `Type.kt`. Make mixed-case display text available to the five named views through `DisplayHeading` in `Controls.kt`. Preserve its accessible heading and the original spoken title. Use a scoped style or parameter for an intentional design change that would otherwise alter unrelated headings. `DisplayValue` already styles numeric and non-numeric parts separately.
- [ ] Give target panels a single painted surface. `InShapeCard` currently defaults to page background and a strong outline, while `ListCard` provides row dividers without a surface. Use an explicit card color and quiet border at the redesigned callers. Let grouped lists reuse one shared surface treatment. Keep the existing plain-list presentation available to sheets and editors. Reuse existing corner tokens where they match. Add a scoped grouped-panel shape if changing the shared 20 dp card would affect unrelated screens. Leave the button dimension resource in place because the widget also uses it.
- [ ] In `SelectionControls.kt`, give the History and Library `ScreenTabs` a single grouped track with an ink selected segment. The current implementation draws a red underline and also serves Music. Scope the new appearance to these two callers. Preserve accessible tab roles, selected state and activation. Keep the period picker’s existing `SegmentedControl` measurement and wrap behavior. The two top-level tab labels must remain legible and reachable at large font scale.
- [ ] In `Buttons.kt`, give History and Library header add actions the matching rounded-square visual with a 48 dp hit target. In `NavigationBottomBar`, use a surface fill with a subtle top divider, full labels, and stronger text/icon weight on the selected item. Preserve three destinations, existing scroll/inset handling, `saveState`, `restoreState`, IME behavior and nested back navigation.
- [ ] Check Light, Dark and System with a card, filled button, field, sheet and bottom navigation visible. Toggle the app theme while a screen is open and confirm the existing selection survives. Smoke-check Settings, Music and a modal for unintended color inheritance. Native notification and widget layouts have separate owners and receive no redesign in this pass.

### Task 2 — Today

**Owner**  
[TodayScreen.kt](../../../app/src/main/java/com/emmah/inshape/feature/today/TodayScreen.kt). Use [Dates.kt](../../../app/src/main/java/com/emmah/inshape/ui/theme/Dates.kt) and [ArtworkHeader.kt](../../../app/src/main/java/com/emmah/inshape/ui/components/ArtworkHeader.kt) for formatting and responsive art.

- [ ] In `TodayScreen`, use localized `R.string.today` for the page title and place the date underneath in secondary Inter. Derive it from the supplied `today`, using Finnish weekday and day/month formatting, for example “Sunnuntai 29.11.”. If needed, add a Today-only formatter and a focused Finnish date-format test. The existing `todayTitle()` returns the short date and has a test. Keep other date usages and their formatting contracts intact. Music and Settings remain separate labeled targets on the right.
- [ ] For an idle saved routine, `TodayWorkoutCard` places the existing next-up label, actual routine title and `routineSummary` on the left. Use the existing `routineArtwork` selection on the right. Place the full-width `Aloita treeni` button below both columns. Use a flat card surface in place of the colored routine wash. Keep the alternative-routine action underneath. Tight layouts drop the ornamental image before narrowing the start action or truncating the name.
- [ ] Carry the same surface hierarchy through the existing branches. An enrolled program shows the scheduled session, start and review actions. An empty routine list allows starting an empty workout. An active workout retains its elapsed state, progress, resume tap and long-press cancellation with confirmation. Preserve optional health content and the current placement of recent history.
- [ ] In `TodayWeek`, put the heading and optional progress count on a shared baseline and give the seven day controls one surface. Recorded days show a filled check, today without a workout gets the red ring, and other days have a neutral outline. Retain the existing priority when today also has a workout and the accessible date/status for each day. Keep the count hidden when the weekly goal is unset. In the recent-workout row, render the actual date and known duration using the current formatters.
- [ ] Prove that the primary action starts the same routine/program as before, the alternate chooser opens, tapping a day opens that date in History, and a running workout resumes. Verify the card with a long routine name, without history and with artwork hidden.

### Task 3 — History and calendar

**Owner**  
[HistoryScreen.kt](../../../app/src/main/java/com/emmah/inshape/feature/history/HistoryScreen.kt), especially `HistoryCalendar`, `CalendarDay` and `CalendarMonthWorkouts`.

- [ ] Keep the page header, add-past-workout action and Calendar/Progress tabs. Give the whole calendar one surface. Month arrows and the selectable month heading stay on the first row. Use seven aligned columns, Monday first, with blank cells outside the month. Keep `monthGrid`, locale-aware day labels, month picker and the selected-day toggle.
- [ ] Give recorded days an ink fill and on-ink numeral. Today without a workout has an accent ring. A selected unrecorded date uses `surfaceStrong`. Preserve the existing recorded/current/selected precedence and the selected-day accessibility announcement. Check a month spanning six rows, a recorded current day, selecting a different day and returning to the full month.
- [ ] Below the calendar, group the existing count, sum of known durations and mean of known durations on one neutral surface. Let the three values wrap as a group when needed. Retain the duration coverage note and missing-duration placeholder. Keep unfinished drafts separately actionable, followed by the existing filtered or monthly workout list. Use the actual resource labels and chronological order.
- [ ] Verify a month with no workouts, one record without duration, multiple records on the same date and a past-workout draft. Selecting another month clears the prior date selection. Reopen a workout from its row. Confirm that the top plus still opens the ordinary past-entry flow and the chosen date is respected.

### Task 4 — Library

**Owners**  
[LibraryScreen.kt](../../../app/src/main/java/com/emmah/inshape/feature/library/LibraryScreen.kt), [ProgramScreen.kt](../../../app/src/main/java/com/emmah/inshape/feature/program/ProgramScreen.kt) and [exercise thumbnails](../../../app/src/main/java/com/emmah/inshape/feature/library/ExerciseThumbnail.kt).

- [ ] Keep `Treenit` and `Liikkeet` as the two tabs. On `Treenit`, group the existing available programs into one card and personal routines into another. If a program is enrolled, preserve the separate own-program section already supplied by `ProgramList`. Titles, frequency, duration ranges and routines come from the catalog and journal. Preserve the order and click targets.
- [ ] Use `ProgramListRow` for the whole tappable row and one chevron. Allow “Kolme lyhyttä kokovartalotreeniä” to occupy several lines. On the first available program row, a small existing plate illustration (`art_history_stacked_plates`) can echo the reference. Reserve the chevron and title width first, use the existing artwork visibility rule, and give decorative art no spoken label. Keep later rows plain. Personal routine rows use `routineSummary` and support missing duration.
- [ ] Apply the same page and list surfaces to `Liikkeet`. Keep its search field, favorites toggle, exercise IDs, actual thumbnails, recorded values and empty results. Retain the tab-specific add action for a routine or an exercise. Keep the existing difference between rows with chevrons and exercise rows that omit them.
- [ ] Verify both tabs, one enrolled program, search combined with favorites, an empty result and a saved exercise photo. Open a program, routine and exercise through their normal rows and navigate back. The selected tab and existing search behavior must match the pre-change flow.

### Task 5 — Exercise progress inside History

**Owners**  
[ProgressScreen.kt](../../../app/src/main/java/com/emmah/inshape/feature/progress/ProgressScreen.kt) and [ProgressCharts.kt](../../../app/src/main/java/com/emmah/inshape/feature/progress/ProgressCharts.kt). [ProgressCalculator.kt](../../../app/src/main/java/com/emmah/inshape/feature/progress/ProgressCalculator.kt) owns the underlying series.

- [ ] Keep `4 viikkoa`, `12 viikkoa` and `Kaikki`, including the current default of 12 weeks. Retain weekly attendance, the exercise list and body observations. Style the exercise detail at its current position. Keep the way back to all exercises and the direct entry for a preselected exercise ID.
- [ ] In `ProgressExerciseDetail`, show the exercise selector, then one surface containing the **latest comparable value**, the existing conditional `Ennätys` caption, non-zero change and its baseline date, the chart, and the comparison selector when available. Use the existing `DisplayValue` formatting. A latest result below the personal best keeps its real value. Assistance uses the existing lower-is-better rule. Switching device or measurement basis must update all related labels and values together.
- [ ] Use an ink-colored line, quiet grid and a final point with an ink rim and surface-colored center. Keep gaps where values are missing, the single-point case, correct units, existing date bounds, chart description and accessible data rows. The sample image has five date labels. Retain the app’s readable endpoint labels on narrow screens. Do not synthesize samples or smooth across missing entries. Apply the same neutral last-point treatment where the workout previous-result sparkline currently uses red.
- [ ] Test empty, single-point and multi-point series, changed equipment, an assistance exercise and a timed exercise. Verify comparison selection, data disclosure and period switching. Compare the light screenshot with the reference and review the dark chart against the History dark palette, including its axis text and outlined final point.

### Task 6 — Active workout and set entry

**Owners**  
[WorkoutScreen.kt](../../../app/src/main/java/com/emmah/inshape/feature/workout/WorkoutScreen.kt), [SetRow.kt](../../../app/src/main/java/com/emmah/inshape/feature/workout/SetRow.kt) and [Fields.kt](../../../app/src/main/java/com/emmah/inshape/ui/components/Fields.kt).

- [ ] In `CurrentWorkoutExercise`, keep position, exercise title, exercise details, setup, notes and options attached to their original targets. Apply the 36/44 sp mixed-case exercise heading. Let the full Finnish name wrap. Keep the live clock, music and finish actions and the existing compact header layout. In `PreviousWorkoutResult`, use a quieter inset with previous date, correctly labeled basis, last value and existing sparkline when available.
- [ ] Give the existing table header and set rows a single panel in `WorkoutSetEditor`. Use restrained separators and generous input height. Align weight and reps across rows with tabular figures. Keep the existing measurement label and data-driven columns. The kilograms in the image describe one kind of exercise. Keep duration-only sessions, machine levels, assistance, bodyweight and mixed historical records usable through their current editors.
- [ ] Use the existing `firstIncomplete` and `completedAt` logic. A completed row has an ink check and recorded values. The first unfinished row has an accent action, accent number and stronger editable values. Later unfinished rows use neutral controls. The current check is an action that can be pressed, while its semantic toggle state remains unchecked until completion. Keep the 48 dp hit target even if the visible rounded check is smaller. Preserve the existing row-number menu, future-row interactions and completed-value correction dialog.
- [ ] Keep `key(set.id)`, saveable field state, decimal handling, draft writes, keyboard focus and error-driven bring-into-view. Apply the existing width/font fallback to both header and rows. If inner width is below 280 dp or font scale is at least 1.3, stack the labeled fields. Avoid nested horizontal scrolling and duplicate card padding. Keep the next exercise, add-set action and pinned bottom action reachable with the keyboard open.
- [ ] Update the visual expectation in `RedesignInteractionTest.longWorkoutExerciseHeadingKeepsItsFullName`. It currently asserts the literal uppercase render. Compare the rendered string with the localized source name in its original case and retain the heading semantics and no-overflow assertions. Run the existing undo/correction tests, including the combined narrow/large-font case. Complete, undo, correct and reopen a set, then finish the workout and verify the recorded values.

## 4. Verification and acceptance

### Isolated setup and focused commands

Run these commands during implementation from the repository root in PowerShell. Start on a disposable test emulator. The debug build can use the personal app's package ID by default. Use the project's isolated debug suffix for the device examples below. Record the emulator serial and its original size, density, font scale and theme before changing settings.

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests '*ThemeSettingsTest' --tests '*DatesTest' --tests '*RedesignInteractionTest' --tests '*LibraryWorkflowCoverageTest' --tests '*ProgramNavigationFlowTest' --tests '*ProgressHistoryCoverageTest' --tests '*ProgressComparisonCoverageTest' --tests '*SetRowTest' --tests '*EndToEndJournalTest' --console=plain
.\gradlew.bat -PassistantTestInstall=true :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --console=plain
```

The first command exercises shared Compose tests through the existing `testDebug` source set. Inspect the actual results and skips. Building the APKs does not execute device tests. The following recipe shows the **320 dp / 200%, Dark** matrix cell. Use the serial of the designated emulator, then repeat with the other combinations below. Install both APKs from the same suffixed build. Confirm the runner name with `pm list instrumentation` before using it.

```powershell
$testSerial = 'REPLACE_WITH_TEST_EMULATOR_SERIAL'
adb -s $testSerial install -r app/build/outputs/apk/debug/app-debug.apk
adb -s $testSerial install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s $testSerial shell pm list instrumentation
adb -s $testSerial shell wm density 320
adb -s $testSerial shell wm size 640x1656
adb -s $testSerial shell settings put system font_scale 2.0
$runner = 'com.emmah.inshape.assistanttest.test/androidx.test.runner.AndroidJUnitRunner'
$layoutCase = 'com.emmah.inshape.ReferenceLayoutTest#allReferenceScreensScrollWithoutTextClipping'
$states = 'TodayStrength,HistoryNovember,ProgressWithHistory,ActiveWorkoutPartiallyDone'
adb -s $testSerial shell am instrument -w -r -e class $layoutCase -e themeMode Dark -e captureLabel warm-320-200-dark -e referenceStates $states $runner
```

Check the instrumentation test count and result and the reported `screenWidthDp` and `fontScale` in the geometry output. Device settings alone do not prove that the activity received that configuration. At 320 dpi, use a width of 780 px for 390 dp and 640 px for 320 dp. Keep system bars, keyboard and bottom inset under platform control. Restore the test emulator's recorded settings when done.

### Screen states and comparison procedure

| Target | How to reach it | Evidence to inspect |
| --- | --- | --- |
| Today | `TodayStrength`, then `TodayWithActiveWorkout` and `Empty` for the alternative states | Idle composition, active resume/cancel, settings/music, week and latest row |
| History | `HistoryNovember` at the top of Calendar | Month grid, day selection, three summaries and first workout row |
| Library | Start `TodayStrength`, tap **Kirjasto**, capture **Treenit**, then open **Liikkeet** | Genuine Library root with bottom navigation, program rows, long name, plus action, search and thumbnails |
| Progress | `ProgressWithHistory` supplies a preselected exercise. Scroll to its detail and show the value, chart and comparator where applicable | Real exercise chart, readable units, access back to the exercise list |
| Active workout | `ActiveWorkoutPartiallyDone`, then open keyboard and complete/correct a set | Current and completed rows, previous result, header actions and bottom action |

Use [ReferenceLayoutTest](../../../app/src/androidTest/java/com/emmah/inshape/ReferenceLayoutTest.kt), [ReferenceScreenCapture](../../../app/src/androidTest/java/com/emmah/inshape/ReferenceScreenCapture.kt) and [DemoFixtures](../../../app/src/debug/java/com/emmah/inshape/demo/DemoFixtures.kt). The layout case above begins at each fixture's initial scroll position. `LibraryRoutineExpanded` opens a routine detail. Capture the Library root by tapping the actual tab. The existing Library capture path saves the workouts tab only in Light. Enable the same root capture in Dark inside that scenario or capture it manually on the test emulator. Likewise, take the Progress detail screenshot after scrolling when it falls below the initial viewport. A settings dialog, routine detail or attendance-only screenshot cannot establish a visual match for those two references.

### Required width, type and appearance matrix

Run each row in **both Light and Dark**. Use a single ordinary-size viewport per screen and theme for visual sign-off. At stress sizes retain scroll/clipping results and a screenshot for any disputed or failing layout. Exercise System mode once by switching the emulator's system theme while the app uses System, then confirm that explicit Light and Dark still override it.

| Effective width and font | What must pass on all five screens |
| --- | --- |
| 390 dp at 100% | Compare the two top-level colorways and their image hierarchy. Verify tab selection, CTA contrast, chart units, set status and readable secondary text. |
| 320 dp at 100% | Full Finnish labels remain accessible, optional artwork yields space, long exercise/program names wrap, and numeric controls keep their hit targets. |
| 390 dp at 200% | Headings, period options, summaries, header actions and set fields reflow. The whole page scrolls and the pinned workout action remains accessible with the IME open. |
| 320 dp at 200% | Open each top-level tab, select a calendar date, navigate between the Library tabs, read progress data, enter a decimal load, correct a set and reach finish. No clipped labels, overlapping hit areas, lost focus or horizontal panning. |

For the seven-column calendar, check the entire allocated day cell as a target at 320 dp. Seven 48 dp-wide cells cannot fit across a 320 dp viewport. Preserve seven equal columns, full-cell click targets and at least the existing calendar row height. Inspect the spoken full date, recorded status and selected state. For Today, ensure the weekday label and mark activate the same day. For the workout editor, keyboard and TalkBack users must be able to identify the set, field label, completion state and any error independently of color.

### Completion checklist for a future implementation

- [ ] Compare the three top-level screens against all six paired references and the other two screens against their light references and the dark design contract. Accept localized dates, user content, native system UI, available controls and responsive stacking as legitimate differences. Record any other visible difference with its reason.
- [ ] Verify the supported flows using the targeted JVM tests, device interactions and layout matrix. Report actual passes, failures, skips, configuration and remaining gaps separately. Check contrast on real screenshots for text, tabs, marks and editable fields.
- [ ] Inspect the implementation diff for presentation scope. Preserve the current navigation destinations, saved workouts, calculation rules, user photos, theme preference and integrations. Use the disposable emulator for fixtures and retain only the final comparison evidence needed for review.

The deliverable for the planning request is this document and its linked design references. The implementation tasks above are pending.
