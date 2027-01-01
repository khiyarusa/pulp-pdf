package dev.pumpkinlabs.pulp

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val sharedUri = MutableStateFlow<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        DebugEvidence.applyLaunchExtras(this, intent)
        handleIntent(intent)
        val t0 = android.os.SystemClock.uptimeMillis()
        setContent {
            PulpApp(
                sharedUri = sharedUri,
                onConsumeUri = { sharedUri.value = null },
            )
        }
        android.util.Log.i(
            "PulpStart",
            "activity_set_content_ms=${android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()} onCreate_block_ms=${android.os.SystemClock.uptimeMillis() - t0}",
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: intent.data
            else -> null
        }
        if (uri != null) sharedUri.value = uri
    }
}
