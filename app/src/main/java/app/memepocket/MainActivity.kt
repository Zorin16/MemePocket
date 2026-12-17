package app.memepocket

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import app.memepocket.ui.MemePocketApp
import app.memepocket.ui.MemePocketTheme

class MainActivity : ComponentActivity() {

    private var openMemeId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openMemeId = intent?.getStringExtra(EXTRA_OPEN_MEME_ID)
        requestNotificationPermissionIfNeeded()
        setContent {
            MemePocketTheme {
                MemePocketApp(activity = this, openMemeId = openMemeId)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openMemeId = intent.getStringExtra(EXTRA_OPEN_MEME_ID)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                42,
            )
        }
    }

    companion object {
        const val EXTRA_OPEN_MEME_ID = "open_meme_id"
    }
}
