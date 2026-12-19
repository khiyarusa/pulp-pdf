package dev.pumpkinlabs.pulp.feature.reader

import android.content.Context
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.pumpkinlabs.pulp.core.ui.theme.PulpTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private fun Modifier.oldConsumingModifier(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            event.changes.forEach { change -> if (!change.isConsumed) change.consume() }
        }
    }
}

/**
 * Regression tests for Compose chrome layered above full-screen Android views. The original
 * touch-blocking modifier consumed events in the parent Main pass, which cancelled child taps
 * during the Final-pass consumption check. These tests verify both that buttons work and that
 * blank chrome areas do not leak touches to the canvas beneath.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderTouchOwnershipTest {
    @get:Rule
    val composeRule = createComposeRule()

    private class TouchSpyView(context: Context) : View(context) {
        var downCount = 0
        var totalEvents = 0
        override fun onTouchEvent(event: MotionEvent): Boolean {
            totalEvents++
            if (event.actionMasked == MotionEvent.ACTION_DOWN) downCount++
            return true
        }
    }

    private class FallthroughSpyView(context: Context, private val handle: Boolean) : View(context) {
        var downCount = 0
        var totalEvents = 0
        override fun onTouchEvent(event: MotionEvent): Boolean {
            totalEvents++
            if (event.actionMasked == MotionEvent.ACTION_DOWN) downCount++
            return handle
        }
    }

    @Test
    fun topNonConsumingAndroidViewFallsThroughToReaderViewBelow() {
        var bottom: FallthroughSpyView? = null
        var top: FallthroughSpyView? = null
        composeRule.setContent {
            PulpTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { ctx -> FallthroughSpyView(ctx, handle = true).also { bottom = it } },
                        modifier = Modifier.fillMaxSize(),
                    )
                    AndroidView(
                        factory = { ctx -> FallthroughSpyView(ctx, handle = false).also { top = it } },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        composeRule.onRoot().performTouchInput { click(center) }
        composeRule.runOnIdle {
            assertEquals("Top overlay must see the down event", 1, top!!.downCount)
            assertEquals("Underlying reader view must receive the touch when overlay declines", 1, bottom!!.downCount)
        }
    }

    @Test
    fun oldConsumingParentBreaksButtonAndClickableChildren() {
        var buttonClicks = 0
        var clickableClicks = 0
        composeRule.setContent {
            PulpTheme {
                Surface(modifier = Modifier.fillMaxWidth().height(160.dp).oldConsumingModifier()) {
                    Box {
                        Button(onClick = { buttonClicks++ }, modifier = Modifier.testTag("btn")) { Text("Button") }
                        Box(
                            modifier = Modifier
                                .padding(top = 80.dp)
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("row")
                                .clickable { clickableClicks++ },
                        ) { Text("Row") }
                    }
                }
            }
        }
        composeRule.onNodeWithTag("btn").performClick()
        composeRule.onNodeWithTag("row").performClick()
        composeRule.runOnIdle {
            assertEquals("Old consuming parent cancels Button clicks", 0, buttonClicks)
            assertEquals("Old consuming parent cancels clickable row taps", 0, clickableClicks)
        }
    }

    @Test
    fun buttonInsideBlockingSurfaceReceivesClick() {
        var clicks = 0
        var spy: TouchSpyView? = null
        composeRule.setContent {
            PulpTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { ctx -> TouchSpyView(ctx).also { spy = it } },
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(96.dp)
                            .testTag("chrome")
                            .blockCanvasTouchThrough(),
                    ) {
                        Button(onClick = { clicks++ }) { Text("Tap me") }
                    }
                }
            }
        }
        composeRule.onNodeWithText("Tap me").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals("Button click must fire through chrome blocker", 1, clicks)
            assertEquals("AndroidView beneath chrome must not receive button tap", 0, spy!!.totalEvents)
        }
    }

    @Test
    fun blankChromeAreaBlocksTouchesFromUnderlyingCanvasView() {
        var spy: TouchSpyView? = null
        composeRule.setContent {
            PulpTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { ctx -> TouchSpyView(ctx).also { spy = it } },
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(96.dp)
                            .testTag("chrome")
                            .blockCanvasTouchThrough(),
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Text("Chrome", modifier = Modifier.align(Alignment.Center))
                        }
                    }
                }
            }
        }
        composeRule.onNodeWithTag("chrome").performTouchInput { click(Offset(4f, 4f)) }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals("Blank chrome touch must not reach AndroidView beneath", 0, spy!!.totalEvents)
        }
    }
}
