package app.memepocket.services

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import app.memepocket.capture.CaptureController
import app.memepocket.data.SettingsStore
import java.util.concurrent.Executor

/**
 * Optional booster, deliberately minimal:
 *  - instant screenshots via takeScreenshot (API 30+), no consent prompt
 *  - volume-key shortcut (double Volume Down / Volume Up+Down together)
 *  - remembers the foreground app so memes are tagged Reddit/Facebook/etc.
 *  - heartbeat so the health screen can tell "on but dead" from "working"
 * It never retrieves window content. If an OEM battery manager turns it off,
 * the bubble / assistant / QS tile + MediaProjection path keeps working.
 */
class MemeAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var heartbeatRunnable: Runnable? = null

    // Volume-key shortcut state.
    private var pendingKeyCode: Int = 0
    private var pendingAdjust: Runnable? = null
    private var lastDownKeyCode: Int = 0
    private var lastDownAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        CaptureController.accessibilityService = this
        beat()
        val runnable = object : Runnable {
            override fun run() {
                beat()
                handler.postDelayed(this, 60_000)
            }
        }
        heartbeatRunnable = runnable
        handler.postDelayed(runnable, 60_000)
    }

    private fun beat() {
        SettingsStore.setHeartbeat(applicationContext, System.currentTimeMillis())
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui") return
        SettingsStore.setLastForegroundPackage(applicationContext, pkg)
        beat()
    }

    override fun onInterrupt() {
        // Nothing to interrupt; captures are one-shot.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        if (CaptureController.accessibilityService === this) {
            CaptureController.accessibilityService = null
        }
        heartbeatRunnable?.let { handler.removeCallbacks(it) }
        heartbeatRunnable = null
        cancelPendingAdjust()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun captureScreenshot(onSuccess: (Bitmap) -> Unit, onFailure: () -> Unit) {
        val executor: Executor = mainExecutor
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                executor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val hardwareBuffer = result.hardwareBuffer
                        val bitmap = try {
                            Bitmap.wrapHardwareBuffer(hardwareBuffer, result.colorSpace)
                                ?.copy(Bitmap.Config.ARGB_8888, false)
                        } catch (e: Exception) {
                            null
                        } finally {
                            hardwareBuffer.close()
                        }
                        if (bitmap != null) onSuccess(bitmap) else onFailure()
                    }

                    override fun onFailure(errorCode: Int) {
                        onFailure()
                    }
                },
            )
        } catch (e: Exception) {
            onFailure()
        }
    }

    /**
     * Volume shortcut handling. Single presses must still change the volume,
     * so a press is held for a short window: a second Volume Down inside the
     * window means "clip" (double-press), the opposite key means "clip"
     * (combo), otherwise the delayed volume change is applied. Holding a key
     * (repeat events) adjusts immediately, like normal.
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        val settings = SettingsStore.load(applicationContext)
        if (!settings.doubleVolumeDown && !settings.volumeCombo) return false
        val keyCode = event.keyCode
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return false
        }
        if (event.action == KeyEvent.ACTION_UP) {
            // Swallow the up for keys we consumed on the way down.
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false

        if (event.repeatCount > 0) {
            // Long-press: behave like a normal volume hold.
            cancelPendingAdjust()
            adjustVolume(keyCode)
            return true
        }

        val now = System.currentTimeMillis()
        val pending = pendingKeyCode
        if (pending != 0 && now - lastDownAtMs <= DOUBLE_PRESS_WINDOW_MS) {
            val isDoubleDown = settings.doubleVolumeDown &&
                pending == KeyEvent.KEYCODE_VOLUME_DOWN &&
                keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
            val isCombo = settings.volumeCombo && pending != keyCode
            if (isDoubleDown || isCombo) {
                cancelPendingAdjust()
                lastDownKeyCode = 0
                CaptureController.startCapture(applicationContext)
                return true
            }
            // Same key again but that shortcut is off: apply the held press
            // now and hold this one, so volume still moves two steps.
            cancelPendingAdjust()
            adjustVolume(pending)
        }

        pendingKeyCode = keyCode
        lastDownKeyCode = keyCode
        lastDownAtMs = now
        val adjust = Runnable {
            pendingKeyCode = 0
            pendingAdjust = null
            adjustVolume(keyCode)
        }
        pendingAdjust = adjust
        handler.postDelayed(adjust, DOUBLE_PRESS_WINDOW_MS)
        return true
    }

    private fun cancelPendingAdjust() {
        pendingAdjust?.let { handler.removeCallbacks(it) }
        pendingAdjust = null
        pendingKeyCode = 0
    }

    private fun adjustVolume(keyCode: Int) {
        try {
            val audio = getSystemService(AUDIO_SERVICE) as AudioManager
            val direction = if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                AudioManager.ADJUST_RAISE
            } else {
                AudioManager.ADJUST_LOWER
            }
            audio.adjustSuggestedStreamVolume(
                direction,
                AudioManager.USE_DEFAULT_STREAM_TYPE,
                AudioManager.FLAG_SHOW_UI,
            )
        } catch (e: Exception) {
            // Volume UI is best-effort; never crash the service over it.
        }
    }

    companion object {
        private const val DOUBLE_PRESS_WINDOW_MS = 380L
    }
}
