package com.stupidtree.hitax.feedback

import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.stupidtree.hita.api.FeedbackEvent
import com.stupidtree.hita.api.FeedbackService
import com.stupidtree.hita.api.FeedbackSettings
import com.stupidtree.hita.api.HapticType

/**
 * 宿主统一反馈实现。
 *
 * 前置条件：调用方只传 API 枚举，不传音量/设备句柄。后置条件：静音时 [play] 不发声，
 * 关闭触感时 [haptic] 不振动。不变式：调用方不能绕过 [FeedbackSettings]。
 * 违约处理：设备无振动器或音频初始化失败时静默忽略，不影响业务。
 */
class FeedbackServiceImpl(context: Context) : FeedbackService {
    private val app = context.applicationContext
    private val store = FeedbackSettingsStore(app.getSharedPreferences("feedback", Context.MODE_PRIVATE))
    private val live = MutableLiveData(store.read())
    private var tone: ToneGenerator? = null

    @Synchronized
    override fun play(event: FeedbackEvent) {
        val settings = store.read()
        if (!settings.soundEnabled || settings.volume <= 0f) return
        runCatching {
            val audio = app.getSystemService(AudioManager::class.java) ?: return
            val interruptionFilter = app.getSystemService(NotificationManager::class.java)
                ?.currentInterruptionFilter
            if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL ||
                audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 ||
                (interruptionFilter != null &&
                    interruptionFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN &&
                    interruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL)
            ) return
            val generator = tone
                ?: ToneGenerator(AudioManager.STREAM_MUSIC, (settings.volume * 100).toInt()).also {
                    tone = it
                }
            val (toneType, durationMs) = when (event) {
                FeedbackEvent.TAB -> ToneGenerator.TONE_PROP_BEEP to 55
                FeedbackEvent.CLICK -> ToneGenerator.TONE_PROP_BEEP to 45
                FeedbackEvent.SUCCESS -> ToneGenerator.TONE_PROP_ACK to 90
                FeedbackEvent.ERROR -> ToneGenerator.TONE_SUP_ERROR to 110
                FeedbackEvent.NOTICE -> ToneGenerator.TONE_PROP_PROMPT to 80
            }
            generator.startTone(toneType, durationMs)
        }
    }

    override fun haptic(type: HapticType) {
        if (!store.read().hapticEnabled ||
            Settings.System.getInt(app.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0
        ) return
        val vibrator = vibrator() ?: return
        if (!vibrator.hasVibrator()) return
        val (durationMs, amplitude) = when (type) {
            HapticType.LIGHT -> 20L to 70
            HapticType.MEDIUM -> 35L to 120
            HapticType.HEAVY -> 55L to 180
            HapticType.SUCCESS -> 40L to 110
            HapticType.WARNING -> 60L to 160
            HapticType.ERROR -> 80L to 220
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        }
    }

    override fun settings(): FeedbackSettings = store.read()

    override fun observeSettings(): LiveData<FeedbackSettings> = live

    @Synchronized
    override fun updateSettings(settings: FeedbackSettings) {
        val previous = store.read()
        val normalized = store.write(settings)
        if (previous.volume != normalized.volume || !normalized.soundEnabled) {
            tone?.release()
            tone = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            live.value = normalized
        } else {
            live.postValue(normalized)
        }
    }

    private fun vibrator(): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            app.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

}

internal class FeedbackSettingsStore(private val prefs: SharedPreferences) {
    fun read(): FeedbackSettings = FeedbackSettings(
        soundEnabled = prefs.getBoolean(KEY_SOUND, false),
        hapticEnabled = prefs.getBoolean(KEY_HAPTIC, false),
        volume = normalizeVolume(prefs.getFloat(KEY_VOLUME, 1f)),
    )

    fun write(settings: FeedbackSettings): FeedbackSettings {
        val normalized = settings.copy(volume = normalizeVolume(settings.volume))
        prefs.edit()
            .putBoolean(KEY_SOUND, normalized.soundEnabled)
            .putBoolean(KEY_HAPTIC, normalized.hapticEnabled)
            .putFloat(KEY_VOLUME, normalized.volume)
            .apply()
        return normalized
    }

    private fun normalizeVolume(volume: Float): Float =
        if (volume.isNaN()) 1f else volume.coerceIn(0f, 1f)

    private companion object {
        const val KEY_SOUND = "sound_enabled"
        const val KEY_HAPTIC = "haptic_enabled"
        const val KEY_VOLUME = "volume"
    }
}
