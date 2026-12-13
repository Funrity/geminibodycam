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

class HudOverlayView(
    context: Context,
    private val renderer: BodycamRenderer
) : View(context) {

    private val density = resources.displayMetrics.density
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US)

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(232, 236, 240, 244)
        typeface = Typeface.MONOSPACE
        textSize = 12.2f * density
        setShadowLayer(3f, 1f, 1f, Color.argb(200, 0, 0, 0))
    }

    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(195, 200, 208, 216)
        typeface = Typeface.MONOSPACE
        textSize = 10.2f * density
        setShadowLayer(2f, 1f, 1f, Color.argb(180, 0, 0, 0))
    }

    private val recDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(245, 226, 36, 36)
        style = Paint.Style.FILL
    }

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(108, 8, 10, 14)
        style = Paint.Style.FILL
    }

    private val btnFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(72, 18, 22, 28)
        style = Paint.Style.FILL
    }

    private val btnActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(122, 180, 192, 206)
        style = Paint.Style.FILL
    }

    private val btnStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(135, 215, 222, 230)
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }

    private val btnLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(228, 235, 240, 245)
        typeface = Typeface.MONOSPACE
        textSize = 10.5f * density
        textAlign = Paint.Align.CENTER
    }

    private val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(240, 238, 242, 246)
        typeface = Typeface.MONOSPACE
        textSize = 21f * density
        textAlign = Paint.Align.CENTER
    }

    private val hitMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 240, 240, 240)
        strokeWidth = 2.2f * density
    }

    private var movePointerId = -1
    private var moveCenterX = 0f
    private var moveCenterY = 0f
    private var moveKnobX = 0f
    private var moveKnobY = 0f

    private var lookPointerId = -1
    private var lastLookX = 0f
    private var lastLookY = 0f

    private var firePointerId = -1

    private var fireCx = 0f; private var fireCy = 0f; private var fireR = 0f
    private var reloadCx = 0f; private var reloadCy = 0f; private var smallR = 0f
    private var flashCx = 0f; private var flashCy = 0f
    private var crouchCx = 0f; private var crouchCy = 0f
    private var gyroCx = 0f; private var gyroCy = 0f
    private val mapBtnRect = RectF()
    private val restartRect = RectF()
    private val nextMapModalRect = RectF()
    private val boxRect = RectF()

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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fireR = 40f * density
        smallR = 24f * density

        val marginR = 24f * density
        val marginB = 24f * density

        fireCx = w - marginR - fireR
        fireCy = h - marginB - fireR - 14f * density

        reloadCx = fireCx - fireR - smallR - 16f * density
        reloadCy = fireCy + 16f * density

        crouchCx = fireCx - fireR - smallR - 16f * density
        crouchCy = fireCy - 44f * density

        flashCx = fireCx + 4f * density
        flashCy = fireCy - fireR - smallR - 16f * density

        gyroCx = flashCx - smallR * 2.35f
        gyroCy = flashCy

        // Top-center subtle tactical sector switcher button
        mapBtnRect.set(
            w * 0.5f - 68f * density,
            14f * density,
            w * 0.5f + 68f * density,
            42f * density
        )

        restartRect.set(
            w * 0.5f - 145f * density,
            h * 0.5f + 22f * density,
            w * 0.5f - 6f * density,
            h * 0.5f + 70f * density
        )
        nextMapModalRect.set(
            w * 0.5f + 6f * density,
            h * 0.5f + 22f * density,
            w * 0.5f + 145f * density,
            h * 0.5f + 70f * density
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val st = renderer.hudState
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 14f * density

        // 1. Top-Right: AXON BODY 4 Timestamp, Sector & FPS
        val axW = 258f * density
        val axH = 62f * density
        boxRect.set(w - axW - pad, pad, w - pad, pad + axH)
        canvas.drawRoundRect(boxRect, 4f * density, 4f * density, panelPaint)

        val blinkOn = (System.currentTimeMillis() / 550L) % 2L == 0L
        if (blinkOn) {
            canvas.drawCircle(boxRect.left + 13f * density, boxRect.top + 15f * density, 4.3f * density, recDotPaint)
        }
        val ts = dateFmt.format(Date())
        canvas.drawText("REC  $ts", boxRect.left + 25f * density, boxRect.top + 19f * density, textPaint)
        canvas.drawText("AXON BODY 4 // X6039B41C", boxRect.left + 10f * density, boxRect.top + 35f * density, subTextPaint)
        canvas.drawText("${st.mapId.displayName}  ${st.fps}FPS", boxRect.left + 10f * density, boxRect.top + 51f * density, subTextPaint)

        // 2. Top-Left: Tactical Status
        val statusW = 194f * density
        val statusH = 56f * density
        boxRect.set(pad, pad, pad + statusW, pad + statusH)
        canvas.drawRoundRect(boxRect, 4f * density, 4f * density, panelPaint)

        val ammoLabel = if (st.reloading) "RELOADING..." else "MAG  ${st.ammo} / ${st.reserveAmmo}"
        canvas.drawText("HP   ${st.health}%   SWEEP ${st.wave}", boxRect.left + 10f * density, boxRect.top + 19f * density, textPaint)
        canvas.drawText(ammoLabel, boxRect.left + 10f * density, boxRect.top + 35f * density, subTextPaint)
        canvas.drawText("HOSTILES: ${st.hostilesLeft}   KIA: ${st.kills}", boxRect.left + 10f * density, boxRect.top + 50f * density, subTextPaint)

        // 3. Top-Center: Quick Map Switcher Button
        canvas.drawRoundRect(mapBtnRect, 5f * density, 5f * density, btnFillPaint)
        canvas.drawRoundRect(mapBtnRect, 5f * density, 5f * density, btnStrokePaint)
        canvas.drawText("MAP: ${st.mapId.shortName} >", mapBtnRect.centerX(), mapBtnRect.centerY() + 4f * density, btnLabelPaint)

        // 4. Hit Marker (Crimson on Headshot, Crisp White on Body)
        if (st.hitMarkerAlpha > 0.02f) {
            val alpha = (st.hitMarkerAlpha * 235).toInt().coerceIn(0, 255)
            hitMarkerPaint.color = if (st.hitMarkerHeadshot) {
                Color.argb(alpha, 235, 38, 38)
            } else {
                Color.argb(alpha, 240, 242, 245)
            }
            val cx = w * 0.5f
            val cy = h * 0.5f
            val d1 = 6f * density
            val d2 = if (st.hitMarkerHeadshot) 16f * density else 13f * density
            canvas.drawLine(cx - d2, cy - d2, cx - d1, cy - d1, hitMarkerPaint)
            canvas.drawLine(cx + d2, cy - d2, cx + d1, cy - d1, hitMarkerPaint)
            canvas.drawLine(cx - d2, cy + d2, cx - d1, cy + d1, hitMarkerPaint)
            canvas.drawLine(cx + d2, cy + d2, cx + d1, cy + d1, hitMarkerPaint)
        }

        // 5. Touch Controls
        if (!st.isDead && !st.waveCleared) {
            val joyX = if (movePointerId != -1) moveCenterX else 90f * density
            val joyY = if (movePointerId != -1) moveCenterY else h - 84f * density
            val joyR = 46f * density
            canvas.drawCircle(joyX, joyY, joyR, btnFillPaint)
            canvas.drawCircle(joyX, joyY, joyR, btnStrokePaint)
            val kx = if (movePointerId != -1) moveKnobX else joyX
            val ky = if (movePointerId != -1) moveKnobY else joyY
            canvas.drawCircle(kx, ky, 17f * density, btnActivePaint)

            drawCircleButton(canvas, fireCx, fireCy, fireR, "FIRE", firePointerId != -1)
            drawCircleButton(canvas, reloadCx, reloadCy, smallR, "RLD", st.reloading)
            drawCircleButton(canvas, crouchCx, crouchCy, smallR, "CRCH", st.crouching)
            drawCircleButton(canvas, flashCx, flashCy, smallR, "LITE", st.flashlightOn)
            drawCircleButton(canvas, gyroCx, gyroCy, smallR, "GYRO", st.gyroOn)
        } else {
            boxRect.set(w * 0.5f - 175f * density, h * 0.5f - 78f * density, w * 0.5f + 175f * density, h * 0.5f + 88f * density)
            canvas.drawRoundRect(boxRect, 8f * density, 8f * density, panelPaint)
            val title = if (st.isDead) "SIGNAL LOST // OFFICER DOWN" else "SECTOR CLEAR // WAVE ${st.wave}"
            canvas.drawText(title, w * 0.5f, h * 0.5f - 28f * density, bannerPaint)
            canvas.drawText("CONFIRMED ELIMINATIONS: ${st.kills}", w * 0.5f, h * 0.5f + 2f * density, btnLabelPaint)

            canvas.drawRoundRect(restartRect, 6f * density, 6f * density, btnActivePaint)
            canvas.drawRoundRect(restartRect, 6f * density, 6f * density, btnStrokePaint)
            val btnTxt = if (st.isDead) "RESTART" else "NEXT WAVE"
            canvas.drawText(btnTxt, restartRect.centerX(), restartRect.centerY() + 4f * density, btnLabelPaint)

            canvas.drawRoundRect(nextMapModalRect, 6f * density, 6f * density, btnFillPaint)
            canvas.drawRoundRect(nextMapModalRect, 6f * density, 6f * density, btnStrokePaint)
            canvas.drawText("NEXT LOCATION", nextMapModalRect.centerX(), nextMapModalRect.centerY() + 4f * density, btnLabelPaint)
        }
    }

    private fun drawCircleButton(canvas: Canvas, cx: Float, cy: Float, r: Float, label: String, active: Boolean) {
        canvas.drawCircle(cx, cy, r, if (active) btnActivePaint else btnFillPaint)
        canvas.drawCircle(cx, cy, r, btnStrokePaint)
        canvas.drawText(label, cx, cy + 4f * density, btnLabelPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)
        val st = renderer.hudState

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(actionIndex)
                val y = event.getY(actionIndex)

                if (mapBtnRect.contains(x, y)) {
                    renderer.requestNextMap()
                    return true
                }

                if (st.isDead || st.waveCleared) {
                    if (restartRect.contains(x, y)) {
                        renderer.requestRestart()
                    } else if (nextMapModalRect.contains(x, y)) {
                        renderer.requestNextMap()
                    }
                    return true
                }

                when {
                    hitCircle(x, y, fireCx, fireCy, fireR * 1.25f) -> {
                        firePointerId = pointerId
                        renderer.isFiringInput = true
                    }
                    hitCircle(x, y, reloadCx, reloadCy, smallR * 1.3f) -> {
                        renderer.requestReload()
                    }
                    hitCircle(x, y, crouchCx, crouchCy, smallR * 1.3f) -> {
                        renderer.requestToggleCrouch()
                    }
                    hitCircle(x, y, flashCx, flashCy, smallR * 1.3f) -> {
                        renderer.requestToggleFlashlight()
                    }
                    hitCircle(x, y, gyroCx, gyroCy, smallR * 1.3f) -> {
                        renderer.toggleGyro()
                    }
                    x < width * 0.45f && movePointerId == -1 -> {
                        movePointerId = pointerId
                        moveCenterX = x
                        moveCenterY = y
                        moveKnobX = x
                        moveKnobY = y
                        renderer.moveInputX = 0f
                        renderer.moveInputY = 0f
                    }
                    lookPointerId == -1 -> {
                        lookPointerId = pointerId
                        lastLookX = x
                        lastLookY = y
                    }
                }
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (pid == movePointerId) {
                        val maxR = 46f * density
                        var dx = x - moveCenterX
                        var dy = y - moveCenterY
                        val dist = hypot(dx, dy)
                        if (dist > maxR) {
                            dx = dx / dist * maxR
                            dy = dy / dist * maxR
                        }
                        moveKnobX = moveCenterX + dx
                        moveKnobY = moveCenterY + dy
                        renderer.moveInputX = (dx / maxR).coerceIn(-1f, 1f)
                        renderer.moveInputY = (-dy / maxR).coerceIn(-1f, 1f)
                    } else if (pid == lookPointerId) {
                        val dx = x - lastLookX
                        val dy = y - lastLookY
                        lastLookX = x
                        lastLookY = y
                        val sens = 0.0042f / (density * 0.5f).coerceAtLeast(1f)
                        renderer.addTouchLook(-dx * sens, -dy * sens)
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    movePointerId = -1
                    lookPointerId = -1
                    firePointerId = -1
                    renderer.moveInputX = 0f
                    renderer.moveInputY = 0f
                    renderer.isFiringInput = false
                } else {
                    if (pointerId == movePointerId) {
                        movePointerId = -1
                        renderer.moveInputX = 0f
                        renderer.moveInputY = 0f
                    }
                    if (pointerId == lookPointerId) {
                        lookPointerId = -1
                    }
                    if (pointerId == firePointerId) {
                        firePointerId = -1
                        renderer.isFiringInput = false
                    }
                }
            }
        }
        return true
    }

    private fun hitCircle(x: Float, y: Float, cx: Float, cy: Float, r: Float): Boolean {
        return hypot(x - cx, y - cy) <= r
    }
}
