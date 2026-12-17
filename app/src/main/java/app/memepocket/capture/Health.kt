package app.memepocket.capture

import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import app.memepocket.data.SettingsStore
import app.memepocket.services.BubbleService
import app.memepocket.services.MemeAccessibilityService

/**
 * Live capture-health checks. The design rule: never fail silently. If an
 * OEM battery manager kills something, the pill on the home screen and the
 * health list say exactly what is off and open the exact settings page.
 */
object Health {

    data class Status(
        val accessibilityEnabled: Boolean,
        val accessibilityAlive: Boolean,
        val heartbeatAgeMs: Long,
        val overlayGranted: Boolean,
        val batteryUnrestricted: Boolean,
        val notificationsEnabled: Boolean,
        val assistantHeld: Boolean,
        val bubbleRunning: Boolean,
        val bubbleEnabled: Boolean,
        val bubbleError: String?,
    ) {
        /** At least one trigger path can capture right now. */
        val captureReady: Boolean
            get() = bubbleRunning || assistantHeld || accessibilityAlive
    }

    fun status(context: Context): Status {
        val heartbeat = SettingsStore.heartbeat(context)
        val age = if (heartbeat == 0L) Long.MAX_VALUE
        else System.currentTimeMillis() - heartbeat
        return Status(
            accessibilityEnabled = isAccessibilityEnabled(context),
            accessibilityAlive = CaptureController.accessibilityService != null,
            heartbeatAgeMs = age,
            overlayGranted = Settings.canDrawOverlays(context),
            batteryUnrestricted = isBatteryUnrestricted(context),
            notificationsEnabled = areNotificationsEnabled(context),
            assistantHeld = isAssistantHeld(context),
            // "Running" means the bubble window is really on screen, not
            // just that the service object exists.
            bubbleRunning = BubbleService.isRunning && BubbleService.isBubbleShown,
            bubbleEnabled = SettingsStore.load(context).bubbleEnabled,
            bubbleError = BubbleService.lastError,
        )
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, MemeAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == expected
        }
    }

    fun isBatteryUnrestricted(context: Context): Boolean {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return power.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun areNotificationsEnabled(context: Context): Boolean {
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return manager.areNotificationsEnabled()
    }

    fun isAssistantHeld(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(Context.ROLE_SERVICE) as RoleManager
            roles.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                roles.isRoleHeld(RoleManager.ROLE_ASSISTANT)
        } else {
            val assistant = Settings.Secure.getString(context.contentResolver, "assistant")
            assistant != null && assistant.contains(context.packageName)
        }
    }

    /** Intent that asks Android to make MemePocket the default assistant. */
    fun assistantRequestIntent(context: Context): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(Context.ROLE_SERVICE) as RoleManager
            if (roles.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                !roles.isRoleHeld(RoleManager.ROLE_ASSISTANT)
            ) {
                roles.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
            } else {
                null
            }
        } else {
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
        }
    }

    // --- Deep links to the exact system pages ---

    fun openAccessibilitySettings(context: Context) {
        start(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openOverlaySettings(context: Context) {
        start(
            context,
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ),
        )
    }

    fun openBatterySettings(context: Context) {
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        )
        if (!start(context, direct)) {
            start(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    fun openNotificationSettings(context: Context) {
        start(
            context,
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }

    fun openAppDetails(context: Context) {
        start(
            context,
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ),
        )
    }

    private fun start(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Opens vivo's Smart Button settings if we can find them. FuntouchOS
     * has moved this screen around between versions and does not document
     * the component, so try the known candidates (only ones that actually
     * resolve on this phone) and fall back to the main Settings app.
     * Returns true if a Smart Button screen was opened directly.
     */
    fun openSmartButtonSettings(context: Context): Boolean {
        val candidates = listOf(
            ComponentName(
                "com.android.settings",
                "com.android.settings.Settings\$SmartButtonSettingsActivity",
            ),
            ComponentName(
                "com.vivo.settings",
                "com.vivo.settings.SmartButtonSettingsActivity",
            ),
            ComponentName(
                "com.android.settings",
                "com.vivo.settings.smartbutton.SmartButtonSettingsActivity",
            ),
            ComponentName(
                "com.vivo.aiengine",
                "com.vivo.aiengine.smartbutton.SmartButtonSettingsActivity",
            ),
            ComponentName(
                "com.android.settings",
                "com.android.settings.Settings\$AiButtonSettingsActivity",
            ),
        )
        for (component in candidates) {
            val intent = Intent().setComponent(component)
            val resolves = try {
                context.packageManager.resolveActivity(intent, 0) != null
            } catch (e: Exception) {
                false
            }
            if (resolves && start(context, intent)) return true
        }
        // Couldn't find the exact screen — open Settings and let the guide
        // text walk the user the rest of the way.
        start(context, Intent(Settings.ACTION_SETTINGS))
        return false
    }

    /**
     * "Fix now": opens the first thing that is actually broken for the
     * triggers the user selected. Returns a short explanation, or null when
     * everything relevant already works.
     */
    fun fixFirstProblem(context: Context): String? {
        val settings = SettingsStore.load(context)
        val status = status(context)
        val volumeShortcutOn = settings.doubleVolumeDown || settings.volumeCombo
        return when {
            volumeShortcutOn && !status.accessibilityAlive -> {
                openAccessibilitySettings(context)
                "Turn on “MemePocket capture” in Accessibility — your volume shortcut needs it."
            }
            settings.bubbleEnabled && !status.overlayGranted -> {
                openOverlaySettings(context)
                "Allow “Display over other apps” so the bubble can appear."
            }
            settings.bubbleEnabled && !status.bubbleRunning -> {
                BubbleService.start(context)
                "Bubble was on but not running — starting it now. " +
                    (status.bubbleError ?: "Give it a second, then check the screen edge.")
            }
            !status.batteryUnrestricted -> {
                openBatterySettings(context)
                "Set battery to Unrestricted so the phone does not kill capture in the background."
            }
            !status.notificationsEnabled -> {
                openNotificationSettings(context)
                "Allow notifications so MemePocket can warn you if capture stops."
            }
            !status.captureReady -> {
                openAccessibilitySettings(context)
                "No trigger is live yet. Turn on Accessibility, the bubble, or the assistant shortcut."
            }
            else -> null
        }
    }
}
