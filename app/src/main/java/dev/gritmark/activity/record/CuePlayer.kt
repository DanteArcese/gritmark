package dev.gritmark.activity.record

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Something to tell the runner: a step change, a split, the end of the workout. */
data class Cue(val speech: String, val alert: Boolean)

/**
 * Plays cues with the screen off: a beep and a buzz for alerts, then speech if enabled.
 * Speech is synthesized on the device; nothing leaves the phone.
 */
@Singleton
class CuePlayer @Inject constructor(@ApplicationContext private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = ArrayDeque<String>()

    fun play(cue: Cue, speak: Boolean) {
        if (cue.alert) { beep(); buzz() }
        if (speak && cue.speech.isNotBlank()) say(cue.speech)
    }

    private fun say(text: String) {
        val t = tts
        if (t == null) {
            pending += text
            tts = TextToSpeech(context) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    tts?.language = Locale.getDefault()
                    tts?.setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                    )
                    while (pending.isNotEmpty()) tts?.speak(pending.removeFirst(), TextToSpeech.QUEUE_ADD, null, "cue")
                } else pending.clear()
            }
            return
        }
        if (ready) t.speak(text, TextToSpeech.QUEUE_ADD, null, "cue") else pending += text
    }

    private fun beep() = runCatching {
        val g = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
        g.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ g.release() }, 600)
    }

    private fun buzz() = runCatching {
        val v = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1))
    }

    fun shutdown() { tts?.shutdown(); tts = null; ready = false; pending.clear() }
}
