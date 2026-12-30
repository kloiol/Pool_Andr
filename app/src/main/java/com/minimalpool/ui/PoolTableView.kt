package com.minimalpool.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import com.minimalpool.physics.Ball
import com.minimalpool.physics.PhysicsConstants
import com.minimalpool.physics.PoolPhysicsEngine
import kotlin.math.*

/**
 * Minimalistic 2D Pool Table View using only clean geometric lines and circles.
 */
class PoolTableView(context: Context) : View(context) {

    private val engine = PoolPhysicsEngine()

    // Coordinate transform (table meters -> screen pixels)
    private var tableLeft = 0f
    private var tableTop = 0f
    private var scale = 1f

    // Aiming state
    private var isAiming = false
    private var aimAngle = 0.0
    private var shotPower = 0f
    private var dragStartX = 0f
    private var dragStartY = 0f

    // Spin widget state (normalized [-1, 1])
    private var tipOffsetX = 0f
    private var tipOffsetY = 0f
    private var isAdjustingSpin = false
    private var spinWidgetCx = 0f
    private var spinWidgetCy = 0f
    private var spinWidgetRadius = 56f

    // Reset button rect
    private val resetRect = RectF()

    // Timing
    private var lastFrameNanos = 0L

    // Minimalist monochrome + subtle accent paints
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
        color = Color.parseColor("#BBBBBB")
        textSize = 30f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            val now = System.nanoTime()
            if (lastFrameNanos != 0L) {
                val dt = (now - lastFrameNanos) / 1_000_000_000.0
                engine.step(dt)
            }
            lastFrameNanos = now
            invalidate()
            postOnAnimation(this)
        }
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

        // Spin control widget in bottom-right corner
        spinWidgetRadius = min(w, h) * 0.075f
        spinWidgetCx = w - spinWidgetRadius - 28f
        spinWidgetCy = h - spinWidgetRadius - 28f

        // Minimalist reset button in top-right corner
        resetRect.set(w - 170f, 24f, w - 24f, 84f)
    }

    private fun toScreenX(mx: Double): Float = tableLeft + (mx * scale).toFloat()
    private fun toScreenY(my: Double): Float = tableTop + (my * scale).toFloat()
    private fun toTableX(sx: Float): Double = ((sx - tableLeft) / scale).toDouble()
    private fun toTableY(sy: Float): Double = ((sy - tableTop) / scale).toDouble()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val tablePxW = PhysicsConstants.TABLE_LENGTH.toFloat() * scale
        val tablePxH = PhysicsConstants.TABLE_WIDTH.toFloat() * scale

        // Table surface
        canvas.drawRect(tableLeft, tableTop, tableLeft + tablePxW, tableTop + tablePxH, tableFillPaint)

        // Head string (baulk line) & foot spot
        val headX = toScreenX(PhysicsConstants.TABLE_LENGTH * 0.25)
        canvas.drawLine(headX, tableTop, headX, tableTop + tablePxH, subtleLinePaint)
        val footX = toScreenX(PhysicsConstants.TABLE_LENGTH * 0.75)
        val centerY = toScreenY(PhysicsConstants.TABLE_WIDTH * 0.5)
        canvas.drawCircle(footX, centerY, 4f, subtleLinePaint)

        // Rails
        canvas.drawRect(tableLeft, tableTop, tableLeft + tablePxW, tableTop + tablePxH, railPaint)

        // Pockets
        for (p in engine.pockets) {
            val px = toScreenX(p.x)
            val py = toScreenY(p.y)
            val pr = (p.radius * scale).toFloat()
            canvas.drawCircle(px, py, pr, pocketPaint)
            canvas.drawCircle(px, py, pr, pocketRimPaint)
        }

        // Balls
        val rPx = (PhysicsConstants.BALL_RADIUS * scale).toFloat()
        for (b in engine.balls) {
            if (b.isPocketed) continue
            val bx = toScreenX(b.pos.x)
            val by = toScreenY(b.pos.y)

            when {
                b.isCueBall -> {
                    canvas.drawCircle(bx, by, rPx, cueBallPaint)
                }
                b.id == 8 -> {
                    canvas.drawCircle(bx, by, rPx, eightBallPaint)
                    canvas.drawCircle(bx, by, rPx, ballOutlinePaint)
                }
                b.isSolid -> {
                    canvas.drawCircle(bx, by, rPx, solidBallPaint)
                }
                else -> {
                    // Striped ball: solid circle with minimalist inner ring
                    canvas.drawCircle(bx, by, rPx, solidBallPaint)
                    canvas.drawCircle(bx, by, rPx * 0.55f, stripeRingPaint)
                }
            }
        }

        // Aiming line & minimalist cue stick
        if (isAiming && engine.areAllBallsStopped() && !engine.cueBallInHand) {
            val cb = engine.cueBall()
            val cbx = toScreenX(cb.pos.x)
            val cby = toScreenY(cb.pos.y)
            val dx = cos(aimAngle).toFloat()
            val dy = sin(aimAngle).toFloat()

            // Forward dashed aim line
            val aimLen = tablePxW * 0.45f
            canvas.drawLine(cbx, cby, cbx + dx * aimLen, cby + dy * aimLen, aimLinePaint)

            // Cue stick pulled back proportional to shotPower
            val pullBack = rPx * 1.8f + shotPower * rPx * 8f
            val stickLen = tablePxW * 0.28f
            val tipX = cbx - dx * pullBack
            val tipY = cby - dy * pullBack
            val buttX = tipX - dx * stickLen
            val buttY = tipY - dy * stickLen
            canvas.drawLine(tipX, tipY, buttX, buttY, cueStickPaint)
        }

        // Spin (English / Draw / Follow) selector widget
        drawSpinWidget(canvas)

        // Reset button
        canvas.drawRoundRect(resetRect, 8f, 8f, railPaint)
        canvas.drawText("RACK", resetRect.centerX(), resetRect.centerY() + 10f, textPaint)

        // Status hint
        if (engine.cueBallInHand) {
            canvas.drawText("BALL IN HAND — DRAG CUE BALL & TAP TO PLACE", width * 0.5f, 56f, textPaint)
        }
    }

    private fun drawSpinWidget(canvas: Canvas) {
        canvas.drawCircle(spinWidgetCx, spinWidgetCy, spinWidgetRadius, tableFillPaint)
        canvas.drawCircle(spinWidgetCx, spinWidgetCy, spinWidgetRadius, railPaint)

        // Crosshair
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

        // Contact point dot
        val dotX = spinWidgetCx + tipOffsetX * spinWidgetRadius * 0.75f
        val dotY = spinWidgetCy - tipOffsetY * spinWidgetRadius * 0.75f
        canvas.drawCircle(dotX, dotY, 7f, accentPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                // 1. Check Reset button
                if (resetRect.contains(x, y)) {
                    engine.resetRack()
                    tipOffsetX = 0f
                    tipOffsetY = 0f
                    isAiming = false
                    return true
                }

                // 2. Check Spin widget
                val distSpin = hypot(x - spinWidgetCx, y - spinWidgetCy)
                if (distSpin <= spinWidgetRadius * 1.25f) {
                    isAdjustingSpin = true
                    updateSpinFromTouch(x, y)
                    return true
                }

                // 3. Ball-in-hand placement
                if (engine.cueBallInHand) {
                    engine.placeCueBall(toTableX(x), toTableY(y))
                    return true
                }

                // 4. Start aiming if balls are stopped
                if (engine.areAllBallsStopped()) {
                    isAiming = true
                    dragStartX = x
                    dragStartY = y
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
                    engine.placeCueBall(toTableX(x), toTableY(y))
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
                            tipOffsetX = tipOffsetX.toDouble(),
                            tipOffsetY = tipOffsetY.toDouble()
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
        tipOffsetX = dx
        tipOffsetY = dy
    }

    private fun updateAimFromTouch(x: Float, y: Float) {
        val cb = engine.cueBall()
        val cbx = toScreenX(cb.pos.x)
        val cby = toScreenY(cb.pos.y)

        // Aim from cue ball toward touch point, or pull-back relative to cue ball
        val dx = cbx - x
        val dy = cby - y
        val dist = hypot(dx, dy)
        if (dist > 8f) {
            aimAngle = atan2(dy.toDouble(), dx.toDouble())
            val maxPull = min(width, height) * 0.35f
            shotPower = ((dist - 20f) / maxPull).coerceIn(0f, 1f)
        } else {
            shotPower = 0f
        }
    }
}
