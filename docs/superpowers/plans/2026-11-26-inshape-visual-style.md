# InShape visual style implementation plan

Use the active workout as the reference screen for the whole app. The exercise name should be the first thing a lifter sees, the load and reps the next, and a single red check the easiest action to find. On other screens, carry over the condensed headlines, quiet labels and flat lists. Let red keep its meaning during a workout.

The visual reference is the supplied `Screenshot 2026-11-26 120638.png`. Its screen interior provides the light palette below. Its typeface is unidentified. **Anton Regular** is the proposed match for the tall, heavy capitals and narrow figures. **Inter**, already bundled with InShape, supplies the smaller, more open text. The dark palette is a proposed companion to the light reference.

## Colour and type

| Role | Light | Dark | Where it belongs |
| --- | --- | --- | --- |
| Canvas | `#FFFFFF` | `#0D0D0E` | Page, set list and navigation background |
| Inset surface | `#F2F2F3` | `#1B1B1D` | Previous result, grouped inputs and quiet icon backgrounds |
| Ink | `#0D0D0E` | `#F5F5F6` | Headings, recorded values, primary buttons and completed checks. Use the canvas colour for content on ink. |
| Secondary text | `#6B6B70` | `#ADADB2` | Units, metadata, dates and supporting labels |
| Divider | `#E7E7E7` | `#343437` | Thin horizontal rules between rows, drawn with the existing 1 dp divider |
| Current set action | `#FF2A1F` | `#FF645A` | First unfinished set's check. Use a white check in Light and an ink-dark check (`#0D0D0E`) in Dark. |
| Error or destructive action | `#B3261E` | `#F2B8B5` | Existing error role, with the field message or destructive verb visible |

White on the reference red has **3.75:1** contrast, suitable for the check icon. Use ink for small text. The secondary grey reaches **4.74:1** on the light inset. Use a distinct focus outline on editable fields.

| Text role | Proposed size / line height | Use |
| --- | --- | --- |
| Current exercise | Anton Regular 44 / 52 sp | Uppercase, left aligned, allowed to wrap to the full name |
| Main page heading | Anton Regular 32 / 40 sp | One heading per page. Keep list titles, sheets and buttons in mixed-case Inter. |
| Current load and reps | Anton Regular 28 / 36 sp | Centre each value in its own column. Use 22 / 30 sp for recorded values and 24 / 32 sp for the previous result. |
| Body, labels and units | Inter 16 / 22 sp and 13 / 18 sp | Keep current body styles. Use Inter with tabular figures for the ticking clock and align units beside the corresponding value. |

Start with Anton's natural width and weight. Apply uppercase at display time to headings only. Check the actual Finnish title *Rintapunnerrus laitteessa*, the capitals Ä and Ö, and the decimal comma in *82,5 kg*. Keep the full exercise name accessible in its original spelling. Bundle `Anton-Regular.ttf` locally and include its copyright and OFL notice in the distributed app. [Google Fonts distribution](https://github.com/google/fonts/tree/main/ofl/anton) and [Anton licence](https://raw.githubusercontent.com/google/fonts/main/ofl/anton/OFL.txt).

## The active workout

| From top to bottom | Implementation |
| --- | --- |
| Session header | Consolidate the current clock header and illustrated workout banner. Use a quiet round Android back button, the session name above a small elapsed clock, and an ink pill for **Lopeta ja tallenna**. Keep music reachable. When the Finnish actions need more room, place them on a second line. Retain the start time and progress information. |
| Exercise heading | Put the selected exercise's position in the workout order and its available equipment label above the large exercise name. Separate the two labels with space or a line break. Keep the name tappable for exercise details and give the options menu its own touch target. Show machine settings when available. |
| Previous result | Restyle `PreviousWorkoutResult` as a shallow grey panel. Lead with its date and the recorded result for the same exercise, equipment and measurement basis. Keep its note below. Where two or more comparable numeric observations exist, reuse the Progress sparkline and label the quantity it plots. Draw a thin ink line with a small red endpoint at the latest recorded value. Keep gaps visible. With one observation show the result alone. With no matching history omit the panel. |
| Set list | Place set number, load or measurement, reps and completion on the same grid. Use flat rows with fine dividers. Completed sets show ink figures and a filled ink check. The first unfinished set shows large editable figures inside rounded outlines and the red check. Later sets stay editable, with a neutral outline check. Keep direct numeric entry, decimal input, undo, correction and set options. The reference's plus/minus controls would require new increment rules, so use the existing number fields here. |
| Next exercises | Keep **Add set** as a quiet text action below the final row. Under **Seuraavaksi**, align the movement name left and its planned summary right when both fit. Stack the summary beneath a long name. Preserve tap-to-select and the separate completed-exercise list. |
| Bottom action | Keep **Liike tehty** in the existing bottom action area. The red check records one set, this button completes the exercise, and the header action finishes the session. Retain the current keyboard handling, finish review path and past-workout editor. |

