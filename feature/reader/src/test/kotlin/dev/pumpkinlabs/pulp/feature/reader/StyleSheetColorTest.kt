package dev.pumpkinlabs.pulp.feature.reader

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import dev.pumpkinlabs.pulp.core.common.annotation.ColorPalette
import dev.pumpkinlabs.pulp.core.common.model.AnnotationMode
import dev.pumpkinlabs.pulp.core.common.model.AnnotationPresets
import dev.pumpkinlabs.pulp.core.common.model.Tool
import dev.pumpkinlabs.pulp.core.ui.theme.PulpTheme
import dev.pumpkinlabs.pulp.feature.reader.ui.StyleSheet
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Regression tests for the colour sheet: swatches stay opaque and custom hex is normalized. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StyleSheetColorTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun setSheet(onColor: (Long) -> Unit, onAutoColor: () -> Unit = {}) {
        composeRule.setContent {
            PulpTheme {
                StyleSheet(
                    state = ReaderUiState(
                        mode = AnnotationMode.DRAWING,
                        activeTool = Tool.BALLPOINT,
                        activeStyle = AnnotationPresets.defaultStyle(Tool.BALLPOINT),
                    ),
                    selectedAnnotations = emptyList(),
                    onColor = onColor,
                    onToggleFavorite = {},
                    onAutoColor = onAutoColor,
                    onApply = { _ -> },
                    onDismiss = {},
                )
            }
        }
    }

    @Test
    fun paletteSwatchAppliesOpaqueColorAndAutoColorInvokesCallback() {
        var picked: Long? = null
        var autoClicks = 0
        setSheet(onColor = { picked = it }, onAutoColor = { autoClicks++ })

        composeRule.onNodeWithContentDescription("Crimson").performClick()
        composeRule.runOnIdle { assertEquals(0xFF991B1B, picked) }

        composeRule.onNodeWithText("Auto color").performClick()
        composeRule.runOnIdle { assertEquals(1, autoClicks) }
    }

    @Test
    fun customHexNormalizesAlphaAndAppliesOnlyOnTap() {
        var picked: Long? = null
        setSheet(onColor = { picked = it })

        composeRule.onNodeWithText("#1F2328").performTextReplacement("#7F123456")
        composeRule.runOnIdle { assertEquals(null, picked) }
        composeRule.onNodeWithText("Apply").performClick()
        composeRule.runOnIdle { assertEquals(0xFF123456, picked) }
    }

    @Test
    fun everyPaletteColorHasDistinctName() {
        for (palette in listOf(ColorPalette.penColors, ColorPalette.highlighterColors)) {
            val names = palette.map { it.name }
            assertEquals(names.size, names.distinct().size)
        }
    }
}
