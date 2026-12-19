package dev.pumpkinlabs.pulp.feature.reader

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import dev.pumpkinlabs.pulp.core.ui.theme.PulpTheme
import dev.pumpkinlabs.pulp.feature.reader.ui.SearchSheet
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Guards the low-latency local-query architecture of the reader search sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchSheetInputTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun typedQueryAppearsImmediatelyEvenWhenSearchStateDoesNotChange() {
        val queries = ArrayList<String>()
        // Deliberately pass a static SearchUiState (query = ""): if the field depended on parent
        // state updates to display characters, typing would lag behind ViewModel recompositions.
        composeRule.setContent {
            PulpTheme {
                SearchSheet(
                    search = SearchUiState(),
                    hasOcrPages = false,
                    onQueryChange = { queries.add(it) },
                    onSubmit = {},
                    onSelectResult = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("newton")
        composeRule.runOnIdle {
            assertEquals("newton", queries.lastOrNull())
        }
        composeRule.onNodeWithText("newton").assertExists()
    }
}
