package com.bodycam.mobile

import android.content.Context
import android.content.SharedPreferences

enum class GraphicsPreset(
    val label: String,
    val renderScale: Float,
    val texQuality: Int,
    val shadowQuality: Int,
    val postProcess: Boolean,
    val lodDistance: Float,
    val maxParticles: Int
) {
    LOW("LOW", 0.58f, 0, 0, false, 14f, 140),
    MEDIUM("MEDIUM", 0.74f, 1, 1, true, 20f, 260),
    HIGH("HIGH", 0.88f, 1, 2, true, 30f, 380),
    ULTRA("ULTRA", 1.00f, 2, 2, true, 48f, 480)
}

enum class HudButtonId(val label: String, val defaultNx: Float, val defaultNy: Float, val isLarge: Boolean = false) {
    FIRE("FIRE", 0.89f, 0.72f, isLarge = true),
    ADS("ADS", 0.77f, 0.56f),
    RLD("RLD", 0.77f, 0.78f),
    CHK("MAG", 0.89f, 0.44f),
    CRCH("CRCH", 0.67f, 0.80f),
    LITE("LITE", 0.79f, 0.36f),
    USE("USE", 0.67f, 0.60f)
}

class GameSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("bodycam_v3_prefs", Context.MODE_PRIVATE)

    // Graphics & Performance
    @Volatile var graphicsPreset: GraphicsPreset = GraphicsPreset.HIGH
    @Volatile var textureQuality: Int = 1        // 0=128, 1=256, 2=512
    @Volatile var shadowQuality: Int = 2         // 0=Off, 1=Simple, 2=Full
    @Volatile var postProcessEnabled: Boolean = true
    @Volatile var fpsLimit: Int = 60             // 30, 60, 90, 120

    // Controls
    @Volatile var touchSensitivity: Float = 1.0f
    @Volatile var gyroEnabled: Boolean = false
    @Volatile var gyroSensitivity: Float = 1.0f
    @Volatile var buttonScale: Float = 1.0f
    @Volatile var buttonOpacity: Float = 0.72f

    // Camera & Effects
    @Volatile var cameraShakeIntensity: Float = 1.0f
    @Volatile var damageFxIntensity: Float = 1.0f

    // Audio
    @Volatile var masterVolume: Float = 0.85f
    @Volatile var sfxVolume: Float = 0.90f
    @Volatile var ambienceVolume: Float = 0.65f

    // Map Progression
    @Volatile var unlockedMapIndex: Int = 0
    @Volatile var completedMapsMask: Int = 0
    @Volatile var totalKills: Int = 0

    // Normalized button positions (0..1)
    private val btnNx = FloatArray(HudButtonId.values().size)
    private val btnNy = FloatArray(HudButtonId.values().size)

    // Signals renderer to rebuild textures/FBO when graphics change
    @Volatile var graphicsDirty: Boolean = false
    @Volatile var texturesDirty: Boolean = false

    init {
        load()
    }

    fun getButtonNx(id: HudButtonId): Float = btnNx[id.ordinal]
    fun getButtonNy(id: HudButtonId): Float = btnNy[id.ordinal]

    fun setButtonPos(id: HudButtonId, nx: Float, ny: Float) {
        btnNx[id.ordinal] = nx.coerceIn(0.08f, 0.94f)
        btnNy[id.ordinal] = ny.coerceIn(0.14f, 0.90f)
    }

    fun resetButtonLayout() {
        for (b in HudButtonId.values()) {
            btnNx[b.ordinal] = b.defaultNx
            btnNy[b.ordinal] = b.defaultNy
        }
        buttonScale = 1.0f
        buttonOpacity = 0.72f
        save()
    }

    fun applyPreset(preset: GraphicsPreset) {
        val oldTex = textureQuality
        graphicsPreset = preset
        textureQuality = preset.texQuality
        shadowQuality = preset.shadowQuality
        postProcessEnabled = preset.postProcess
        graphicsDirty = true
        if (oldTex != textureQuality) texturesDirty = true
        save()
    }

    fun getTextureResolution(): Int = when (textureQuality) {
        0 -> 128
        1 -> 256
        else -> 512
    }

    fun isMapUnlocked(mapId: MapId): Boolean = mapId.ordinal <= unlockedMapIndex

    fun isMapCompleted(mapId: MapId): Boolean = (completedMapsMask and (1 shl mapId.ordinal)) != 0

    fun markMapCompleted(mapId: MapId, killsEarned: Int): Boolean {
        val oldUnlocked = unlockedMapIndex
        completedMapsMask = completedMapsMask or (1 shl mapId.ordinal)
        totalKills += killsEarned
        val nextIdx = (mapId.ordinal + 1).coerceAtMost(MapId.values().size - 1)
        if (nextIdx > unlockedMapIndex) {
            unlockedMapIndex = nextIdx
        }
        save()
        return unlockedMapIndex > oldUnlocked
    }

    fun completedCount(): Int {
        var c = 0
        for (m in MapId.values()) {
            if (isMapCompleted(m)) c++
        }
        return c
    }

    fun load() {
        val presetOrd = prefs.getInt("preset", GraphicsPreset.HIGH.ordinal)
            .coerceIn(0, GraphicsPreset.values().size - 1)
        graphicsPreset = GraphicsPreset.values()[presetOrd]
        textureQuality = prefs.getInt("tex_q", graphicsPreset.texQuality).coerceIn(0, 2)
        shadowQuality = prefs.getInt("shd_q", graphicsPreset.shadowQuality).coerceIn(0, 2)
        postProcessEnabled = prefs.getBoolean("pp_on", graphicsPreset.postProcess)
        fpsLimit = prefs.getInt("fps_cap", 60).let { if (it in listOf(30, 60, 90, 120)) it else 60 }

        touchSensitivity = prefs.getFloat("touch_sens", 1.0f).coerceIn(0.3f, 2.5f)
        gyroEnabled = prefs.getBoolean("gyro_on", false)
        gyroSensitivity = prefs.getFloat("gyro_sens", 1.0f).coerceIn(0.3f, 2.5f)
        buttonScale = prefs.getFloat("btn_scale", 1.0f).coerceIn(0.7f, 1.4f)
        buttonOpacity = prefs.getFloat("btn_alpha", 0.72f).coerceIn(0.25f, 1.0f)

        cameraShakeIntensity = prefs.getFloat("cam_shake", 1.0f).coerceIn(0.0f, 1.5f)
        damageFxIntensity = prefs.getFloat("dmg_fx", 1.0f).coerceIn(0.0f, 1.5f)

        masterVolume = prefs.getFloat("vol_master", 0.85f).coerceIn(0f, 1f)
        sfxVolume = prefs.getFloat("vol_sfx", 0.90f).coerceIn(0f, 1f)
        ambienceVolume = prefs.getFloat("vol_amb", 0.65f).coerceIn(0f, 1f)

        unlockedMapIndex = prefs.getInt("unlocked_map", 0).coerceIn(0, MapId.values().size - 1)
        completedMapsMask = prefs.getInt("completed_mask", 0)
        totalKills = prefs.getInt("total_kills", 0)

        for (b in HudButtonId.values()) {
            btnNx[b.ordinal] = prefs.getFloat("btn_x_${b.name}", b.defaultNx).coerceIn(0.08f, 0.94f)
            btnNy[b.ordinal] = prefs.getFloat("btn_y_${b.name}", b.defaultNy).coerceIn(0.14f, 0.90f)
        }
    }

    fun save() {
        val e = prefs.edit()
        e.putInt("preset", graphicsPreset.ordinal)
        e.putInt("tex_q", textureQuality)
        e.putInt("shd_q", shadowQuality)
        e.putBoolean("pp_on", postProcessEnabled)
        e.putInt("fps_cap", fpsLimit)

        e.putFloat("touch_sens", touchSensitivity)
        e.putBoolean("gyro_on", gyroEnabled)
        e.putFloat("gyro_sens", gyroSensitivity)
        e.putFloat("btn_scale", buttonScale)
        e.putFloat("btn_alpha", buttonOpacity)

        e.putFloat("cam_shake", cameraShakeIntensity)
        e.putFloat("dmg_fx", damageFxIntensity)

        e.putFloat("vol_master", masterVolume)
        e.putFloat("vol_sfx", sfxVolume)
        e.putFloat("vol_amb", ambienceVolume)

        e.putInt("unlocked_map", unlockedMapIndex)
        e.putInt("completed_mask", completedMapsMask)
        e.putInt("total_kills", totalKills)

        for (b in HudButtonId.values()) {
            e.putFloat("btn_x_${b.name}", btnNx[b.ordinal])
            e.putFloat("btn_y_${b.name}", btnNy[b.ordinal])
        }
        e.apply()
    }
}
