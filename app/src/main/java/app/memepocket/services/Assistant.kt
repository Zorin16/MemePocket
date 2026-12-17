package app.memepocket.services

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import app.memepocket.capture.CaptureController

/**
 * Default-assistant trigger. When MemePocket holds the assistant role, the
 * long-press-home / assistant gesture wakes this service even if the app
 * process was killed and accessibility is off — the most restart-proof
 * trigger Android offers a normal app. The trade-off (it replaces Google
 * Assistant) is explained in the app before the user enables it.
 */
class MemeVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        // Nothing to prepare; capture starts from the session.
    }
}

class MemeVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        MemeVoiceInteractionSession(this)
}

class MemeVoiceInteractionSession(
    service: VoiceInteractionSessionService,
) : VoiceInteractionSession(service) {

    private val appContext = service.applicationContext

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        // Close the (empty) assistant UI first so the app underneath is what
        // gets captured, then trigger the normal capture flow.
        finish()
        Handler(Looper.getMainLooper()).postDelayed(
            { CaptureController.startCapture(appContext) },
            350,
        )
    }
}

/**
 * The assistant role requires a recognition service to exist. MemePocket
 * does no speech recognition, so it says so honestly instead of pretending.
 */
class MemeRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: android.content.Intent?, listener: Callback?) {
        try {
            listener?.error(SpeechRecognizer.ERROR_CLIENT)
        } catch (e: Exception) {
            // Caller already gone.
        }
    }

    override fun onCancel(listener: Callback?) {
        // Nothing running.
    }

    override fun onStopListening(listener: Callback?) {
        // Nothing running.
    }
}
