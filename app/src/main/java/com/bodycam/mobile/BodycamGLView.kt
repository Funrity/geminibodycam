package com.bodycam.mobile

import android.content.Context
import android.opengl.GLSurfaceView

class BodycamGLView(
    context: Context,
    renderer: BodycamRenderer
) : GLSurfaceView(context) {

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 24, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }
}
