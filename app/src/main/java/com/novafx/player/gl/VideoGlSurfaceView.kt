package com.novafx.player.gl

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet

class VideoGlSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
    }

    fun attachRenderer(renderer: VideoGlRenderer) {
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }
}
