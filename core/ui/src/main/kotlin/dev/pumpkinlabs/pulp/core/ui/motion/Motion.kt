package dev.pumpkinlabs.pulp.core.ui.motion

import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** True when the user asked the system to reduce motion (animator scale 0). */
val LocalReduceMotion = compositionLocalOf { false }

@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/** Shared spring specs for the whole app so motion feels like one physical system. */
object PulpMotion {
    val press: SpringSpec<Float> = spring(dampingRatio = 0.55f, stiffness = 520f)
    val pop: SpringSpec<Float> = spring(dampingRatio = 0.45f, stiffness = 420f)
    val slide: SpringSpec<Float> = spring(dampingRatio = 0.78f, stiffness = 360f)
    val gentle: SpringSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 260f)
    val enter: SpringSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 340f)
    val settle: SpringSpec<Float> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 300f)
}
