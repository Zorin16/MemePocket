package app.memepocket.capture

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import app.memepocket.MainActivity
import app.memepocket.data.MemeItem
import app.memepocket.data.SettingsStore
import app.memepocket.data.VaultStore
import app.memepocket.data.decodeSampled
import app.memepocket.services.BubbleService
import app.memepocket.services.MemeAccessibilityService
import app.memepocket.services.ProjectionService

/** Frozen screen waiting for the selection UI. Kept in memory only. */
object CaptureSession {
    @Volatile var bitmap: Bitmap? = null
    @Volatile var sourceApp: String = "Screen"

    fun clear() {
        bitmap = null
        sourceApp = "Screen"
    }
}

/**
 * One entry point for every trigger (bubble, assistant, QS tile, volume
 * shortcut, test button). Capture engines, in order:
 *  1. AccessibilityService.takeScreenshot (API 30+, instant, no prompt)
 *  2. MediaProjection session held by [ProjectionService]
 *  3. Ask for MediaProjection consent, then capture
 * So capture keeps working even when an OEM battery manager kills the
 * accessibility service — the exact failure this app is designed around.
 */
object CaptureController {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var accessibilityService: MemeAccessibilityService? = null

    @Volatile private var capturing = false

    fun sourceLabel(context: Context): String {
        val pkg = SettingsStore.lastForegroundPackage(context) ?: return "Screen"
        return when (pkg) {
            "com.reddit.frontpage" -> "Reddit"
            "com.facebook.katana", "com.facebook.lite" -> "Facebook"
            "com.instagram.android" -> "Instagram"
            "com.twitter.android" -> "X"
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill" -> "TikTok"
            "com.google.android.youtube" -> "YouTube"
            "com.whatsapp", "com.whatsapp.w4b" -> "WhatsApp"
            context.packageName -> "MemePocket"
            else -> try {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) {
                "Screen"
            }
        }
    }

    fun startCapture(context: Context) {
        val appContext = context.applicationContext
        if (capturing) return
        capturing = true
        PreviewOverlay.dismiss(appContext)
        BubbleService.setBubbleVisible(false)
        // Give the bubble / assistant UI / QS shade a moment to disappear so
        // it is not baked into the screenshot.
        mainHandler.postDelayed({ doCapture(appContext) }, 320)
    }

    private fun doCapture(context: Context) {
        val service = accessibilityService
        if (service != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            service.captureScreenshot(
                onSuccess = { bitmap -> onBitmap(context, bitmap) },
                onFailure = { captureWithProjection(context) },
            )
        } else {
            captureWithProjection(context)
        }
    }

