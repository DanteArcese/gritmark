package dev.gritmark.core.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.gritmark.core.ui.theme.GritmarkTheme

/** Shown by Health Connect when the user asks why Gritmark wants access (privacy policy). */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GritmarkTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp).verticalScroll(rememberScrollState())) {
                        Text("Gritmark and your health data", style = MaterialTheme.typography.headlineSmall)
                        Text(PRIVACY_TEXT, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 16.dp))
                    }
                }
            }
        }
    }

    companion object {
        const val PRIVACY_TEXT = """Gritmark keeps everything you log on this phone. It has no account, no server, no analytics and no ads.

With your permission, Gritmark writes your finished workouts, runs and rides (including routes), nutrition and body weight to Health Connect so other apps you choose can use them. If you allow reading exercise, Gritmark imports sessions recorded by other apps such as a watch.

Food searches send only the text you type to USDA FoodData Central, and barcode lookups send only the barcode to Open Food Facts. Your food log is never sent anywhere.

You can revoke access at any time in Health Connect settings."""
    }
}
