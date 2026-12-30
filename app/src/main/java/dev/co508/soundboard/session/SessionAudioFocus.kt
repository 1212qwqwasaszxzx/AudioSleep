package dev.co508.soundboard.session

import android.content.Context
import android.media.AudioManager
import dev.co508.soundboard.audio.AudioFocusHolder

/** One system focus request shared by the main transport and isolated auditions. Main-thread only. */
class SessionAudioFocus(
    context: Context,
) {
    private var owner: Any? = null
    private var callback: ((Int) -> Unit)? = null
    private val focus =
        AudioFocusHolder(context.getSystemService(Context.AUDIO_SERVICE) as AudioManager) { callback?.invoke(it) }

    fun request(
        candidate: Any,
        onChange: (Int) -> Unit,
    ): Boolean {
        if (owner !== candidate) focus.abandon()
        owner = candidate
        callback = onChange
        return focus.request()
    }

    fun abandon(candidate: Any) {
        if (owner !== candidate) return
        focus.abandon()
        owner = null
        callback = null
    }
}