    /** Also called by the permission activity after consent is granted. */
    fun captureWithProjection(context: Context) {
        val appContext = context.applicationContext
        capturing = true
        val projection = ProjectionService.instance
        if (projection != null && projection.hasSession()) {
            projection.captureFrame(
                onSuccess = { bitmap -> onBitmap(appContext, bitmap) },
                onFailure = { fail(appContext, "Screen capture failed — try again") },
            )
        } else {
            // No session yet: ask for consent. The permission activity calls
            // back into captureWithProjection once the session is live.
            try {
                val intent = Intent(appContext, ProjectionPermissionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
            } catch (e: Exception) {
                fail(appContext, "Couldn't start screen capture")
            }
        }
    }

    fun onPermissionDenied(context: Context) {
        fail(context.applicationContext, "Screen capture permission denied")
    }

    private fun onBitmap(context: Context, bitmap: Bitmap) {
        mainHandler.post {
            capturing = false
            BubbleService.setBubbleVisible(true)
            CaptureSession.bitmap = bitmap
            CaptureSession.sourceApp = sourceLabel(context)
            try {
                val intent = Intent(context, SelectionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (e: Exception) {
                CaptureSession.clear()
                toast(context, "Couldn't open the crop screen")
            }
        }
    }

    private fun fail(context: Context, message: String) {
        mainHandler.post {
            capturing = false
            BubbleService.setBubbleVisible(true)
            toast(context, message)
        }
    }

    fun toast(context: Context, message: String) {
        mainHandler.post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Saves a crop to the vault and applies the user's rules: clipboard copy,
     * optional gallery copy, floating preview. Returns the saved item.
     */
    fun saveCrop(
        context: Context,
        crop: Bitmap,
        forceCopy: Boolean,
        showPreview: Boolean,
    ): MemeItem? {
        val settings = SettingsStore.load(context)
        val item = VaultStore.add(
            context = context,
            bitmap = crop,
            sourceApp = CaptureSession.sourceApp,
            png = settings.imageFormatPng,
        ) ?: run {
            toast(context, "Couldn't save the meme")
            return null
        }
        if (forceCopy || settings.autoCopy) {
            copyToClipboard(context, item)
        }
        if (settings.saveToGallery) {
            saveToGallery(context, crop, item)
        }
        if (showPreview && settings.floatingPreview) {
            PreviewOverlay.show(context, item, settings.previewSeconds)
        }
        return item
    }

    fun uriFor(context: Context, item: MemeItem): Uri =
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            VaultStore.fileFor(context, item),
        )

    fun copyToClipboard(context: Context, item: MemeItem): Boolean {
        return try {
            val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(
                ClipData.newUri(context.contentResolver, "MemePocket meme", uriFor(context, item)),
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    fun share(context: Context, items: List<MemeItem>) {
        if (items.isEmpty()) return
        try {
            val intent = if (items.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = items[0].mimeType
                    putExtra(Intent.EXTRA_STREAM, uriFor(context, items[0]))
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "image/*"
                    putParcelableArrayListExtra(
                        Intent.EXTRA_STREAM,
                        ArrayList(items.map { uriFor(context, it) }),
                    )
                }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val chooser = Intent.createChooser(intent, "Share meme")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (e: Exception) {
            toast(context, "No app available to share with")
        }
    }

    private fun saveToGallery(context: Context, bitmap: Bitmap, item: MemeItem) {
        try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, item.fileName)
                put(MediaStore.Images.Media.MIME_TYPE, item.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MemePocket")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return
            resolver.openOutputStream(uri)?.use { out ->
                if (item.isPng) {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        } catch (e: Exception) {
            toast(context, "Saved in MemePocket, but gallery copy failed")
        }
    }
}

/**
 * The floating card shown right after a clip: thumbnail + Share / Delete /
 * Open, auto-dismissing after the configured seconds. Built with plain views
 * because it lives in an overlay window, not an activity.
 */
object PreviewOverlay {
    private var view: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var dismissRunnable: Runnable? = null

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun show(context: Context, item: MemeItem, seconds: Int) {
        val appContext = context.applicationContext
        if (!Settings.canDrawOverlays(appContext)) return
        handler.post {
            removeNow(appContext)
            val density = appContext.resources.displayMetrics.density
            fun px(v: Int) = (v * density).toInt()

            val card = LinearLayout(appContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(10), px(10), px(10), px(10))
                background = GradientDrawable().apply {
                    setColor(0xFFFFF6E5.toInt())
                    cornerRadius = px(18).toFloat()
                    setStroke(px(2), 0xFF1A1A1A.toInt())
                }
            }
            val thumb = ImageView(appContext).apply {
                layoutParams = LinearLayout.LayoutParams(px(56), px(56))
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(decodeSampled(VaultStore.fileFor(appContext, item), 160))
            }
            card.addView(thumb)

            val texts = LinearLayout(appContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(10), 0, px(6), 0)
            }
            texts.addView(TextView(appContext).apply {
                text = "Meme clipped!"
                textSize = 15f
                setTextColor(0xFF1A1A1A.toInt())
            })
            texts.addView(TextView(appContext).apply {
                text = "Copied + saved • Not in gallery"
                textSize = 11f
                setTextColor(0xFF5A5348.toInt())
            })
            card.addView(texts)

            fun actionButton(label: String, bg: Int, onClick: () -> Unit): Button =
                Button(appContext).apply {
                    text = label
                    textSize = 12f
                    isAllCaps = false
                    setTextColor(0xFF1A1A1A.toInt())
                    background = GradientDrawable().apply {
                        setColor(bg)
                        cornerRadius = px(12).toFloat()
                        setStroke(px(2), 0xFF1A1A1A.toInt())
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        px(40),
                    ).apply { marginStart = px(6) }
                    setOnClickListener { onClick() }
                }

            card.addView(actionButton("Share", 0xFFFFD028.toInt()) {
                dismiss(appContext)
                CaptureController.share(appContext, listOf(item))
            })
            card.addView(actionButton("Delete", 0xFFFFE3E0.toInt()) {
                VaultStore.moveToTrash(appContext, listOf(item.id))
                dismiss(appContext)
                CaptureController.toast(appContext, "Moved to Trash")
            })
            card.addView(actionButton("Open", 0xFFB9F0E7.toInt()) {
                dismiss(appContext)
                val intent = Intent(appContext, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EXTRA_OPEN_MEME_ID, item.id)
                appContext.startActivity(intent)
            })

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = dp(appContext, 28)
            }
            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            try {
                wm.addView(card, params)
                view = card
                // Slide up + fade in, sticker-style.
                card.alpha = 0f
                card.translationY = dp(appContext, 70).toFloat()
                card.scaleX = 0.94f
                card.scaleY = 0.94f
                card.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(300)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
                val runnable = Runnable { dismiss(appContext) }
                dismissRunnable = runnable
                handler.postDelayed(runnable, seconds.coerceIn(2, 15) * 1000L)
            } catch (e: Exception) {
                view = null
            }
        }
    }

    /** Animated dismiss: slide down + fade, then remove the window. */
    fun dismiss(context: Context) {
        val appContext = context.applicationContext
        handler.post {
            dismissRunnable?.let { handler.removeCallbacks(it) }
            dismissRunnable = null
            val current = view ?: return@post
            view = null
            current.animate()
                .alpha(0f)
                .translationY(dp(appContext, 60).toFloat())
                .scaleX(0.95f)
                .scaleY(0.95f)
                .setDuration(220)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .withEndAction { removeView(appContext, current) }
                .start()
            // Safety net if the animation never runs (window detached).
            handler.postDelayed({ removeView(appContext, current) }, 400)
        }
    }

    private fun removeNow(context: Context) {
        dismissRunnable?.let { handler.removeCallbacks(it) }
        dismissRunnable = null
        val current = view ?: return
        view = null
        current.animate().cancel()
        removeView(context, current)
    }

    private fun removeView(context: Context, target: View) {
        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(target)
        } catch (e: Exception) {
            // Already gone (process / window manager race) — nothing to do.
        }
    }
}
