package com.bodycam.mobile

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class UiOverlayScreen {
    NONE,
    MAP_SELECT,
    SETTINGS,
    CONTROL_EDITOR,
    INFO
}

private enum class SettingsTab(val label: String) {
    GRAPHICS("GRAPHICS"),
    CONTROLS("CONTROLS"),
    AUDIO("AUDIO")
}

private data class ClickRegion(
    val rect: RectF,
    val onClick: () -> Unit
)

class HudOverlayView(
    context: Context,
    private val settings: GameSettings,
    private val renderer: BodycamRenderer
) : View(context) {

    private val density = resources.displayMetrics.density
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US)

    private var activeScreen: UiOverlayScreen = UiOverlayScreen.NONE
    private var settingsTab: SettingsTab = SettingsTab.GRAPHICS
    private var mapPage: Int = 0
    private var draggingButton: HudButtonId? = null

    private val clickRegions = ArrayList<ClickRegion>(32)

    // Paints
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(242, 236, 240, 244)
        typeface = Typeface.MONOSPACE
        textSize = 24f * density
        textAlign = Paint.Align.LEFT
    }
    private val titleCenterPaint = Paint(titlePaint).apply { textAlign = Paint.Align.CENTER }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(232, 234, 238, 242)
        typeface = Typeface.MONOSPACE
        textSize = 12f * density
        setShadowLayer(2.5f, 1f, 1f, Color.argb(200, 0, 0, 0))
    }

    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(185, 192, 200, 208)
        typeface = Typeface.MONOSPACE
        textSize = 10f * density
        setShadowLayer(2f, 1f, 1f, Color.argb(180, 0, 0, 0))
    }

    private val centerLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 235, 240, 245)
        typeface = Typeface.MONOSPACE
        textSize = 11.5f * density
        textAlign = Paint.Align.CENTER
    }

    private val dimLabelPaint = Paint(centerLabelPaint).apply {
        color = Color.argb(120, 160, 168, 176)
    }

    private val recDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(245, 224, 34, 34)
        style = Paint.Style.FILL
    }

    private val darkScrimPaint = Paint().apply {
        color = Color.argb(165, 6, 8, 11)
        style = Paint.Style.FILL
    }

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 11, 14, 19)
        style = Paint.Style.FILL
    }

    private val hudPanelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 8, 10, 14)
        style = Paint.Style.FILL
    }

    private val btnFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(110, 20, 25, 32)
        style = Paint.Style.FILL
    }

    private val btnActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 58, 72, 88)
        style = Paint.Style.FILL
    }

    private val btnStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 195, 205, 215)
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
    }

    private val accentStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 218, 52, 46)
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }

    private val hitMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 240, 240, 240)
        strokeWidth = 2.2f * density
    }

    // Gameplay multitouch pointers
    private var movePointerId = -1
    private var moveCenterX = 0f
    private var moveCenterY = 0f
    private var moveKnobX = 0f
    private var moveKnobY = 0f

    private var lookPointerId = -1
    private var lastLookX = 0f
    private var lastLookY = 0f

    // FIRE button supports simultaneous camera aim while holding fire!
    private var firePointerId = -1
    private var lastFireX = 0f
    private var lastFireY = 0f

    private val pauseBtnRect = RectF()
    private val scratchRect = RectF()

    private val hudTicker = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 33L)
        }
    }

    fun startHudUpdates() {
        removeCallbacks(hudTicker)
        post(hudTicker)
    }

    fun stopHudUpdates() {
        removeCallbacks(hudTicker)
    }

    fun handleBackPress(): Boolean {
        if (activeScreen != UiOverlayScreen.NONE) {
            if (activeScreen == UiOverlayScreen.CONTROL_EDITOR) settings.save()
            activeScreen = UiOverlayScreen.NONE
            return true
        }
        return when (renderer.hudState.mode) {
            GameModeState.PLAYING -> {
                renderer.requestPause(true)
                true
            }
            GameModeState.PAUSED -> {
                renderer.requestPause(false)
                true
            }
            GameModeState.SPECTATING -> {
                renderer.requestEndSpectator()
                true
            }
            else -> false
        }
    }

    private fun buttonCenterX(id: HudButtonId): Float = width * settings.getButtonNx(id)
    private fun buttonCenterY(id: HudButtonId): Float = height * settings.getButtonNy(id)
    private fun buttonRadius(id: HudButtonId): Float {
        val base = if (id.isLarge) 38f else 23f
        return base * density * settings.buttonScale
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        pauseBtnRect.set(14f * density, 14f * density, 48f * density, 48f * density)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        clickRegions.clear()

        val st = renderer.hudState
        val w = width.toFloat()
        val h = height.toFloat()

        // 1. Sub-screens (Map Select, Settings, Control Editor, Info) take priority
        when (activeScreen) {
            UiOverlayScreen.MAP_SELECT -> {
                drawMapSelectScreen(canvas, w, h)
                return
            }
            UiOverlayScreen.SETTINGS -> {
                drawSettingsScreen(canvas, w, h)
                return
            }
            UiOverlayScreen.CONTROL_EDITOR -> {
                drawControlEditorScreen(canvas, w, h)
                return
            }
            UiOverlayScreen.INFO -> {
                drawInfoScreen(canvas, w, h)
                return
            }
            UiOverlayScreen.NONE -> Unit
        }

        // 2. Mode-specific overlays
        when (st.mode) {
            GameModeState.MAIN_MENU -> drawMainMenu(canvas, w, h, st)
            GameModeState.PLAYING -> drawBodycamPlayingHud(canvas, w, h, st)
            GameModeState.PAUSED -> drawPauseMenu(canvas, w, h, st)
            GameModeState.DYING_FALL -> drawAxonWatermark(canvas, w, st, degraded = true)
            GameModeState.SPECTATING -> drawSpectatorHud(canvas, w, h, st)
            GameModeState.ROUND_DEBRIEF -> drawDebriefScreen(canvas, w, h, st)
        }
    }

    // ==========================================================================
    // MINIMALIST BODYCAM WATERMARK & PLAYING HUD (NO HP BAR, NO AMMO COUNTER!)
    // ==========================================================================
    private fun drawAxonWatermark(canvas: Canvas, w: Float, st: HudState, degraded: Boolean = false) {
        val pad = 14f * density
        val axW = 246f * density
        val axH = 52f * density
        scratchRect.set(w - axW - pad, pad, w - pad, pad + axH)
        canvas.drawRoundRect(scratchRect, 4f * density, 4f * density, hudPanelPaint)

        val blinkOn = (System.currentTimeMillis() / 550L) % 2L == 0L
        if (blinkOn && !degraded) {
            canvas.drawCircle(scratchRect.left + 13f * density, scratchRect.top + 15f * density, 4.2f * density, recDotPaint)
        }
        val ts = dateFmt.format(Date())
        val recTag = if (degraded) "SIG LOSS" else "REC"
        canvas.drawText("$recTag  $ts", scratchRect.left + 25f * density, scratchRect.top + 19f * density, textPaint)
        canvas.drawText("AXON BODY 4 // X6039B41C", scratchRect.left + 10f * density, scratchRect.top + 34f * density, subTextPaint)
        canvas.drawText("${st.mapId.shortName} S${st.currentSector}/${st.totalSectors}  ${st.fps} FPS", scratchRect.left + 10f * density, scratchRect.top + 47f * density, subTextPaint)
    }

    private fun drawBodycamPlayingHud(canvas: Canvas, w: Float, h: Float, st: HudState) {
        // Authentic AXON BODY 4 watermark only — zero arcade HP/ammo counters!
        drawAxonWatermark(canvas, w, st)

        // Subtle Pause button top-left
        val alphaInt = (settings.buttonOpacity * 255f).roundToInt().coerceIn(50, 255)
        btnFillPaint.alpha = (alphaInt * 0.45f).toInt()
        btnStrokePaint.alpha = (alphaInt * 0.8f).toInt()
        centerLabelPaint.alpha = alphaInt

        canvas.drawRoundRect(pauseBtnRect, 5f * density, 5f * density, btnFillPaint)
        canvas.drawRoundRect(pauseBtnRect, 5f * density, 5f * density, btnStrokePaint)
        canvas.drawText("||", pauseBtnRect.centerX(), pauseBtnRect.centerY() + 4f * density, centerLabelPaint)

        // Brief tactical radio banner (sector cleared / weapon selected / resupply)
        if (st.radioBannerAlpha > 0.02f && st.radioBannerText.isNotEmpty()) {
            val ba = (st.radioBannerAlpha * 215f).toInt().coerceIn(0, 225)
            centerLabelPaint.alpha = ba
            canvas.drawText(st.radioBannerText, w * 0.5f, 34f * density, centerLabelPaint)
            centerLabelPaint.alpha = alphaInt
        }

        // Contextual door / ammo crate interaction prompt
        st.interactPrompt?.let { prompt ->
            val pw = 165f * density
            scratchRect.set(w * 0.5f - pw * 0.5f, h * 0.64f, w * 0.5f + pw * 0.5f, h * 0.64f + 28f * density)
            canvas.drawRoundRect(scratchRect, 4f * density, 4f * density, hudPanelPaint)
            canvas.drawText(prompt, scratchRect.centerX(), scratchRect.centerY() + 4f * density, centerLabelPaint)
        }

        // Tactile magazine check estimate (ONLY visible while inspecting the tilted PMAG!)
        if (st.magCheckAlpha > 0.02f && st.magCheckEstimate.isNotEmpty()) {
            val a = (st.magCheckAlpha * 210f).toInt().coerceIn(0, 220)
            centerLabelPaint.alpha = a
            canvas.drawText(st.magCheckEstimate, w * 0.5f, h * 0.74f, centerLabelPaint)
            centerLabelPaint.alpha = alphaInt
        }

        // Subtle hit confirmation marker
        if (st.hitMarkerAlpha > 0.02f) {
            val a = (st.hitMarkerAlpha * 225).toInt().coerceIn(0, 255)
            hitMarkerPaint.color = if (st.hitMarkerHeadshot) Color.argb(a, 232, 36, 36) else Color.argb(a, 238, 240, 244)
            val cx = w * 0.5f; val cy = h * 0.5f
            val d1 = 6f * density; val d2 = if (st.hitMarkerHeadshot) 15f * density else 12f * density
            canvas.drawLine(cx - d2, cy - d2, cx - d1, cy - d1, hitMarkerPaint)
            canvas.drawLine(cx + d2, cy - d2, cx + d1, cy - d1, hitMarkerPaint)
            canvas.drawLine(cx - d2, cy + d2, cx - d1, cy + d1, hitMarkerPaint)
            canvas.drawLine(cx + d2, cy + d2, cx + d1, cy + d1, hitMarkerPaint)
        }

        // Left virtual movement stick
        val joyX = if (movePointerId != -1) moveCenterX else 92f * density
        val joyY = if (movePointerId != -1) moveCenterY else h - 84f * density
        val joyR = 46f * density * settings.buttonScale
        canvas.drawCircle(joyX, joyY, joyR, btnFillPaint)
        canvas.drawCircle(joyX, joyY, joyR, btnStrokePaint)
        val kx = if (movePointerId != -1) moveKnobX else joyX
        val ky = if (movePointerId != -1) moveKnobY else joyY
        btnActivePaint.alpha = (alphaInt * 0.65f).toInt()
        canvas.drawCircle(kx, ky, 16f * density * settings.buttonScale, btnActivePaint)

        // Customizable Tactical Action Buttons
        for (btn in HudButtonId.values()) {
            // Only show USE button prominently when near an interactive object (faint otherwise)
            if (btn == HudButtonId.USE && st.interactPrompt == null) continue
            val active = when (btn) {
                HudButtonId.FIRE -> firePointerId != -1
                HudButtonId.ADS -> st.isAds
                HudButtonId.RLD -> st.isReloading
                HudButtonId.CHK -> st.magCheckAlpha > 0.05f
                HudButtonId.CRCH -> st.crouching
                HudButtonId.LITE -> st.flashlightOn
                HudButtonId.WPN -> false
                HudButtonId.USE -> false
            }
            drawHudCircleButton(canvas, btn, active, alphaInt)
        }
        resetPaintAlphas()
    }

    private fun drawHudCircleButton(canvas: Canvas, id: HudButtonId, active: Boolean, alphaInt: Int) {
        val cx = buttonCenterX(id)
        val cy = buttonCenterY(id)
        val r = buttonRadius(id)
        btnFillPaint.alpha = (alphaInt * 0.48f).toInt()
        btnActivePaint.alpha = (alphaInt * 0.78f).toInt()
        btnStrokePaint.alpha = (alphaInt * 0.85f).toInt()
        centerLabelPaint.alpha = alphaInt

        canvas.drawCircle(cx, cy, r, if (active) btnActivePaint else btnFillPaint)
        canvas.drawCircle(cx, cy, r, if (id == HudButtonId.FIRE) accentStrokePaint else btnStrokePaint)
        canvas.drawText(id.label, cx, cy + 4f * density, centerLabelPaint)
    }

    // ==========================================================================
    // DARK ATMOSPHERIC MAIN MENU (over live 3D sector camera)
    // ==========================================================================
    private fun drawMainMenu(canvas: Canvas, w: Float, h: Float, st: HudState) {
        resetPaintAlphas()
        canvas.drawRect(0f, 0f, w * 0.44f, h, darkScrimPaint)
        drawAxonWatermark(canvas, w, st)

        val leftX = 34f * density
        canvas.drawText("BODYCAM", leftX, 58f * density, titlePaint)
        canvas.drawText("TACTICAL UNIT 14 // BUILD 7.2 // AGGRESSIVE AI", leftX, 76f * density, subTextPaint)
        canvas.drawText(
            "SECTORS CLEARED: ${settings.completedCount()} / ${MapId.values().size}   KIA: ${settings.totalKills}",
            leftX, 94f * density, subTextPaint
        )

        val btnW = 210f * density
        val btnH = 38f * density
        val gap = 10f * density
        var y = 118f * density

        val deployMap = MapId.values()[settings.unlockedMapIndex.coerceIn(0, MapId.values().size - 1)]
        addMenuButton(canvas, leftX, y, btnW, btnH, "DEPLOY // ${deployMap.shortName}", accent = true) {
            renderer.requestStartMap(deployMap)
        }
        y += btnH + gap

        addMenuButton(canvas, leftX, y, btnW, btnH, "SELECT MAP") {
            activeScreen = UiOverlayScreen.MAP_SELECT
        }
        y += btnH + gap

        addMenuButton(canvas, leftX, y, btnW, btnH, "SETTINGS") {
            activeScreen = UiOverlayScreen.SETTINGS
        }
        y += btnH + gap

        addMenuButton(canvas, leftX, y, btnW, btnH, "CONTROLS") {
            activeScreen = UiOverlayScreen.CONTROL_EDITOR
        }
        y += btnH + gap

        addMenuButton(canvas, leftX, y, btnW, btnH, "INFO") {
            activeScreen = UiOverlayScreen.INFO
        }
    }

    // ==========================================================================
    // SEQUENTIAL MAP SELECTOR (WITH LOCKED / CLEARED PROGRESSION)
    // ==========================================================================
    private fun drawMapSelectScreen(canvas: Canvas, w: Float, h: Float) {
        resetPaintAlphas()
        canvas.drawRect(0f, 0f, w, h, darkScrimPaint)

        val allMaps = MapId.values()
        val perPage = 4
        val totalPages = (allMaps.size + perPage - 1) / perPage
        mapPage = mapPage.coerceIn(0, totalPages - 1)

        val pw = minOf(w - 36f * density, 560f * density)
        val ph = minOf(h - 26f * density, 326f * density)
        val px = (w - pw) * 0.5f
        val py = (h - ph) * 0.5f
        scratchRect.set(px, py, px + pw, py + ph)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, panelPaint)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, btnStrokePaint)

        canvas.drawText("SECTOR DEPLOYMENT (${mapPage + 1}/$totalPages)", px + 18f * density, py + 26f * density, textPaint)
        canvas.drawText(
            "PROGRESS: ${settings.completedCount()} / ${allMaps.size} CLEARED",
            px + 18f * density, py + 42f * density, subTextPaint
        )

        val unlockLbl = if (settings.unlockAllMaps) "ALL: ON" else "ALL: OFF"
        addMenuButton(canvas, px + pw - 196f * density, py + 10f * density, 96f * density, 28f * density, unlockLbl, accent = settings.unlockAllMaps) {
            settings.unlockAllMaps = !settings.unlockAllMaps
            settings.save()
        }
        addMenuButton(canvas, px + pw - 92f * density, py + 10f * density, 78f * density, 28f * density, "BACK") {
            activeScreen = UiOverlayScreen.NONE
        }

        val cardW = (pw - 44f * density) * 0.5f
        val cardH = 92f * density
        val startX = px + 16f * density
        val startY = py + 54f * density

        val startIdx = mapPage * perPage
        val endIdx = minOf(allMaps.size, startIdx + perPage)

        for (idx in startIdx until endIdx) {
            val m = allMaps[idx]
            val local = idx - startIdx
            val col = local % 2
            val row = local / 2
            val cx = startX + col * (cardW + 12f * density)
            val cy = startY + row * (cardH + 10f * density)
            val unlocked = settings.isMapUnlocked(m)
            val cleared = settings.isMapCompleted(m)

            val r = RectF(cx, cy, cx + cardW, cy + cardH)
            canvas.drawRoundRect(r, 6f * density, 6f * density, if (unlocked) btnFillPaint else hudPanelPaint)
            canvas.drawRoundRect(r, 6f * density, 6f * density, if (cleared) accentStrokePaint else btnStrokePaint)

            val status = when {
                cleared -> "[CLEARED]"
                unlocked -> "[READY]"
                else -> "[LOCKED]"
            }
            if (unlocked) {
                canvas.drawText(m.displayName, cx + 10f * density, cy + 24f * density, textPaint)
                canvas.drawText(m.subtitle, cx + 10f * density, cy + 42f * density, subTextPaint)
                canvas.drawText("HOSTILES: ${m.primaryFaction.name}", cx + 10f * density, cy + 58f * density, subTextPaint)
                canvas.drawText(status, cx + 10f * density, cy + 78f * density, textPaint)
                clickRegions.add(ClickRegion(r) {
                    activeScreen = UiOverlayScreen.NONE
                    renderer.requestStartMap(m)
                })
            } else {
                canvas.drawText(m.displayName, r.centerX(), cy + 30f * density, dimLabelPaint)
                canvas.drawText("CLEAR PREVIOUS SECTOR", r.centerX(), cy + 52f * density, dimLabelPaint)
                canvas.drawText(status, r.centerX(), cy + 74f * density, dimLabelPaint)
            }
        }

        // Bottom page navigation
        val navY = py + ph - 40f * density
        addMenuButton(canvas, px + 16f * density, navY, 108f * density, 30f * density, "< PREV") {
            mapPage = (mapPage - 1 + totalPages) % totalPages
        }
        canvas.drawText("PAGE ${mapPage + 1} / $totalPages", w * 0.5f, navY + 19f * density, centerLabelPaint)
        addMenuButton(canvas, px + pw - 124f * density, navY, 108f * density, 30f * density, "NEXT >") {
            mapPage = (mapPage + 1) % totalPages
        }
    }

    // ==========================================================================
    // FULL WORKING SETTINGS SCREEN (GRAPHICS / CONTROLS / AUDIO)
    // ==========================================================================
    private fun drawSettingsScreen(canvas: Canvas, w: Float, h: Float) {
        resetPaintAlphas()
        canvas.drawRect(0f, 0f, w, h, darkScrimPaint)

        val pw = minOf(w - 36f * density, 560f * density)
        val ph = minOf(h - 28f * density, 326f * density)
        val px = (w - pw) * 0.5f
        val py = (h - ph) * 0.5f
        scratchRect.set(px, py, px + pw, py + ph)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, panelPaint)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, btnStrokePaint)

        // Header + Tabs
        val tabW = 104f * density
        val tabH = 30f * density
        var tx = px + 14f * density
        val ty = py + 12f * density
        for (tab in SettingsTab.values()) {
            addMenuButton(canvas, tx, ty, tabW, tabH, tab.label, accent = (settingsTab == tab)) {
                settingsTab = tab
            }
            tx += tabW + 8f * density
        }

        addMenuButton(canvas, px + pw - 96f * density, ty, 82f * density, tabH, "DONE") {
            settings.save()
            activeScreen = UiOverlayScreen.NONE
        }

        val rowX = px + 16f * density
        val rowW = pw - 32f * density
        val rowH = 32f * density
        val gap = 6f * density
        var y = py + 54f * density

        when (settingsTab) {
            SettingsTab.GRAPHICS -> {
                drawCycleRow(canvas, rowX, y, rowW, rowH, "GRAPHICS PRESET", settings.graphicsPreset.label) {
                    val all = GraphicsPreset.values()
                    settings.applyPreset(all[(settings.graphicsPreset.ordinal + 1) % all.size])
                }
                y += rowH + gap

                val texLbl = when (settings.textureQuality) { 0 -> "LOW (128)"; 1 -> "MED (256)"; else -> "HIGH (512)" }
                drawCycleRow(canvas, rowX, y, rowW, rowH, "TEXTURE QUALITY", texLbl) {
                    settings.textureQuality = (settings.textureQuality + 1) % 3
                    settings.texturesDirty = true
                    settings.save()
                }
                y += rowH + gap

                val shdLbl = when (settings.shadowQuality) { 0 -> "OFF"; 1 -> "SIMPLE"; else -> "FULL AO" }
                drawCycleRow(canvas, rowX, y, rowW, rowH, "SHADOWS & LIGHTING", shdLbl) {
                    settings.shadowQuality = (settings.shadowQuality + 1) % 3
                    settings.save()
                }
                y += rowH + gap

                drawCycleRow(canvas, rowX, y, rowW, rowH, "POST-PROCESSING", if (settings.postProcessEnabled) "ON" else "OFF") {
                    settings.postProcessEnabled = !settings.postProcessEnabled
                    settings.save()
                }
                y += rowH + gap

                drawCycleRow(canvas, rowX, y, rowW, rowH, "FPS LIMIT", "${settings.fpsLimit} FPS") {
                    val caps = listOf(30, 60, 90, 120)
                    val next = caps[(caps.indexOf(settings.fpsLimit) + 1) % caps.size]
                    settings.fpsLimit = next
                    settings.save()
                }
                y += rowH + gap

                drawStepRow(
                    canvas, rowX, y, rowW, rowH, "CAMERA SHAKE",
                    "${(settings.cameraShakeIntensity * 100).roundToInt()}%",
                    onMinus = { settings.cameraShakeIntensity = (settings.cameraShakeIntensity - 0.15f).coerceIn(0f, 1.5f); settings.save() },
                    onPlus = { settings.cameraShakeIntensity = (settings.cameraShakeIntensity + 0.15f).coerceIn(0f, 1.5f); settings.save() }
                )
                y += rowH + gap

                drawStepRow(
                    canvas, rowX, y, rowW, rowH, "DAMAGE FX",
                    "${(settings.damageFxIntensity * 100).roundToInt()}%",
                    onMinus = { settings.damageFxIntensity = (settings.damageFxIntensity - 0.15f).coerceIn(0f, 1.5f); settings.save() },
                    onPlus = { settings.damageFxIntensity = (settings.damageFxIntensity + 0.15f).coerceIn(0f, 1.5f); settings.save() }
                )
            }

            SettingsTab.CONTROLS -> {
                drawStepRow(
                    canvas, rowX, y, rowW, rowH, "CAMERA SENSITIVITY",
                    String.format(Locale.US, "%.2fx", settings.touchSensitivity),
                    onMinus = { settings.touchSensitivity = (settings.touchSensitivity - 0.15f).coerceIn(0.3f, 2.5f); settings.save() },
                    onPlus = { settings.touchSensitivity = (settings.touchSensitivity + 0.15f).coerceIn(0.3f, 2.5f); settings.save() }
                )
                y += rowH + gap

                drawCycleRow(canvas, rowX, y, rowW, rowH, "GYROSCOPE AIM", if (settings.gyroEnabled) "ENABLED" else "DISABLED") {
                    settings.gyroEnabled = !settings.gyroEnabled
                    settings.save()
                }
                y += rowH + gap

                drawStepRow(
                    canvas, rowX, y, rowW, rowH, "GYRO SENSITIVITY",
                    String.format(Locale.US, "%.2fx", settings.gyroSensitivity),
                    onMinus = { settings.gyroSensitivity = (settings.gyroSensitivity - 0.15f).coerceIn(0.3f, 2.5f); settings.save() },
                    onPlus = { settings.gyroSensitivity = (settings.gyroSensitivity + 0.15f).coerceIn(0.3f, 2.5f); settings.save() }
                )
                y += rowH + gap

                drawStepRow(
                    canvas, rowX, y, rowW, rowH, "BUTTON SIZE",
                    "${(settings.buttonScale * 100).roundToInt()}%",
                    onMinus = { settings.buttonScale = (settings.buttonScale - 0.1f).coerceIn(0.7f, 1.4f); settings.save() },
                    onPlus = { settings.buttonScale = (settings.buttonScale + 0.1f).coerceIn(0.7f, 1.4f); settings.save() }
                )
                y += rowH + gap

                drawStepRow(
                    canvas, rowX, y, rowW, rowH, "BUTTON OPACITY",
                    "${(settings.buttonOpacity * 100).roundToInt()}%",
                    onMinus = { settings.buttonOpacity = (settings.buttonOpacity - 0.1f).coerceIn(0.25f, 1.0f); settings.save() },
                    onPlus = { settings.buttonOpacity = (settings.buttonOpacity + 0.1f).coerceIn(0.25f, 1.0f); settings.save() }
                )
                y += rowH + gap * 2

                addMenuButton(canvas, rowX, y, rowW, 38f * density, "CUSTOMIZE HUD BUTTON LAYOUT", accent = true) {
                    activeScreen = UiOverlayScreen.CONTROL_EDITOR
                }
            }

            SettingsTab.AUDIO -> {
                drawStepRow(
                    canvas, rowX, y, rowW, rowH, "MASTER VOLUME",
                    "${(settings.masterVolume * 100).roundToInt()}%",
                    onMinus = { settings.masterVolume = (settings.masterVolume - 0.1f).coerceIn(0f, 1f); settings.save() },
                    onPlus = { settings.masterVolume = (settings.masterVolume + 0.1f).coerceIn(0f, 1f); settings.save() }
                )
                y += rowH + gap

                drawStepRow(
                    canvas, rowX, y, rowW, rowH, "WEAPONS & SFX",
                    "${(settings.sfxVolume * 100).roundToInt()}%",
                    onMinus = { settings.sfxVolume = (settings.sfxVolume - 0.1f).coerceIn(0f, 1f); settings.save() },
                    onPlus = { settings.sfxVolume = (settings.sfxVolume + 0.1f).coerceIn(0f, 1f); settings.save() }
                )
                y += rowH + gap

                drawStepRow(
                    canvas, rowX, y, rowW, rowH, "AMBIENCE & RAIN",
                    "${(settings.ambienceVolume * 100).roundToInt()}%",
                    onMinus = { settings.ambienceVolume = (settings.ambienceVolume - 0.1f).coerceIn(0f, 1f); settings.save() },
                    onPlus = { settings.ambienceVolume = (settings.ambienceVolume + 0.1f).coerceIn(0f, 1f); settings.save() }
                )
            }
        }
    }

    // ==========================================================================
    // INTERACTIVE HUD CONTROL LAYOUT EDITOR (DRAG BUTTONS + SIZE/OPACITY)
    // ==========================================================================
    private fun drawControlEditorScreen(canvas: Canvas, w: Float, h: Float) {
        resetPaintAlphas()
        canvas.drawRect(0f, 0f, w, h, darkScrimPaint)

        // Top toolbar
        val barH = 44f * density
        canvas.drawRect(0f, 0f, w, barH, panelPaint)
        canvas.drawText("DRAG BUTTONS TO MOVE", 14f * density, 27f * density, textPaint)

        var bx = w - 350f * density
        val by = 7f * density
        addMenuButton(canvas, bx, by, 64f * density, 30f * density, "SIZE -") {
            settings.buttonScale = (settings.buttonScale - 0.1f).coerceIn(0.7f, 1.4f)
        }
        bx += 68f * density
        addMenuButton(canvas, bx, by, 64f * density, 30f * density, "SIZE +") {
            settings.buttonScale = (settings.buttonScale + 0.1f).coerceIn(0.7f, 1.4f)
        }
        bx += 72f * density
        addMenuButton(canvas, bx, by, 68f * density, 30f * density, "RESET") {
            settings.resetButtonLayout()
        }
        bx += 72f * density
        addMenuButton(canvas, bx, by, 68f * density, 30f * density, "SAVE", accent = true) {
            settings.save()
            activeScreen = UiOverlayScreen.NONE
        }

        // Draw all draggable buttons
        val alphaInt = (settings.buttonOpacity * 255f).roundToInt().coerceIn(70, 255)
        for (btn in HudButtonId.values()) {
            drawHudCircleButton(canvas, btn, draggingButton == btn, alphaInt)
        }
        resetPaintAlphas()
    }

    // ==========================================================================
    // INFO SCREEN
    // ==========================================================================
    private fun drawInfoScreen(canvas: Canvas, w: Float, h: Float) {
        resetPaintAlphas()
        canvas.drawRect(0f, 0f, w, h, darkScrimPaint)

        val pw = minOf(w - 40f * density, 520f * density)
        val ph = minOf(h - 36f * density, 280f * density)
        val px = (w - pw) * 0.5f
        val py = (h - ph) * 0.5f
        scratchRect.set(px, py, px + pw, py + ph)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, panelPaint)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, btnStrokePaint)

        canvas.drawText("BODYCAM MOBILE // V3.0 FIELD MANUAL", px + 18f * density, py + 28f * density, textPaint)
        addMenuButton(canvas, px + pw - 96f * density, py + 10f * density, 82f * density, 30f * density, "BACK") {
            activeScreen = UiOverlayScreen.NONE
        }

        val lines = listOf(
            "- AIM WHILE FIRING: Hold & drag FIRE button to track targets.",
            "- MAG CHECK [MAG]: Tilt rifle to visually inspect rounds in PMAG.",
            "- HEALTH & STRESS: No HUD bars — listen to breathing & heartbeat.",
            "- HIGH STRESS slows reload speed & adds weapon hand tremor.",
            "- INTERACT [USE]: Open/close steel doors; shoot glass windows.",
            "- WEAPONS [WPN]: Switch MK18 5.56, AK-105 7.62 & M870 12G Shotgun.",
            "- PROGRESSION: Clear all sectors on a map (10-15 min) to unlock next.",
            "- GYRO & GRAPHICS: Configure in Settings (30-120 FPS, Low-Ultra)."
        )
        var y = py + 64f * density
        for (line in lines) {
            canvas.drawText(line, px + 18f * density, y, subTextPaint)
            y += 26f * density
        }
    }

    // ==========================================================================
    // PAUSE MENU
    // ==========================================================================
    private fun drawPauseMenu(canvas: Canvas, w: Float, h: Float, st: HudState) {
        resetPaintAlphas()
        canvas.drawRect(0f, 0f, w, h, darkScrimPaint)

        val pw = 250f * density
        val ph = 266f * density
        val px = (w - pw) * 0.5f
        val py = (h - ph) * 0.5f
        scratchRect.set(px, py, px + pw, py + ph)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, panelPaint)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, btnStrokePaint)

        canvas.drawText("PAUSED", w * 0.5f, py + 32f * density, titleCenterPaint)
        canvas.drawText(st.mapId.displayName, w * 0.5f, py + 50f * density, centerLabelPaint)

        val bw = pw - 32f * density
        val bh = 36f * density
        var y = py + 66f * density
        val bx = px + 16f * density

        addMenuButton(canvas, bx, y, bw, bh, "RESUME", accent = true) { renderer.requestPause(false) }
        y += bh + 8f * density
        addMenuButton(canvas, bx, y, bw, bh, "RESTART SECTOR") { renderer.requestRestart() }
        y += bh + 8f * density
        addMenuButton(canvas, bx, y, bw, bh, "SETTINGS") { activeScreen = UiOverlayScreen.SETTINGS }
        y += bh + 8f * density
        addMenuButton(canvas, bx, y, bw, bh, "CONTROLS") { activeScreen = UiOverlayScreen.CONTROL_EDITOR }
        y += bh + 8f * density
        addMenuButton(canvas, bx, y, bw, bh, "MAIN MENU") { renderer.requestReturnToMenu() }
    }

    // ==========================================================================
    // LIVE SPECTATOR FEED OVERLAY
    // ==========================================================================
    private fun drawSpectatorHud(canvas: Canvas, w: Float, h: Float, st: HudState) {
        resetPaintAlphas()
        drawAxonWatermark(canvas, w, st)

        val topW = 280f * density
        scratchRect.set(14f * density, 14f * density, 14f * density + topW, 48f * density)
        canvas.drawRoundRect(scratchRect, 4f * density, 4f * density, hudPanelPaint)
        canvas.drawText(st.spectatorUnitLabel, 24f * density, 35f * density, textPaint)

        val bw = 136f * density
        val bh = 36f * density
        val by = h - 52f * density
        addMenuButton(canvas, w * 0.5f - bw - 8f * density, by, bw, bh, "NEXT CAMERA") {
            renderer.requestCycleSpectator()
        }
        addMenuButton(canvas, w * 0.5f + 8f * density, by, bw, bh, "END FEED", accent = true) {
            renderer.requestEndSpectator()
        }
    }

    // ==========================================================================
    // MINIMALIST TACTICAL DEBRIEF SCREEN (NO ARCADE "GAME OVER")
    // ==========================================================================
    private fun drawDebriefScreen(canvas: Canvas, w: Float, h: Float, st: HudState) {
        resetPaintAlphas()
        canvas.drawRect(0f, 0f, w, h, darkScrimPaint)

        val pw = 360f * density
        val ph = 246f * density
        val px = (w - pw) * 0.5f
        val py = (h - ph) * 0.5f
        scratchRect.set(px, py, px + pw, py + ph)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, panelPaint)
        canvas.drawRoundRect(scratchRect, 8f * density, 8f * density, if (st.sectorVictory) accentStrokePaint else btnStrokePaint)

        val header = if (st.sectorVictory) "SECTOR CLEARED" else "FEED TERMINATED"
        canvas.drawText(header, w * 0.5f, py + 36f * density, titleCenterPaint)
        canvas.drawText(st.mapId.displayName, w * 0.5f, py + 56f * density, centerLabelPaint)

        val acc = if (st.shotsFired > 0) ((st.shotsHit * 100f) / st.shotsFired).roundToInt() else 0
        val mins = (st.roundTimeSec / 60f).toInt()
        val secs = (st.roundTimeSec % 60f).toInt()
        val timeStr = String.format(Locale.US, "%02d:%02d", mins, secs)

        canvas.drawText("ELIMINATIONS: ${st.kills}    ACCURACY: $acc%", w * 0.5f, py + 92f * density, centerLabelPaint)
        canvas.drawText("OPERATION TIME: $timeStr    HOSTILES LEFT: ${st.hostilesLeft}", w * 0.5f, py + 114f * density, centerLabelPaint)

        if (st.unlockedNewMap) {
            canvas.drawText("NEW SECTOR UNLOCKED IN MAP SELECT", w * 0.5f, py + 142f * density, centerLabelPaint)
        }

        val bw = 152f * density
        val bh = 38f * density
        val by = py + ph - 56f * density
        if (st.sectorVictory && settings.isMapUnlocked(st.mapId.next()) && st.mapId.next() != st.mapId) {
            val nextMap = st.mapId.next()
            addMenuButton(canvas, px + 18f * density, by, bw, bh, "NEXT: ${nextMap.shortName}", accent = true) {
                renderer.requestStartMap(nextMap)
            }
        } else {
            addMenuButton(canvas, px + 18f * density, by, bw, bh, "REDEPLOY", accent = true) {
                renderer.requestRestart()
            }
        }
        addMenuButton(canvas, px + pw - bw - 18f * density, by, bw, bh, "MAIN MENU") {
            renderer.requestReturnToMenu()
        }
    }

    // ==========================================================================
    // UI WIDGET HELPERS
    // ==========================================================================
    private fun addMenuButton(
        canvas: Canvas, x: Float, y: Float, w: Float, h: Float,
        label: String, accent: Boolean = false, onClick: () -> Unit
    ) {
        val r = RectF(x, y, x + w, y + h)
        canvas.drawRoundRect(r, 5f * density, 5f * density, if (accent) btnActivePaint else btnFillPaint)
        canvas.drawRoundRect(r, 5f * density, 5f * density, if (accent) accentStrokePaint else btnStrokePaint)
        canvas.drawText(label, r.centerX(), r.centerY() + 4f * density, centerLabelPaint)
        clickRegions.add(ClickRegion(r, onClick))
    }

    private fun drawCycleRow(
        canvas: Canvas, x: Float, y: Float, w: Float, h: Float,
        label: String, value: String, onCycle: () -> Unit
    ) {
        canvas.drawText(label, x + 4f * density, y + h * 0.65f, textPaint)
        val bw = 148f * density
        addMenuButton(canvas, x + w - bw, y, bw, h, value, onClick = onCycle)
    }

    private fun drawStepRow(
        canvas: Canvas, x: Float, y: Float, w: Float, h: Float,
        label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit
    ) {
        canvas.drawText(label, x + 4f * density, y + h * 0.65f, textPaint)
        val stepW = 36f * density
        val valW = 72f * density
        val right = x + w
        addMenuButton(canvas, right - stepW * 2 - valW - 8f * density, y, stepW, h, "-", onClick = onMinus)
        canvas.drawText(value, right - stepW - valW * 0.5f - 4f * density, y + h * 0.65f, centerLabelPaint)
        addMenuButton(canvas, right - stepW, y, stepW, h, "+", onClick = onPlus)
    }

    private fun resetPaintAlphas() {
        btnFillPaint.alpha = 140
        btnActivePaint.alpha = 190
        btnStrokePaint.alpha = 165
        centerLabelPaint.alpha = 238
    }

    // ==========================================================================
    // MULTITOUCH INPUT ROUTING
    // ==========================================================================
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)
        val x = event.getX(actionIndex)
        val y = event.getY(actionIndex)

        // 1. Control Layout Editor dragging
        if (activeScreen == UiOverlayScreen.CONTROL_EDITOR) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    for (cr in clickRegions) {
                        if (cr.rect.contains(x, y)) { cr.onClick(); invalidate(); return true }
                    }
                    for (btn in HudButtonId.values()) {
                        if (hypot(x - buttonCenterX(btn), y - buttonCenterY(btn)) <= buttonRadius(btn) * 1.25f) {
                            draggingButton = btn
                            return true
                        }
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    draggingButton?.let { btn ->
                        settings.setButtonPos(btn, x / width.toFloat(), y / height.toFloat())
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    draggingButton = null
                }
            }
            return true
        }

        // 2. Any menu / pause / spectator / debrief screen -> handle button clicks
        val st = renderer.hudState
        if (activeScreen != UiOverlayScreen.NONE || st.mode != GameModeState.PLAYING) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                for (cr in clickRegions) {
                    if (cr.rect.contains(x, y)) {
                        cr.onClick()
                        invalidate()
                        return true
                    }
                }
            }
            return true
        }

        // 3. Active Gameplay Multitouch (supports moving camera while firing!)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (pauseBtnRect.contains(x, y)) {
                    renderer.requestPause(true)
                    return true
                }

                // Check tactical action buttons
                if (hitBtn(x, y, HudButtonId.FIRE)) {
                    firePointerId = pointerId
                    lastFireX = x
                    lastFireY = y
                    renderer.isFiringInput = true
                    return true
                }
                if (hitBtn(x, y, HudButtonId.ADS)) {
                    renderer.isAdsInput = !renderer.isAdsInput
                    return true
                }
                if (hitBtn(x, y, HudButtonId.RLD)) {
                    renderer.requestReload()
                    return true
                }
                if (hitBtn(x, y, HudButtonId.CHK)) {
                    renderer.requestMagCheck()
                    return true
                }
                if (hitBtn(x, y, HudButtonId.CRCH)) {
                    renderer.requestToggleCrouch()
                    return true
                }
                if (hitBtn(x, y, HudButtonId.LITE)) {
                    renderer.requestToggleFlashlight()
                    return true
                }
                if (hitBtn(x, y, HudButtonId.WPN)) {
                    renderer.requestSwitchWeapon()
                    return true
                }
                if (st.interactPrompt != null && hitBtn(x, y, HudButtonId.USE)) {
                    renderer.requestInteract()
                    return true
                }

                if (x < width * 0.44f && movePointerId == -1) {
                    movePointerId = pointerId
                    moveCenterX = x; moveCenterY = y
                    moveKnobX = x; moveKnobY = y
                    renderer.moveInputX = 0f; renderer.moveInputY = 0f
                } else if (lookPointerId == -1) {
                    lookPointerId = pointerId
                    lastLookX = x; lastLookY = y
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val sens = 0.0042f / (density * 0.5f).coerceAtLeast(1f)
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val px = event.getX(i)
                    val py = event.getY(i)
                    when (pid) {
                        movePointerId -> {
                            val maxR = 46f * density * settings.buttonScale
                            var dx = px - moveCenterX
                            var dy = py - moveCenterY
                            val dist = hypot(dx, dy)
                            if (dist > maxR) { dx = dx / dist * maxR; dy = dy / dist * maxR }
                            moveKnobX = moveCenterX + dx
                            moveKnobY = moveCenterY + dy
                            renderer.moveInputX = (dx / maxR).coerceIn(-1f, 1f)
                            renderer.moveInputY = (-dy / maxR).coerceIn(-1f, 1f)
                        }
                        lookPointerId -> {
                            val dx = px - lastLookX
                            val dy = py - lastLookY
                            lastLookX = px; lastLookY = py
                            renderer.addTouchLook(-dx * sens, -dy * sens)
                        }
                        firePointerId -> {
                            // Dragging thumb on FIRE button smoothly aims the camera while shooting!
                            val dx = px - lastFireX
                            val dy = py - lastFireY
                            lastFireX = px; lastFireY = py
                            renderer.addTouchLook(-dx * sens, -dy * sens)
                        }
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    movePointerId = -1; lookPointerId = -1; firePointerId = -1
                    renderer.moveInputX = 0f; renderer.moveInputY = 0f
                    renderer.isFiringInput = false
                } else {
                    if (pointerId == movePointerId) {
                        movePointerId = -1
                        renderer.moveInputX = 0f; renderer.moveInputY = 0f
                    }
                    if (pointerId == lookPointerId) lookPointerId = -1
                    if (pointerId == firePointerId) {
                        firePointerId = -1
                        renderer.isFiringInput = false
                    }
                }
            }
        }
        return true
    }

    private fun hitBtn(x: Float, y: Float, id: HudButtonId): Boolean {
        return hypot(x - buttonCenterX(id), y - buttonCenterY(id)) <= buttonRadius(id) * 1.25f
    }
}