Use the existing 20 dp page margins, 8 dp between related controls and 12 dp corners on the metric panel and input fields. Keep set rows at least 52 dp high and all actions at least 48 × 48 dp. Put the set list directly on the page so its columns align with the title and result panel. Use Android's own system bars and insets.

Use actual completed work for the history panel. InShape already distinguishes weight, machine level, assistance, bodyweight reps and time. A recorded load can go in the reference's metric slot under its own label. Estimated one-rep max and predictive record notices would require separate product logic. A timed movement should lead with its minutes field. Speech, progression suggestions and notes remain reachable in their existing contexts.

## How the style carries through the app

| Surface | Apply the hierarchy |
| --- | --- |
| Today | Use the date as the condensed heading and the next workout as the main item. Keep Start in ink. On the active card, make the running time easy to scan. Preserve tap to resume and long-press to cancel with confirmation. |
| Library, programs and exercise details | Give each detail page one display heading. Keep long movement names and instructions in Inter. Retain equipment photos and movement guides where they help identify a movement. Keep one-tap program enrollment, allow preparation without starting the timer, and keep Start on Today. |
| History, Progress and finish summary | Use condensed figures for the selected measurement or session total, with the unit adjacent. Use quiet labels, monochrome chart lines and the existing gaps for missing observations. Keep planned and recorded values visibly labelled. |
| Check-in, Settings, assistant and Music | Apply display type to page headings and keep forms, transcripts, track names and setting rows in Inter. Preserve the body map, album art, playback controls and appearance choices. Use the shared ink treatment for primary actions. |

## Implementation order and acceptance

1. **Add the theme roles.** Work in `ui/theme/Type.kt`, `InShapeColors.kt` and `InShapeTheme.kt`. Add an explicit display style and a current-set accent. Keep Material primary mapped to ink. Reuse `Dimens.kt` and `InShapeShapes.kt` for spacing and shapes. Apply the display style at the intended call sites so a shared Material title style cannot accidentally enlarge every dialog or field.
2. **Build the active-workout reference first.** In `feature/workout/WorkoutScreen.kt`, rearrange the existing header, previous result and upcoming rows. In `SetRow.kt` and the set-table path in `ui/components/Fields.kt`, apply the three row states using the existing `firstIncomplete` and saved completion values. Reuse `feature/progress/ProgressCalculator.kt` and `ProgressCharts.kt` for comparable history. Keep the existing callbacks for draft writes, completion and finishing. Compare the `ActiveWorkoutPartiallyDone` demo with the supplied image at normal size before rolling out the style.
3. **Apply the screen mapping.** Update the existing page headings, principal values and list surfaces. Use the shared components in `Controls.kt`, `Lists.kt` and `Buttons.kt` where the role is app-wide. Keep a workout-specific control local. Check Today, an exercise detail, Progress and Settings together in Light and Dark, then check that System follows the device.
4. **Verify layout and interaction.** Run the existing `SetRowTest`, relevant cases in `RedesignInteractionTest` and the finish and cancellation paths in `EndToEndJournalTest`. Use `ReferenceLayoutTest.allReferenceScreensScrollWithoutTextClipping` on an isolated test installation with demo data. Check each configuration below in both themes. The personal journal on the Pixel is outside the test fixture.

| Width and font scale | Acceptance check |
| --- | --- |
| 390 dp at 100% | Exercise name dominates the first viewport. The result and first editable set are easy to locate. Exactly one unfinished set has the red action when such a set exists. Completed and upcoming rows are distinguishable without colour. |
| 320 dp at 100% | The full Finnish exercise name wraps. Back, music, finish and set options remain reachable. Let rows stack as soon as the available width cannot hold the fields and touch targets. |
| 390 dp at 200% | Preserve the existing stacked set editor with explicit labels. Units, errors and decimal values remain readable with the keyboard open. |
| 320 dp at 200% | Complete a set, undo it, correct a recorded value, switch exercise and finish. All controls remain reachable by vertical scrolling and TalkBack. No clipped title, overlapping actions or horizontal panning. |

Use TalkBack to confirm that each completion action identifies its set number and checked state. Check an empty workout, a timed exercise and an exercise with no history alongside the partially completed strength workout. The device comparison should establish the typography, colour and hierarchy, while the interaction tests establish that the same workout can still be recorded and saved. [Android accessibility guidance](https://developer.android.com/guide/topics/ui/accessibility/apps).
