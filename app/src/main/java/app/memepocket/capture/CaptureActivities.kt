package app.memepocket.capture

import android.app.Activity
import android.content.Context
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import app.memepocket.services.ProjectionService

/**
 * Transparent trampoline for the QS tile and notification action: starting
 * capture from here lets the shade collapse first, so it is not in the shot.
 */
class CaptureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CaptureController.startCapture(this)
        finish()
    }
}

/**
 * Asks Android for screen-capture (MediaProjection) consent, hands the
 * session to [ProjectionService] to hold, then captures after a short delay
 * so the consent dialog is gone and the underlying app is visible again.
 */
class ProjectionPermissionActivity : ComponentActivity() {

    private val launcher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ProjectionService.start(this, result.resultCode, data)
            // Let the service come up and the dialog disappear.
            Handler(Looper.getMainLooper()).postDelayed(
                { CaptureController.captureWithProjection(applicationContext) },
                750,
            )
        } else {
            CaptureController.onPermissionDenied(this)
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        try {
            launcher.launch(manager.createScreenCaptureIntent())
        } catch (e: Exception) {
            CaptureController.onPermissionDenied(this)
            finish()
        }
    }
}
