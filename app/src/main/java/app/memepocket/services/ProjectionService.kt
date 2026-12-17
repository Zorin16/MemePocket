package app.memepocket.services

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.memepocket.MainActivity
import app.memepocket.R

/**
 * Holds the MediaProjection session so capture is instant after the one-time
 * consent. One VirtualDisplay + ImageReader stay alive for the session
 * (Android 14+ only allows one VirtualDisplay per consent token); frames are
 * drained continuously so the frame grabbed on trigger is always fresh.
 * The foreground notification explains itself and carries a Stop action.
 */
class ProjectionService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var readerThread: HandlerThread? = null
    private var readerHandler: Handler? = null
    private var width = 0
    private var height = 0
    private var densityDpi = 0

    @Volatile private var pendingSuccess: ((Bitmap) -> Unit)? = null
    @Volatile private var pendingFailure: (() -> Unit)? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSession()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                startAsForeground()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_DATA)
                }
                if (resultCode == Activity.RESULT_OK && data != null) {
                    startSession(resultCode, data)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopSession()
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun hasSession(): Boolean = projection != null && virtualDisplay != null

    private fun startAsForeground() {
        BubbleService.ensureChannel(this)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                )
            } else {
                startForeground(NOTIFICATION_ID, buildNotification())
            }
        } catch (e: Exception) {
            // Health screen reports capture state; never crash here.
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            20,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            21,
            Intent(this, ProjectionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, "memepocket_capture")
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Screen capture ready")
            .setContentText("MemePocket can clip the screen when you trigger it")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun displaySize(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            Triple(
                bounds.width(),
                bounds.height(),
                resources.displayMetrics.densityDpi,
            )
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    private fun startSession(resultCode: Int, data: Intent) {
        stopSession()
        try {
            val manager =
                getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = manager.getMediaProjection(resultCode, data) ?: return
            projection = proj
            // Android 14+ requires the callback before createVirtualDisplay.
            proj.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        mainHandler.post {
                            stopSession()
                            stopSelf()
                        }
                    }
                },
                mainHandler,
            )
            val (w, h, dpi) = displaySize()
            width = w
            height = h
            densityDpi = dpi
            readerThread = HandlerThread("memepocket-projection").apply { start() }
            readerHandler = Handler(readerThread!!.looper)
            val reader = newReader(w, h)
            imageReader = reader
            virtualDisplay = proj.createVirtualDisplay(
                "MemePocketCapture",
                w,
                h,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                readerHandler,
            )
        } catch (e: Exception) {
            stopSession()
        }
    }

    private fun newReader(w: Int, h: Int): ImageReader {
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        reader.setOnImageAvailableListener({ r ->
            val image = try {
                r.acquireLatestImage()
            } catch (e: Exception) {
                null
            } ?: return@setOnImageAvailableListener
            val success = pendingSuccess
            if (success == null) {
                // Idle: drain frames so the next trigger sees a fresh screen.
                image.close()
                return@setOnImageAvailableListener
            }
            val failure = pendingFailure
            pendingSuccess = null
            pendingFailure = null
            val bitmap = imageToBitmap(image)
            image.close()
            if (bitmap != null) {
                mainHandler.post { success(bitmap) }
            } else {
                mainHandler.post { failure?.invoke() }
            }
        }, readerHandler)
        return reader
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width
            val paddedWidth = width + rowPadding / pixelStride
            val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(buffer)
            if (paddedWidth == width) {
                padded
            } else {
                val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
                padded.recycle()
                cropped
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Grabs the next fresh frame. Handles rotation by resizing the virtual
     * display if the screen size changed since the session started.
     */
    fun captureFrame(onSuccess: (Bitmap) -> Unit, onFailure: () -> Unit) {
        if (!hasSession()) {
            onFailure()
            return
        }
        try {
            val (w, h, dpi) = displaySize()
            if (w != width || h != height) {
                width = w
                height = h
                densityDpi = dpi
                val oldReader = imageReader
                val reader = newReader(w, h)
                imageReader = reader
                virtualDisplay?.resize(w, h, dpi)
                virtualDisplay?.surface = reader.surface
                oldReader?.close()
            }
        } catch (e: Exception) {
            // Keep going with the existing size; a slightly stale frame size
            // is still better than no capture.
        }
        pendingSuccess = onSuccess
        pendingFailure = onFailure
        mainHandler.postDelayed({
            if (pendingSuccess === onSuccess) {
                pendingSuccess = null
                val failure = pendingFailure
                pendingFailure = null
                failure?.invoke()
            }
        }, 3000)
    }

    private fun stopSession() {
        pendingSuccess = null
        pendingFailure = null
        try {
            virtualDisplay?.release()
        } catch (e: Exception) {
            // Ignore.
        }
        virtualDisplay = null
        try {
            imageReader?.close()
        } catch (e: Exception) {
            // Ignore.
        }
        imageReader = null
        try {
            projection?.stop()
        } catch (e: Exception) {
            // Ignore.
        }
        projection = null
        readerThread?.quitSafely()
        readerThread = null
        readerHandler = null
    }

    companion object {
        const val ACTION_START = "app.memepocket.PROJECTION_START"
        const val ACTION_STOP = "app.memepocket.PROJECTION_STOP"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "data"
        private const val NOTIFICATION_ID = 1002

        @Volatile var instance: ProjectionService? = null
            private set

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ProjectionService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                // Permission activity is in the foreground, so this should
                // not happen; capture will simply ask again next time.
            }
        }

        fun stop(context: Context) {
            try {
                context.startService(
                    Intent(context, ProjectionService::class.java).setAction(ACTION_STOP),
                )
            } catch (e: Exception) {
                instance?.stopSelf()
            }
        }
    }
}
