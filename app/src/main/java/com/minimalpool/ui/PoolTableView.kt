package com.minimalpool.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import com.minimalpool.BuildConfig
import com.minimalpool.GameSession
import com.minimalpool.ScreenMode
import com.minimalpool.physics.PhysicsConstants
import kotlin.math.*

class PoolTableView(
    context: Context,
    private val onExitRequested: () -> Unit
) : View(context) {

    private val engine get() = GameSession.engine

    // Orientation flag
    private var isPortrait = false

    // Coordinate transform
    private var tableLeft = 0f
    private var tableTop = 0f
    private var scale = 1f

    // Aiming state
    private var isAiming = false
    private var aimAngle = 0.0 // in table coordinates
    private var shotPower = 0f

    // Spin widget state (bottom-right corner in both orientations)
    private var isAdjustingSpin = false
    private var spinWidgetCx = 0f
    private var spinWidgetCy = 0f
    private var spinWidgetRadius = 56f

    // Interactive rects
    private val resetRect = RectF()
    private val centerSpinRect = RectF()
    private val playBtnRect = RectF()
    private val exitBtnRect = RectF()

    // Timing
    private var lastFrameNanos = 0L
    private var isPaused = false

    // Minimalist paints
    private val bgPaint = Paint().apply { color = Color.parseColor("#121212") }
    private val tableFillPaint = Paint().apply { color = Color.parseColor("#1A1A1A") }
    private val railPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E0E0E0")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val subtleLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2E2E2E")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val pocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0A0A0A")
        style = Paint.Style.FILL
    }
    private val pocketRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#444444")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val cueBallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val solidBallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CCCCCC")
        style = Paint.Style.FILL
    }
    private val eightBallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#333333")
        style = Paint.Style.FILL
    }
    private val stripeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A1A1A")
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val ballOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E0E0E0")
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
    }
    private val aimLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#88FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
    }
    private val cueStickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF5252")
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E0E0E0")
        textSize = 30f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }
    private val smallTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#888888")
        textSize = 26f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 68f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }
    private val countdownPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 72f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            val now = System.nanoTime()
            if (!isPaused && GameSession.currentScreen == ScreenMode.GAME && lastFrameNanos != 0L) {
                val dt = (now - lastFrameNanos) / 1_000_000_000.0
                engine.step(dt)
            }
            lastFrameNanos = now
            invalidate()
            postOnAnimation(this)
        }
    }

    fun onHostPause() {
        isPaused = true
    }

    fun onHostResume() {
        isPaused = false
        lastFrameNanos = System.nanoTime()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameNanos = System.nanoTime()
        postOnAnimation(frameRunnable)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(frameRunnable)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        isPortrait = h > w
        computeLayout(w, h)
    }

    private fun computeLayout(w: Int, h: Int) {
        val minDim = min(w, h).toFloat()

        // 1. Gameplay table layout
        if (isPortrait) {
            // Vertical table: TABLE_WIDTH across X, TABLE_LENGTH along Y
            val marginX = w * 0.12f
            val marginTop = h * 0.11f
            val marginBottom = h * 0.16f
            val availW = w - marginX * 2f
            val availH = h - marginTop - marginBottom

            val scaleX = availW / PhysicsConstants.TABLE_WIDTH.toFloat()
            val scaleY = availH / PhysicsConstants.TABLE_LENGTH.toFloat()
            scale = min(scaleX, scaleY)

            val tablePxW = PhysicsConstants.TABLE_WIDTH.toFloat() * scale
            val tablePxH = PhysicsConstants.TABLE_LENGTH.toFloat() * scale
            tableLeft = (w - tablePxW) * 0.5f
            tableTop = marginTop + (availH - tablePxH) * 0.5f
        } else {
            // Horizontal table: TABLE_LENGTH across X, TABLE_WIDTH along Y
            val marginX = w * 0.11f
            val marginY = h * 0.14f
            val availW = w - marginX * 2f
            val availH = h - marginY * 2f

            val scaleX = availW / PhysicsConstants.TABLE_LENGTH.toFloat()
            val scaleY = availH / PhysicsConstants.TABLE_WIDTH.toFloat()
            scale = min(scaleX, scaleY)

            val tablePxW = PhysicsConstants.TABLE_LENGTH.toFloat() * scale
            val tablePxH = PhysicsConstants.TABLE_WIDTH.toFloat() * scale
            tableLeft = (w - tablePxW) * 0.5f
            tableTop = (h - tablePxH) * 0.5f
        }

        // 2. Spin widget stays in bottom-right corner in both orientations
        spinWidgetRadius = (minDim * 0.085f).coerceIn(44f, 80f)
        spinWidgetCx = w - spinWidgetRadius - 28f
        spinWidgetCy = h - spinWidgetRadius - 28f

        // 3. Center-aim button right next to spin widget (to its left)
        val centerBtnW = spinWidgetRadius * 1.55f
        val centerBtnH = 54f
        centerSpinRect.set(
            spinWidgetCx - spinWidgetRadius - 18f - centerBtnW,
            spinWidgetCy - centerBtnH * 0.5f,
            spinWidgetCx - spinWidgetRadius - 18f,
            spinWidgetCy + centerBtnH * 0.5f
        )

        // 4. RACK button in top-right corner in both orientations
        resetRect.set(w - 164f, 28f, w - 24f, 86f)

        // 5. Menu buttons layout
        val btnW = (minDim * 0.42f).coerceIn(220f, 340f)
        val btnH = 88f
        val btnGap = 28f
        val cx = w * 0.5f
        val cy = h * 0.5f

        playBtnRect.set(cx - btnW * 0.5f, cy - btnH - btnGap * 0.5f, cx + btnW * 0.5f, cy - btnGap * 0.5f)
        exitBtnRect.set(cx - btnW * 0.5f, cy + btnGap * 0.5f, cx + btnW * 0.5f, cy + btnH + btnGap * 0.5f)
    }

    // --- Coordinate Conversions (supports both Horizontal & Vertical table orientations) ---
    private fun toScreenX(tx: Double, ty: Double): Float {
        return if (isPortrait) {
            tableLeft + (ty * scale).toFloat()
        } else {
            tableLeft + (tx * scale).toFloat()
        }
    }

    private fun toScreenY(tx: Double, ty: Double): Float {
        return if (isPortrait) {
            tableTop + ((PhysicsConstants.TABLE_LENGTH - tx) * scale).toFloat()
        } else {
            tableTop + (ty * scale).toFloat()
        }
    }

    private fun toTableX(sx: Float, sy: Float): Double {
        return if (isPortrait) {
            PhysicsConstants.TABLE_LENGTH - ((sy - tableTop) / scale).toDouble()
        } else {
            ((sx - tableLeft) / scale).toDouble()
        }
    }

    private fun toTableY(sx: Float, sy: Float): Double {
        return if (isPortrait) {
            ((sx - tableLeft) / scale).toDouble()
        } else {
            ((sy - tableTop) / scale).toDouble()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        if (GameSession.currentScreen == ScreenMode.MENU) {
            drawMenu(canvas)
        } else {
            drawGame(canvas)
        }
    }

    private fun drawMenu(canvas: Canvas) {
        val versionText = BuildConfig.VERSION_NAME

        if (isPortrait) {
            // Vertical Menu: Title at top, Play/Exit in middle, Version at bottom
            titlePaint.textAlign = Paint.Align.CENTER
            titlePaint.textSize = (width * 0.095f).coerceIn(48f, 84f)
            canvas.drawText("Minumal pool", width * 0.5f, height * 0.24f, titlePaint)

            smallTextPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(versionText, width * 0.5f, height - 48f, smallTextPaint)
        } else {
            // Horizontal Menu: Title on left side with version underneath it, Play/Exit in middle
            val leftX = width * 0.07f
            titlePaint.textAlign = Paint.Align.LEFT
            titlePaint.textSize = (height * 0.11f).coerceIn(44f, 76f)
            val titleY = height * 0.48f
            canvas.drawText("Minumal pool", leftX, titleY, titlePaint)

            smallTextPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(versionText, leftX, titleY + 46f, smallTextPaint)
        }

        // Play & Exit buttons (centered in both orientations)
        canvas.drawRoundRect(playBtnRect, 10f, 10f, railPaint)
        canvas.drawText("PLAY", playBtnRect.centerX(), playBtnRect.centerY() + 11f, textPaint)

        canvas.drawRoundRect(exitBtnRect, 10f, 10f, railPaint)
        canvas.drawText("EXIT", exitBtnRect.centerX(), exitBtnRect.centerY() + 11f, textPaint)
    }

    private fun drawGame(canvas: Canvas) {
        val tablePxW = if (isPortrait) PhysicsConstants.TABLE_WIDTH.toFloat() * scale else PhysicsConstants.TABLE_LENGTH.toFloat() * scale
        val tablePxH = if (isPortrait) PhysicsConstants.TABLE_LENGTH.toFloat() * scale else PhysicsConstants.TABLE_WIDTH.toFloat() * scale

        // Table surface
        canvas.drawRect(tableLeft, tableTop, tableLeft + tablePxW, tableTop + tablePxH, tableFillPaint)

        // Head string & foot spot
        val headX1 = toScreenX(PhysicsConstants.TABLE_LENGTH * 0.25, 0.0)
        val headY1 = toScreenY(PhysicsConstants.TABLE_LENGTH * 0.25, 0.0)
        val headX2 = toScreenX(PhysicsConstants.TABLE_LENGTH * 0.25, PhysicsConstants.TABLE_WIDTH)
        val headY2 = toScreenY(PhysicsConstants.TABLE_LENGTH * 0.25, PhysicsConstants.TABLE_WIDTH)
        canvas.drawLine(headX1, headY1, headX2, headY2, subtleLinePaint)

        val footSx = toScreenX(PhysicsConstants.TABLE_LENGTH * 0.75, PhysicsConstants.TABLE_WIDTH * 0.5)
        val footSy = toScreenY(PhysicsConstants.TABLE_LENGTH * 0.75, PhysicsConstants.TABLE_WIDTH * 0.5)
        canvas.drawCircle(footSx, footSy, 4f, subtleLinePaint)

        // Rails
        canvas.drawRect(tableLeft, tableTop, tableLeft + tablePxW, tableTop + tablePxH, railPaint)

        // Pockets
        for (p in engine.pockets) {
            val px = toScreenX(p.x, p.y)
            val py = toScreenY(p.x, p.y)
            val pr = (p.radius * scale).toFloat()
            canvas.drawCircle(px, py, pr, pocketPaint)
            canvas.drawCircle(px, py, pr, pocketRimPaint)
        }

        // Balls
        val rPx = (PhysicsConstants.BALL_RADIUS * scale).toFloat()
        for (b in engine.balls) {
            if (b.isPocketed) continue
            val bx = toScreenX(b.pos.x, b.pos.y)
            val by = toScreenY(b.pos.x, b.pos.y)

            when {
                b.isCueBall -> canvas.drawCircle(bx, by, rPx, cueBallPaint)
                b.id == 8 -> {
                    canvas.drawCircle(bx, by, rPx, eightBallPaint)
                    canvas.drawCircle(bx, by, rPx, ballOutlinePaint)
                }
                b.isSolid -> canvas.drawCircle(bx, by, rPx, solidBallPaint)
                else -> {
                    canvas.drawCircle(bx, by, rPx, solidBallPaint)
                    canvas.drawCircle(bx, by, rPx * 0.55f, stripeRingPaint)
                }
            }
        }

        // Aiming line & minimalist cue stick
        if (isAiming && engine.areAllBallsStopped() && !engine.cueBallInHand && engine.autoRackCountdown < 0.0) {
            val cb = engine.cueBall()
            val cbx = toScreenX(cb.pos.x, cb.pos.y)
            val cby = toScreenY(cb.pos.x, cb.pos.y)

            // Convert table aim direction to screen direction
            val tdx = cos(aimAngle)
            val tdy = sin(aimAngle)
            val sdx = if (isPortrait) tdy.toFloat() else tdx.toFloat()
            val sdy = if (isPortrait) (-tdx).toFloat() else tdy.toFloat()

            val aimLen = max(tablePxW, tablePxH) * 0.45f
            canvas.drawLine(cbx, cby, cbx + sdx * aimLen, cby + sdy * aimLen, aimLinePaint)

            val pullBack = rPx * 1.8f + shotPower * rPx * 8f
            val stickLen = max(tablePxW, tablePxH) * 0.28f
            val tipX = cbx - sdx * pullBack
            val tipY = cby - sdy * pullBack
            val buttX = tipX - sdx * stickLen
            val buttY = tipY - sdy * stickLen
            canvas.drawLine(tipX, tipY, buttX, buttY, cueStickPaint)
        }

        // Spin widget + Center button
        drawSpinWidget(canvas)
        canvas.drawRoundRect(centerSpinRect, 8f, 8f, railPaint)
        canvas.drawText("CENTER", centerSpinRect.centerX(), centerSpinRect.centerY() + 9f, smallTextPaint.apply {
            textAlign = Paint.Align.CENTER
            color = Color.parseColor("#E0E0E0")
        })

        // RACK button (top-right in both orientations)
        canvas.drawRoundRect(resetRect, 8f, 8f, railPaint)
        canvas.drawText("RACK", resetRect.centerX(), resetRect.centerY() + 10f, textPaint)

        // Status hints / Auto-rack countdown
        if (engine.autoRackCountdown >= 0.0) {
            val sec = ceil(engine.autoRackCountdown).toInt().coerceAtLeast(1)
            canvas.drawText("RACKING IN $sec", width * 0.5f, height * 0.5f, countdownPaint)
        } else if (engine.cueBallInHand) {
            canvas.drawText("BALL IN HAND", width * 0.5f, 64f, textPaint)
        }
    }

    private fun drawSpinWidget(canvas: Canvas) {
        canvas.drawCircle(spinWidgetCx, spinWidgetCy, spinWidgetRadius, tableFillPaint)
        canvas.drawCircle(spinWidgetCx, spinWidgetCy, spinWidgetRadius, railPaint)

        canvas.drawLine(
            spinWidgetCx - spinWidgetRadius * 0.7f, spinWidgetCy,
            spinWidgetCx + spinWidgetRadius * 0.7f, spinWidgetCy,
            subtleLinePaint
        )
        canvas.drawLine(
            spinWidgetCx, spinWidgetCy - spinWidgetRadius * 0.7f,
            spinWidgetCx, spinWidgetCy + spinWidgetRadius * 0.7f,
            subtleLinePaint
        )

        val dotX = spinWidgetCx + GameSession.tipOffsetX * spinWidgetRadius * 0.75f
        val dotY = spinWidgetCy - GameSession.tipOffsetY * spinWidgetRadius * 0.75f
        canvas.drawCircle(dotX, dotY, 7f, accentPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        if (GameSession.currentScreen == ScreenMode.MENU) {
            if (event.action == MotionEvent.ACTION_UP) {
                when {
                    playBtnRect.contains(x, y) -> {
                        GameSession.currentScreen = ScreenMode.GAME
                        invalidate()
                    }
                    exitBtnRect.contains(x, y) -> {
                        onExitRequested()
                    }
                }
            }
            return true
        }

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (resetRect.contains(x, y)) {
                    engine.resetRack()
                    GameSession.tipOffsetX = 0f
                    GameSession.tipOffsetY = 0f
                    isAiming = false
                    return true
                }

                if (centerSpinRect.contains(x, y)) {
                    GameSession.tipOffsetX = 0f
                    GameSession.tipOffsetY = 0f
                    invalidate()
                    return true
                }

                val distSpin = hypot(x - spinWidgetCx, y - spinWidgetCy)
                if (distSpin <= spinWidgetRadius * 1.25f) {
                    isAdjustingSpin = true
                    updateSpinFromTouch(x, y)
                    return true
                }

                if (engine.cueBallInHand) {
                    engine.placeCueBall(toTableX(x, y), toTableY(x, y))
                    return true
                }

                if (engine.areAllBallsStopped() && engine.autoRackCountdown < 0.0) {
                    isAiming = true
                    shotPower = 0f
                    updateAimFromTouch(x, y)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isAdjustingSpin) {
                    updateSpinFromTouch(x, y)
                    return true
                }
                if (engine.cueBallInHand) {
                    engine.placeCueBall(toTableX(x, y), toTableY(x, y))
                    return true
                }
                if (isAiming) {
                    updateAimFromTouch(x, y)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isAdjustingSpin) {
                    isAdjustingSpin = false
                    return true
                }
                if (engine.cueBallInHand) {
                    engine.confirmCueBallPlacement()
                    return true
                }
                if (isAiming) {
                    if (shotPower > 0.04f) {
                        engine.strikeCueBall(
                            dirX = cos(aimAngle),
                            dirY = sin(aimAngle),
                            power = shotPower.toDouble(),
                            tipOffsetX = GameSession.tipOffsetX.toDouble(),
                            tipOffsetY = GameSession.tipOffsetY.toDouble()
                        )
                    }
                    isAiming = false
                    shotPower = 0f
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateSpinFromTouch(x: Float, y: Float) {
        val maxR = spinWidgetRadius * 0.75f
        var dx = (x - spinWidgetCx) / maxR
        var dy = -(y - spinWidgetCy) / maxR
        val mag = hypot(dx, dy)
        if (mag > 1f) {
            dx /= mag
            dy /= mag
        }
        GameSession.tipOffsetX = dx
        GameSession.tipOffsetY = dy
    }

    private fun updateAimFromTouch(x: Float, y: Float) {
        val cb = engine.cueBall()
        val cbx = toScreenX(cb.pos.x, cb.pos.y)
        val cby = toScreenY(cb.pos.x, cb.pos.y)

        val sdx = cbx - x
        val sdy = cby - y
        val dist = hypot(sdx, sdy)
        if (dist > 8f) {
            // Convert screen pull vector to table aim direction
            val tdx = if (isPortrait) (-sdy).toDouble() else sdx.toDouble()
            val tdy = if (isPortrait) sdx.toDouble() else sdy.toDouble()
            aimAngle = atan2(tdy, tdx)

            val maxPull = min(width, height) * 0.35f
            shotPower = ((dist - 20f) / maxPull).coerceIn(0f, 1f)
        } else {
            shotPower = 0f
        }
    }
}
