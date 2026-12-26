package com.v2ray.ang.handler

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import androidx.annotation.RawRes
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 8-bit interface sounds. They follow the media volume and can be switched off on the main screen. */
object SoundFx {

    enum class Sound(@RawRes val res: Int) {
        Tap(R.raw.sfx_tap),
        ToggleOn(R.raw.sfx_toggle_on),
        ToggleOff(R.raw.sfx_toggle_off),
        Select(R.raw.sfx_select),
        Swipe(R.raw.sfx_swipe),
        Scroll(R.raw.sfx_scroll),
        Open(R.raw.sfx_open),
        Close(R.raw.sfx_close),
        Connect(R.raw.sfx_connect),
        Disconnect(R.raw.sfx_disconnect),
        Test(R.raw.sfx_test),
        Success(R.raw.sfx_success),
        Error(R.raw.sfx_error),
        Delete(R.raw.sfx_delete),
        Talk(R.raw.sfx_talk),
    }

    /** Keeps them behind music and speech. */
    private const val VOLUME = 0.8f

    /** A tap that already made its own sound does not get the generic click as well. */
    private const val OWN_SOUND_MS = 120L

    private const val TALK_GAP_MS = 56L
    private val TALK_PITCHES = floatArrayOf(0.944f, 1f, 1.06f)

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** Whether one of the app's screens is in front; nothing sounds from the background. */
    var inFront = false

    private var pool: SoundPool? = null
    private val ids = HashMap<Sound, Int>()
    private var lastPlayedAt = 0L
    private var lastTalkAt = 0L

    /** Loads the samples. Call from the main thread before the first screen is shown. */
    fun prepare(context: Context) {
        _enabled.value = MmkvManager.decodeSettingsBool(AppConfig.PREF_SOUND_EFFECTS, true)
        if (pool != null) return
        pool = runCatching {
            SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
                .also { created ->
                    Sound.entries.forEach { ids[it] = created.load(context.applicationContext, it.res, 1) }
                }
        }.getOrNull()
    }

    fun setEnabled(on: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_SOUND_EFFECTS, on)
        _enabled.value = on
        if (on) play(Sound.ToggleOn)
    }

    fun play(sound: Sound) {
        lastPlayedAt = SystemClock.uptimeMillis()
        if (!_enabled.value || !inFront) return
        val id = ids[sound] ?: return
        // What sounds at every touch gets another pitch each time, or it wears out quickly.
        pool?.play(id, VOLUME, VOLUME, 1, 0, if (sound == Sound.Tap || sound == Sound.Scroll) TALK_PITCHES.random() else 1f)
    }

    /** One pip of the guide's voice, at a slightly different pitch each time. Too quick ones are left out. */
    fun talk() {
        val now = SystemClock.uptimeMillis()
        if (now - lastTalkAt < TALK_GAP_MS || !_enabled.value || !inFront) return
        lastTalkAt = now
        val id = ids[Sound.Talk] ?: return
        pool?.play(id, VOLUME, VOLUME, 0, 0, TALK_PITCHES.random())
    }

    /** Plays [sound] unless something else was heard within the last [quietMs]. */
    fun playAfterSilence(sound: Sound, quietMs: Long) {
        if (SystemClock.uptimeMillis() - lastPlayedAt > quietMs) play(sound)
    }

    /** The click of a control that has no sound of its own. */
    fun playTap() = playAfterSilence(Sound.Tap, OWN_SOUND_MS)
}
