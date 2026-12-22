package com.novafx.player.data

import android.content.Context
import com.novafx.player.model.AspectMode
import com.novafx.player.model.ScaleFactor
import com.novafx.player.model.UpscaleMode

class PlayerPrefs(context: Context) {
    private val sp = context.getSharedPreferences("novafx_prefs", Context.MODE_PRIVATE)

    var upscaleMode: UpscaleMode
        get() = UpscaleMode.fromId(sp.getInt("upscale_mode", UpscaleMode.FSR_1_0.id))
        set(value) = sp.edit().putInt("upscale_mode", value.id).apply()

    var scaleFactor: ScaleFactor
        get() = ScaleFactor.fromFactor(sp.getFloat("scale_factor", ScaleFactor.X1_0.factor))
        set(value) = sp.edit().putFloat("scale_factor", value.factor).apply()

    var sharpness: Float
        get() = sp.getFloat("sharpness", 0.65f).coerceIn(0f, 1f)
        set(value) = sp.edit().putFloat("sharpness", value.coerceIn(0f, 1f)).apply()

    var splitEnabled: Boolean
        get() = sp.getBoolean("split_enabled", false)
        set(value) = sp.edit().putBoolean("split_enabled", value).apply()

    var showStats: Boolean
        get() = sp.getBoolean("show_stats", true)
        set(value) = sp.edit().putBoolean("show_stats", value).apply()

    var aspectMode: AspectMode
        get() {
            val idx = sp.getInt("aspect_mode", 0)
            return AspectMode.entries.getOrElse(idx) { AspectMode.FIT }
        }
        set(value) = sp.edit().putInt("aspect_mode", value.ordinal).apply()

    var playbackSpeed: Float
        get() = sp.getFloat("playback_speed", 1.0f).coerceIn(0.5f, 2.0f)
        set(value) = sp.edit().putFloat("playback_speed", value.coerceIn(0.5f, 2.0f)).apply()

    fun getResumePosition(uriString: String): Long =
        sp.getLong("resume_${uriString.hashCode()}", 0L)

    fun saveResumePosition(uriString: String, positionMs: Long, durationMs: Long) {
        val key = "resume_${uriString.hashCode()}"
        if (durationMs > 0L && positionMs >= durationMs - 3000L) {
            sp.edit().remove(key).apply()
        } else if (positionMs > 2000L) {
            sp.edit().putLong(key, positionMs).apply()
        }
    }
}
