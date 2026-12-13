package com.bodycam.mobile

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout

class MainActivity : Activity(), SensorEventListener {

    private lateinit var settings: GameSettings
    private lateinit var glView: BodycamGLView
    private lateinit var hudView: HudOverlayView
    private lateinit var renderer: BodycamRenderer
    private lateinit var soundEngine: SoundEngine

    private var sensorManager: SensorManager? = null
    private var gyroSensor: Sensor? = null
    private var lastGyroTimestampNs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        settings = GameSettings(this)
        soundEngine = SoundEngine(settings)
        renderer = BodycamRenderer(applicationContext, settings, soundEngine)
        glView = BodycamGLView(this, renderer)
        hudView = HudOverlayView(this, settings, renderer)

        val root = FrameLayout(this)
        root.addView(
            glView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            hudView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)
        enableImmersiveFullscreen()

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    }

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!hudView.handleBackPress()) {
            super.onBackPressed()
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        soundEngine.start()
        glView.onResume()
        hudView.startHudUpdates()
        lastGyroTimestampNs = 0L
        gyroSensor?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
        hudView.stopHudUpdates()
        glView.onPause()
        soundEngine.stop()
        settings.save()
    }

    override fun onDestroy() {
        super.onDestroy()
        soundEngine.release()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_GYROSCOPE) return
        if (!settings.gyroEnabled || renderer.gameMode != GameModeState.PLAYING) {
            lastGyroTimestampNs = event.timestamp
            return
        }
        if (lastGyroTimestampNs != 0L) {
            val dt = (event.timestamp - lastGyroTimestampNs) * 1e-9f
            if (dt in 0.0001f..0.1f) {
                val sens = settings.gyroSensitivity
                val gx = event.values[0]
                val gy = event.values[1]
                renderer.addGyroInput(
                    yawDeltaRad = -gx * dt * 1.35f * sens,
                    pitchDeltaRad = gy * dt * 1.15f * sens
                )
            }
        }
        lastGyroTimestampNs = event.timestamp
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Suppress("DEPRECATION")
    private fun enableImmersiveFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }
}
