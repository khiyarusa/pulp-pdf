package dev.pumpkinlabs.pulp

import android.content.Intent
import androidx.activity.ComponentActivity

/** Release builds have no debug hooks. */
object DebugEvidence {
    fun applyLaunchExtras(activity: ComponentActivity, intent: Intent?) = Unit
}
