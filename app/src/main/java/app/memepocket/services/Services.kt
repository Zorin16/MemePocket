package app.memepocket.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.memepocket.MainActivity
import app.memepocket.R
import app.memepocket.capture.CaptureActivity
import app.memepocket.capture.CaptureController
import app.memepocket.data.SettingsStore
import app.memepocket.data.VaultStore
import kotlin.math.abs

/**
 * Floating bubble trigger. A foreground service keeps it alive (and visible,
 * so the user can see capture is ready); the persistent notification carries
 * Capture / Open / Stop actions. Tap the bubble to clip, long-press to open
 * MemePocket, drag to move it (it snaps to the nearest edge).
 */
class BubbleService : Service() {

    private var bubbleView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        isRunning = true
        startAsForeground()
        showBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_HIDE -> bubbleView?.visibility = View.INVISIBLE
            ACTION_SHOW -> bubbleView?.visibility = View.VISIBLE
            else -> {
                startAsForeground()
                if (bubbleView == null) showBubble()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        removeBubble()
        if (instance === this) instance = null
        isRunning = false
        super.onDestroy()
    }

    private fun startAsForeground() {
        ensureChannel(this)
        val notification = buildNotification(this)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, 0)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            // If the system refuses the FGS (rare OEM rules), still try to
            // show the bubble; the health screen will report the state.
        }
    }

    private fun showBubble() {
        if (!Settings.canDrawOverlays(this)) return
        if (bubbleView != null) return
        val density = resources.displayMetrics.density
        fun px(v: Int) = (v * density).toInt()

        val bubble = TextView(this).apply {
            text = "✂"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(0xFF1A1A1A.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFFFD028.toInt())
                setStroke(px(2), 0xFF1A1A1A.toInt())
            }
            contentDescription = "Clip meme"
        }
        val layoutParams = WindowManager.LayoutParams(
            px(56),
            px(56),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - px(64)
            y = px(220)
        }
        params = layoutParams

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var longPressed = false
        val longPressRunnable = Runnable {
            if (!moved) {
                longPressed = true
                val intent = Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }
        }

        bubble.setOnTouchListener { view, event ->
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = layoutParams.x
                    startY = layoutParams.y
                    moved = false
                    longPressed = false
                    handler.postDelayed(longPressRunnable, 520)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > px(10) || abs(dy) > px(10)) {
                        moved = true
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (moved) {
                        layoutParams.x = startX + dx.toInt()
                        layoutParams.y = startY + dy.toInt()
                        try {
                            wm.updateViewLayout(view, layoutParams)
                        } catch (e: Exception) {
                            // Window went away mid-drag; ignore.
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    if (!moved && !longPressed && event.actionMasked == MotionEvent.ACTION_UP) {
                        CaptureController.startCapture(this)
                    } else if (moved) {
                        // Snap to the nearest screen edge.
                        val screenW = resources.displayMetrics.widthPixels
                        layoutParams.x =
                            if (layoutParams.x + px(28) < screenW / 2) px(6) else screenW - px(62)
                        layoutParams.y = layoutParams.y.coerceIn(px(40), resources.displayMetrics.heightPixels - px(120))
                        try {
                            wm.updateViewLayout(view, layoutParams)
                        } catch (e: Exception) {
                            // Ignore.
                        }
                    }
                    true
                }
                else -> false
            }
        }

        try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.addView(bubble, layoutParams)
            bubbleView = bubble
        } catch (e: Exception) {
            bubbleView = null
        }
    }

    private fun removeBubble() {
        val view = bubbleView ?: return
        bubbleView = null
        try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(view)
        } catch (e: Exception) {
            // Already removed.
        }
    }

    companion object {
        const val ACTION_START = "app.memepocket.BUBBLE_START"
        const val ACTION_STOP = "app.memepocket.BUBBLE_STOP"
        const val ACTION_HIDE = "app.memepocket.BUBBLE_HIDE"
        const val ACTION_SHOW = "app.memepocket.BUBBLE_SHOW"
        private const val CHANNEL_ID = "memepocket_capture"
        private const val NOTIFICATION_ID = 1001

        @Volatile var instance: BubbleService? = null
            private set

        @Volatile var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, BubbleService::class.java).setAction(ACTION_START)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                // Background-start restrictions; health screen explains.
            }
        }

        fun stop(context: Context) {
            try {
                context.startService(
                    Intent(context, BubbleService::class.java).setAction(ACTION_STOP),
                )
            } catch (e: Exception) {
                instance?.stopSelf()
            }
        }

        fun setBubbleVisible(visible: Boolean) {
            val service = instance ?: return
            service.handler.post {
                service.bubbleView?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            }
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Meme capture",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "Keeps the MemePocket capture bubble ready"
                        setShowBadge(false)
                    },
                )
            }
        }

        fun buildNotification(context: Context): Notification {
            val captureIntent = PendingIntent.getActivity(
                context,
                1,
                Intent(context, CaptureActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val openIntent = PendingIntent.getActivity(
                context,
                2,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val stopIntent = PendingIntent.getService(
                context,
                3,
                Intent(context, BubbleService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tile)
                .setContentTitle("MemePocket is ready")
                .setContentText("Tap the bubble or Capture to clip a meme")
                .setOngoing(true)
                .setContentIntent(openIntent)
                .addAction(0, "Capture", captureIntent)
                .addAction(0, "Open", openIntent)
                .addAction(0, "Stop bubble", stopIntent)
                .build()
        }
    }
}

/** Quick Settings tile trigger — works with accessibility completely off. */
class CaptureTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let { tile ->
            tile.state = Tile.STATE_ACTIVE
            tile.label = "Clip meme"
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, CaptureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                10,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/**
 * After a reboot: purge expired trash and restart the bubble if the user had
 * it on. The assistant role and QS tile survive reboots on their own; the
 * accessibility service is the system's to restart, and the health screen /
 * watchdog notification covers the cases where an OEM turns it off.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val settings = SettingsStore.load(context)
        try {
            VaultStore.purgeExpiredTrash(context, settings.trashAutoClearDays)
        } catch (e: Exception) {
            // Never crash on boot.
        }
        if (settings.bubbleEnabled) {
            BubbleService.start(context)
        }
    }
}
