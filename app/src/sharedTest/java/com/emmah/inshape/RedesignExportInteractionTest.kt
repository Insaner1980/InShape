package com.emmah.inshape

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RedesignExportInteractionTest : RedesignInteractionFixture() {
    @Test fun exportOffersSaveAndShareForBothFormatsWithoutManualSelection() {
        launch("HistoryNovember", "Export")
        compose.onNodeWithText(ui(R.string.all_workouts)).assertExists()
        compose.onNodeWithText(ui(R.string.save_to_files)).assertIsEnabled()
        compose.onNodeWithContentDescription(ui(R.string.include_notes)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(ui(R.string.include_check_ins)).performScrollTo().performClick()
        click("CSV")
        compose.onNodeWithText(ui(R.string.save_to_files)).assertIsEnabled()
        compose.onNodeWithText(ui(R.string.share)).assertIsEnabled()
        compose.onNodeWithText("Select all").assertDoesNotExist()
    }

    @Test fun exportCancellationIsShownOnlyOnceWhenReturningToExport() {
        launch("HistoryNovember", "Settings")
        click(ui(R.string.export))
        compose.onNodeWithText(ui(R.string.period)).assertExists()
        compose.runOnIdle { journalViewModel.transfers.exportCancelled(id = null, format = "PDF") }
        compose.onNodeWithText(ui(R.string.export_cancelled)).assertIsDisplayed()
        compose.onNodeWithContentDescription(ui(R.string.back)).performClick()
        click(ui(R.string.export))
        compose.onNodeWithText(ui(R.string.period)).assertExists()
        compose.onNodeWithText(ui(R.string.export_cancelled)).assertDoesNotExist()
    }
}
