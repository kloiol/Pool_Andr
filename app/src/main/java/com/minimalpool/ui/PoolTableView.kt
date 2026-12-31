package com.minimalpool.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import com.minimalpool.BuildConfig
import com.minimalpool.GameMode
import com.minimalpool.GameSession
import com.minimalpool.ScreenMode
import com.minimalpool.ai.BotDifficulty
import com.minimalpool.ai.MoveRating
import com.minimalpool.ai.PoolAI
import com.minimalpool.ai.RecordedMove
import com.minimalpool.physics.PhysicsConstants
import kotlin.concurrent.thread
import kotlin.math.*

class PoolTableView(
    context: Context,
    private val onExitRequested: () -> Unit
) : View(context) {

    private val engine get() = GameSession.engine

    private var isPortrait = false
    private var tableLeft = 0f
    private var tableTop = 0f
    private var scale = 1f

    // Aiming state
    private var isAiming = false
    private var aimAngle = 0.0
    private var shotPower = 0f

    // Spin widget state
    private var isAdjustingSpin = false
    private var spinWidgetCx = 0f
    private var spinWidgetCy = 0f
    private var spinWidgetRadius = 56f

    // Gameplay UI buttons
    private val pauseRect = RectF()
    private val centerSpinRect = RectF()

    // Pause Modal (2 buttons: BACK TO MENU, RACK)
    private val pauseModalRect = RectF()
    private val pauseMenuBtnRect = RectF()
    private val pauseRackBtnRect = RectF()

    // Rating Mode overlay buttons
    private val showBetterRect = RectF()
    private val repeatBotRect = RectF()
    private val returnBackRect = RectF()

    // Menu buttons
    private val playBtnRect = RectF()
    private val exitBtnRect = RectF()

    // Mode Select & Difficulty Select (4 buttons)
    private val modalRect = RectF()
    private val modalBtn1 = RectF()
    private val modalBtn2 = RectF()
    private val modalBtn3 = RectF()
    private val modalBtn4 = RectF()

    // Summary Screen rects & scroll state
    private val summaryListRect = RectF()
    private val summaryRackBtn = RectF()
    private val summaryMenuBtn = RectF()
    private var summaryScrollY = 0f
    private var lastTouchY = 0f
    private var isScrollingSummary = false

    private var lastFrameNanos = 0L
    private var isPaused = false

    // Minimalist paints
    private val bgPaint = Paint().apply { color = Color.parseColor("#121212") }
    private val modalBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#181818") }
    private val dimPaint = Paint().apply { color = Color.parseColor("#AA000000") }
    private val tableFillPaint = Paint().apply { color = Color.parseColor("#1A1A1A") }
    private val railPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E0E0E0")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val disabledRailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#444444")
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
        color = Color.parseColor("#AAAAAA")
        textSize = 24f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 68f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }
    private val ratingBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 34f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.LEFT
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            val now = System.nanoTime()
            if (!isPaused && !GameSession.isPauseMenuOpen && GameSession.currentScreen == ScreenMode.GAME && lastFrameNanos != 0L) {
                val dt = (now - lastFrameNanos) / 1_000_000_000.0
                engine.step(dt)
                checkPostShotEvents()
            }
            lastFrameNanos = now
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun checkPostShotEvents() {
        if (!GameSession.shotInProgress || !engine.areAllBallsStopped()) return
        GameSession.shotInProgress = false

        // Ignore post-shot evaluation while replaying the bot's suggested move
        if (GameSession.isViewingBetterMove) return

        val tableCleared = engine.isTableCleared()

        // Evaluate every player shot (used visibly in Rating Mode, and for End-of-Game Summary in all modes)
        if (GameSession.lastShotWasPlayer && GameSession.preShotSnapshot != null) {
            val before = GameSession.preShotSnapshot!!
            val after = engine.createSnapshot()
            val pottedCount = engine.lastShotPocketedObjectBalls
            val scratched = engine.lastShotScratched
            val pocketedIds = engine.lastShotPocketedIds.toList()
            val moveNum = GameSession.moveHistory.size + 1

            GameSession.postShotSnapshot = after
            GameSession.isEvaluatingMove = true

            thread {
                val eval = PoolAI.evaluatePlayerMove(before, after, pottedCount, scratched, pocketedIds)
                val outcomeStr = when {
                    scratched -> "Scratch"
                    pocketedIds.isNotEmpty() -> "Potted ${pocketedIds.joinToString(", ") { "#$it" }}"
                    else -> "No pot"
                }
                val recorded = RecordedMove(
                    moveNumber = moveNum,
                    rating = eval.rating,
                    pottedIds = pocketedIds,
                    scratched = scratched,
                    summary = "$outcomeStr — ${eval.comment}"
                )
                post {
                    GameSession.moveHistory.add(recorded)
                    if (GameSession.gameMode == GameMode.RATING) {
                        GameSession.lastEvaluation = eval
                    }
                    GameSession.isEvaluatingMove = false
                    if (tableCleared) {
                        summaryScrollY = 0f
                        GameSession.currentScreen = ScreenMode.SUMMARY
                    }
                    invalidate()
                }
            }
        } else if (tableCleared) {
            summaryScrollY = 0f
            GameSession.currentScreen = ScreenMode.SUMMARY
            return
        }

        // Handle VS Bot turn switching
        if (GameSession.gameMode == GameMode.VS_BOT && !tableCleared) {
            val keptTurn = engine.lastShotPocketedObjectBalls > 0 && !engine.lastShotScratched
            if (!keptTurn) {
                GameSession.isBotTurn = !GameSession.isBotTurn
            }
            if (GameSession.isBotTurn) {
                triggerBotTurn()
            }
        }
    }

    private fun triggerBotTurn() {
        if (GameSession.isBotThinking) return
        GameSession.isBotThinking = true

        if (engine.cueBallInHand) {
            val L = PhysicsConstants.TABLE_LENGTH
            val W = PhysicsConstants.TABLE_WIDTH
            if (engine.isValidCueBallPosition(L * 0.25, W * 0.5)) {
                engine.placeCueBall(L * 0.25, W * 0.5)
            } else {
                engine.placeCueBall(L * 0.35, W * 0.35)
            }
            engine.confirmCueBallPlacement()
        }

        val snap = engine.createSnapshot()
        val diff = GameSession.botDifficulty
        thread {
            Thread.sleep(650)
            val plan = PoolAI.chooseBotShot(snap, diff)
            post {
                GameSession.isBotThinking = false
                if (GameSession.currentScreen == ScreenMode.GAME &&
                    GameSession.gameMode == GameMode.VS_BOT &&
                    GameSession.isBotTurn &&
                    !GameSession.isPauseMenuOpen &&
                    engine.areAllBallsStopped()
                ) {
                    GameSession.lastShotWasPlayer = false
                    GameSession.shotInProgress = true
                    engine.strikeCueBall(plan.dirX, plan.dirY, plan.power, plan.tipOffsetX, plan.tipOffsetY)
                }
            }
        }
    }

    private fun playBotBetterMove() {
        val before = GameSession.preShotSnapshot ?: return
        val best = GameSession.lastEvaluation?.bestShot ?: return
        GameSession.isViewingBetterMove = true
        GameSession.isPauseMenuOpen = false
        engine.restoreSnapshot(before)
        GameSession.lastShotWasPlayer = false
        GameSession.shotInProgress = true
        engine.strikeCueBall(best.dirX, best.dirY, best.power, best.tipOffsetX, best.tipOffsetY)
    }

    private fun returnFromBetterMove() {
        val after = GameSession.postShotSnapshot ?: return
        GameSession.isViewingBetterMove = false
        GameSession.shotInProgress = false
        engine.restoreSnapshot(after)
        invalidate()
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
        val cx = w * 0.5f
        val cy = h * 0.5f

        // 1. Gameplay table layout
        if (isPortrait) {
            val marginX = w * 0.10f
            val marginTop = h * 0.12f
            val marginBottom = h * 0.18f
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
            val marginX = w * 0.11f
            val marginY = h * 0.15f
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

        // 2. Spin widget & Center button (bottom-right)
        spinWidgetRadius = (minDim * 0.08f).coerceIn(42f, 74f)
        spinWidgetCx = w - spinWidgetRadius - 26f
        spinWidgetCy = h - spinWidgetRadius - 26f

        val centerBtnW = spinWidgetRadius * 1.55f
        val centerBtnH = 52f
        centerSpinRect.set(
            spinWidgetCx - spinWidgetRadius - 16f - centerBtnW,
            spinWidgetCy - centerBtnH * 0.5f,
            spinWidgetCx - spinWidgetRadius - 16f,
            spinWidgetCy + centerBtnH * 0.5f
        )

        // 3. PAUSE button (top-right, replaces RACK)
        pauseRect.set(w - 172f, 24f, w - 24f, 80f)

        // 4. Pause Modal (2 buttons: BACK TO MENU, RACK)
        val pModalW = (w * (if (isPortrait) 0.76f else 0.42f)).coerceIn(300f, 480f)
        val pModalH = 310f
        pauseModalRect.set(cx - pModalW * 0.5f, cy - pModalH * 0.5f, cx + pModalW * 0.5f, cy + pModalH * 0.5f)
        val pPadX = 36f
        val pBtnH = 74f
        pauseMenuBtnRect.set(pauseModalRect.left + pPadX, pauseModalRect.top + 96f, pauseModalRect.right - pPadX, pauseModalRect.top + 96f + pBtnH)
        pauseRackBtnRect.set(pauseModalRect.left + pPadX, pauseMenuBtnRect.bottom + 24f, pauseModalRect.right - pPadX, pauseMenuBtnRect.bottom + 24f + pBtnH)

        // 5. Rating Mode action buttons (bottom-left)
        val actionBtnH = 56f
        val actionY = h - actionBtnH - 26f
        showBetterRect.set(24f, actionY, 340f, actionY + actionBtnH)
        repeatBotRect.set(24f, actionY, 210f, actionY + actionBtnH)
        returnBackRect.set(226f, actionY, 412f, actionY + actionBtnH)

        // 6. Main Menu buttons
        val btnW = (minDim * 0.42f).coerceIn(220f, 340f)
        val btnH = 84f
        val btnGap = 26f
        playBtnRect.set(cx - btnW * 0.5f, cy - btnH - btnGap * 0.5f, cx + btnW * 0.5f, cy - btnGap * 0.5f)
        exitBtnRect.set(cx - btnW * 0.5f, cy + btnGap * 0.5f, cx + btnW * 0.5f, cy + btnH + btnGap * 0.5f)

        // 7. 4-Button Modal Window (Mode Select & Bot Difficulty)
        val modalW = (w * (if (isPortrait) 0.80f else 0.48f)).coerceIn(320f, 560f)
        val modalH = (h * (if (isPortrait) 0.58f else 0.82f)).coerceIn(360f, 560f)
        modalRect.set(cx - modalW * 0.5f, cy - modalH * 0.5f, cx + modalW * 0.5f, cy + modalH * 0.5f)

        val mPadX = 36f
        val headerH = 84f
        val availModalH = modalH - headerH - 36f
        val mBtnGap = 16f
        val mBtnH = (availModalH - mBtnGap * 3f) / 4f
        val startY = modalRect.top + headerH

        modalBtn1.set(modalRect.left + mPadX, startY, modalRect.right - mPadX, startY + mBtnH)
        modalBtn2.set(modalRect.left + mPadX, modalBtn1.bottom + mBtnGap, modalRect.right - mPadX, modalBtn1.bottom + mBtnGap + mBtnH)
        modalBtn3.set(modalRect.left + mPadX, modalBtn2.bottom + mBtnGap, modalRect.right - mPadX, modalBtn2.bottom + mBtnGap + mBtnH)
        modalBtn4.set(modalRect.left + mPadX, modalBtn3.bottom + mBtnGap, modalRect.right - mPadX, modalBtn3.bottom + mBtnGap + mBtnH)

        // 8. End-of-Game Summary layout
        val sPadX = w * 0.06f
        val listTop = if (isPortrait) 275f else 225f
        val listBottom = h - 110f
        summaryListRect.set(sPadX, listTop, w - sPadX, listBottom.coerceAtLeast(listTop + 100f))

        val sBtnW = ((w - sPadX * 2f - 24f) * 0.5f).coerceAtMost(280f)
        summaryRackBtn.set(cx - sBtnW - 12f, h - 86f, cx - 12f, h - 24f)
        summaryMenuBtn.set(cx + 12f, h - 86f, cx + sBtnW + 12f, h - 24f)
    }

    private fun toScreenX(tx: Double, ty: Double): Float {
        return if (isPortrait) tableLeft + (ty * scale).toFloat() else tableLeft + (tx * scale).toFloat()
    }

    private fun toScreenY(tx: Double, ty: Double): Float {
        return if (isPortrait) tableTop + ((PhysicsConstants.TABLE_LENGTH - tx) * scale).toFloat() else tableTop + (ty * scale).toFloat()
    }

    private fun toTableX(sx: Float, sy: Float): Double {
        return if (isPortrait) PhysicsConstants.TABLE_LENGTH - ((sy - tableTop) / scale).toDouble() else ((sx - tableLeft) / scale).toDouble()
    }

    private fun toTableY(sx: Float, sy: Float): Double {
        return if (isPortrait) ((sx - tableLeft) / scale).toDouble() else ((sy - tableTop) / scale).toDouble()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        when (GameSession.currentScreen) {
            ScreenMode.MENU -> drawMenu(canvas)
            ScreenMode.MODE_SELECT -> {
                drawMenu(canvas)
                drawModalWindow(
                    canvas,
                    title = "SELECT MODE",
                    b1 = "PLAY AGAINST BOT",
                    b2 = "RATING MODE",
                    b3 = "BASIC",
                    b4 = "BACK"
                )
            }
            ScreenMode.BOT_DIFFICULTY -> {
                drawMenu(canvas)
                drawModalWindow(
                    canvas,
                    title = "BOT DIFFICULTY",
                    b1 = "NOVICE (BEGINNER)",
                    b2 = "MEDIUM",
                    b3 = "PRO (BEST MOVE)",
                    b4 = "BACK"
                )
            }
            ScreenMode.GAME -> {
                drawGame(canvas)
                if (GameSession.isPauseMenuOpen) {
                    drawPauseModal(canvas)
                }
            }
            ScreenMode.SUMMARY -> drawSummaryScreen(canvas)
        }
    }

    private fun drawMenu(canvas: Canvas) {
        val versionText = BuildConfig.VERSION_NAME
        if (isPortrait) {
            titlePaint.textAlign = Paint.Align.CENTER
            titlePaint.textSize = (width * 0.095f).coerceIn(48f, 84f)
            canvas.drawText("Minumal pool", width * 0.5f, height * 0.24f, titlePaint)

            smallTextPaint.textAlign = Paint.Align.CENTER
            smallTextPaint.color = Color.parseColor("#888888")
            canvas.drawText(versionText, width * 0.5f, height - 48f, smallTextPaint)
        } else {
            val leftX = width * 0.07f
            titlePaint.textAlign = Paint.Align.LEFT
            titlePaint.textSize = (height * 0.11f).coerceIn(44f, 76f)
            val titleY = height * 0.48f
            canvas.drawText("Minumal pool", leftX, titleY, titlePaint)

            smallTextPaint.textAlign = Paint.Align.LEFT
            smallTextPaint.color = Color.parseColor("#888888")
            canvas.drawText(versionText, leftX, titleY + 46f, smallTextPaint)
        }

        textPaint.color = Color.parseColor("#E0E0E0")
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawRoundRect(playBtnRect, 10f, 10f, railPaint)
        canvas.drawText("PLAY", playBtnRect.centerX(), playBtnRect.centerY() + 11f, textPaint)

        canvas.drawRoundRect(exitBtnRect, 10f, 10f, railPaint)
        canvas.drawText("EXIT", exitBtnRect.centerX(), exitBtnRect.centerY() + 11f, textPaint)
    }

    private fun drawModalWindow(
        canvas: Canvas,
        title: String,
        b1: String,
        b2: String,
        b3: String,
        b4: String
    ) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawRoundRect(modalRect, 14f, 14f, modalBgPaint)
        canvas.drawRoundRect(modalRect, 14f, 14f, railPaint)

        textPaint.color = Color.parseColor("#E0E0E0")
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(title, modalRect.centerX(), modalRect.top + 54f, textPaint)

        drawModalButton(canvas, modalBtn1, b1)
        drawModalButton(canvas, modalBtn2, b2)
        drawModalButton(canvas, modalBtn3, b3)
        drawModalButton(canvas, modalBtn4, b4)
    }

    private fun drawModalButton(canvas: Canvas, rect: RectF, label: String) {
        canvas.drawRoundRect(rect, 10f, 10f, railPaint)
        smallTextPaint.textAlign = Paint.Align.CENTER
        smallTextPaint.color = Color.parseColor("#E0E0E0")
        canvas.drawText(label, rect.centerX(), rect.centerY() + 8f, smallTextPaint)
    }

    private fun drawPauseModal(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawRoundRect(pauseModalRect, 14f, 14f, modalBgPaint)
        canvas.drawRoundRect(pauseModalRect, 14f, 14f, railPaint)

        textPaint.color = Color.WHITE
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("PAUSED", pauseModalRect.centerX(), pauseModalRect.top + 58f, textPaint)

        drawModalButton(canvas, pauseMenuBtnRect, "BACK TO MENU")
        drawModalButton(canvas, pauseRackBtnRect, "RACK")
    }

    private fun drawSummaryScreen(canvas: Canvas) {
        val history = GameSession.moveHistory
        val totalMoves = history.size
        val totalPotted = history.sumOf { it.pottedIds.size }
        val totalScratches = history.count { it.scratched }
        val avgAccuracy = if (totalMoves > 0) {
            history.sumOf { it.rating.accuracyPoints } / totalMoves
        } else 100

        val bestCount = history.count { it.rating == MoveRating.BEST }
        val goodCount = history.count { it.rating == MoveRating.GOOD }
        val inaccCount = history.count { it.rating == MoveRating.INACCURACY }
        val mistCount = history.count { it.rating == MoveRating.MISTAKE }
        val blundCount = history.count { it.rating == MoveRating.BLUNDER }

        // Title
        titlePaint.textAlign = Paint.Align.CENTER
        titlePaint.textSize = if (isPortrait) 52f else 44f
        canvas.drawText("TABLE CLEARED", width * 0.5f, 68f, titlePaint)

        // Overall stats line
        smallTextPaint.textAlign = Paint.Align.CENTER
        smallTextPaint.color = Color.parseColor("#E0E0E0")
        val statsLine = "SHOTS: $totalMoves   POTS: $totalPotted   SCRATCHES: $totalScratches   ACCURACY: $avgAccuracy%"
        canvas.drawText(statsLine, width * 0.5f, 118f, smallTextPaint)

        // Rating breakdown counts
        val countsY = 162f
        val breakdown = "BEST:$bestCount  GOOD:$goodCount  INACC:$inaccCount  MIST:$mistCount  BLUND:$blundCount"
        smallTextPaint.color = Color.parseColor("#AAAAAA")
        canvas.drawText(breakdown, width * 0.5f, countsY, smallTextPaint)

        // Header above list
        smallTextPaint.textAlign = Paint.Align.LEFT
        smallTextPaint.color = Color.parseColor("#888888")
        canvas.drawText("MOVE RANKINGS (SCROLL)", summaryListRect.left, summaryListRect.top - 14f, smallTextPaint)

        // Scrollable Move List container
        canvas.drawRoundRect(summaryListRect, 10f, 10f, tableFillPaint)
        canvas.drawRoundRect(summaryListRect, 10f, 10f, railPaint)

        canvas.save()
        canvas.clipRect(
            summaryListRect.left + 8f,
            summaryListRect.top + 8f,
            summaryListRect.right - 8f,
            summaryListRect.bottom - 8f
        )

        val rowH = 56f
        val maxScroll = max(0f, history.size * rowH - (summaryListRect.height() - 24f))
        summaryScrollY = summaryScrollY.coerceIn(0f, maxScroll)

        if (history.isEmpty()) {
            smallTextPaint.textAlign = Paint.Align.CENTER
            smallTextPaint.color = Color.parseColor("#888888")
            canvas.drawText("No player moves recorded.", summaryListRect.centerX(), summaryListRect.centerY(), smallTextPaint)
        } else {
            for (i in history.indices) {
                val m = history[i]
                val y = summaryListRect.top + 42f + i * rowH - summaryScrollY
                if (y < summaryListRect.top - rowH || y > summaryListRect.bottom + rowH) continue

                // Move number
                smallTextPaint.textAlign = Paint.Align.LEFT
                smallTextPaint.color = Color.parseColor("#888888")
                canvas.drawText("#${m.moveNumber}", summaryListRect.left + 20f, y, smallTextPaint)

                // Colored Rating Badge
                smallTextPaint.color = Color.parseColor(m.rating.colorHex)
                canvas.drawText(m.rating.label, summaryListRect.left + 90f, y, smallTextPaint)

                // Summary text
                smallTextPaint.color = Color.parseColor("#CCCCCC")
                canvas.drawText(m.summary, summaryListRect.left + 265f, y, smallTextPaint)

                // Divider line
                canvas.drawLine(
                    summaryListRect.left + 16f, y + 16f,
                    summaryListRect.right - 16f, y + 16f,
                    subtleLinePaint
                )
            }
        }
        canvas.restore()

        // Bottom buttons: RACK & MENU
        textPaint.color = Color.parseColor("#E0E0E0")
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawRoundRect(summaryRackBtn, 10f, 10f, railPaint)
        canvas.drawText("RACK", summaryRackBtn.centerX(), summaryRackBtn.centerY() + 10f, textPaint)

        canvas.drawRoundRect(summaryMenuBtn, 10f, 10f, railPaint)
        canvas.drawText("MENU", summaryMenuBtn.centerX(), summaryMenuBtn.centerY() + 10f, textPaint)
    }

    private fun drawGame(canvas: Canvas) {
        val tablePxW = if (isPortrait) PhysicsConstants.TABLE_WIDTH.toFloat() * scale else PhysicsConstants.TABLE_LENGTH.toFloat() * scale
        val tablePxH = if (isPortrait) PhysicsConstants.TABLE_LENGTH.toFloat() * scale else PhysicsConstants.TABLE_WIDTH.toFloat() * scale

        canvas.drawRect(tableLeft, tableTop, tableLeft + tablePxW, tableTop + tablePxH, tableFillPaint)

        val headX1 = toScreenX(PhysicsConstants.TABLE_LENGTH * 0.25, 0.0)
        val headY1 = toScreenY(PhysicsConstants.TABLE_LENGTH * 0.25, 0.0)
        val headX2 = toScreenX(PhysicsConstants.TABLE_LENGTH * 0.25, PhysicsConstants.TABLE_WIDTH)
        val headY2 = toScreenY(PhysicsConstants.TABLE_LENGTH * 0.25, PhysicsConstants.TABLE_WIDTH)
        canvas.drawLine(headX1, headY1, headX2, headY2, subtleLinePaint)

        val footSx = toScreenX(PhysicsConstants.TABLE_LENGTH * 0.75, PhysicsConstants.TABLE_WIDTH * 0.5)
        val footSy = toScreenY(PhysicsConstants.TABLE_LENGTH * 0.75, PhysicsConstants.TABLE_WIDTH * 0.5)
        canvas.drawCircle(footSx, footSy, 4f, subtleLinePaint)

        canvas.drawRect(tableLeft, tableTop, tableLeft + tablePxW, tableTop + tablePxH, railPaint)

        for (p in engine.pockets) {
            val px = toScreenX(p.x, p.y)
            val py = toScreenY(p.x, p.y)
            val pr = (p.radius * scale).toFloat()
            canvas.drawCircle(px, py, pr, pocketPaint)
            canvas.drawCircle(px, py, pr, pocketRimPaint)
        }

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

        // Aiming line & cue stick
        if (isAiming && canPlayerShoot()) {
            val cb = engine.cueBall()
            val cbx = toScreenX(cb.pos.x, cb.pos.y)
            val cby = toScreenY(cb.pos.x, cb.pos.y)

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
        smallTextPaint.textAlign = Paint.Align.CENTER
        smallTextPaint.color = Color.parseColor("#E0E0E0")
        canvas.drawText("CENTER", centerSpinRect.centerX(), centerSpinRect.centerY() + 8f, smallTextPaint)

        // PAUSE button (top-right; inactive & dimmed while rewatching suggested move)
        val pauseDisabled = GameSession.isViewingBetterMove
        canvas.drawRoundRect(pauseRect, 8f, 8f, if (pauseDisabled) disabledRailPaint else railPaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = if (pauseDisabled) Color.parseColor("#444444") else Color.parseColor("#E0E0E0")
        canvas.drawText("PAUSE", pauseRect.centerX(), pauseRect.centerY() + 10f, textPaint)

        // Mode HUD
        drawModeHud(canvas)

        if (engine.cueBallInHand && !GameSession.isBotTurn) {
            textPaint.color = Color.parseColor("#E0E0E0")
            canvas.drawText("BALL IN HAND", width * 0.5f, 60f, textPaint)
        }
    }

    private fun drawModeHud(canvas: Canvas) {
        when (GameSession.gameMode) {
            GameMode.VS_BOT -> {
                val turnText = when {
                    GameSession.isBotThinking -> "BOT (${GameSession.botDifficulty.label}) THINKING..."
                    GameSession.isBotTurn -> "BOT TURN (${GameSession.botDifficulty.label})"
                    else -> "YOUR TURN"
                }
                smallTextPaint.textAlign = Paint.Align.LEFT
                smallTextPaint.color = Color.parseColor("#E0E0E0")
                canvas.drawText(turnText, 26f, 58f, smallTextPaint)
            }
            GameMode.RATING -> {
                if (GameSession.isEvaluatingMove) {
                    smallTextPaint.textAlign = Paint.Align.LEFT
                    smallTextPaint.color = Color.parseColor("#AAAAAA")
                    canvas.drawText("ANALYZING SHOT...", 26f, 58f, smallTextPaint)
                } else {
                    val eval = GameSession.lastEvaluation
                    if (eval != null) {
                        ratingBadgePaint.color = Color.parseColor(eval.rating.colorHex)
                        canvas.drawText(eval.rating.label, 26f, 54f, ratingBadgePaint)

                        smallTextPaint.textAlign = Paint.Align.LEFT
                        smallTextPaint.color = Color.parseColor("#CCCCCC")
                        val infoLine = if (eval.advice != null) "${eval.comment}  ${eval.advice}" else eval.comment
                        canvas.drawText(infoLine, 26f, 84f, smallTextPaint)

                        if (GameSession.isViewingBetterMove) {
                            canvas.drawRoundRect(repeatBotRect, 8f, 8f, railPaint)
                            smallTextPaint.textAlign = Paint.Align.CENTER
                            smallTextPaint.color = Color.WHITE
                            canvas.drawText("REPEAT", repeatBotRect.centerX(), repeatBotRect.centerY() + 8f, smallTextPaint)

                            canvas.drawRoundRect(returnBackRect, 8f, 8f, railPaint)
                            canvas.drawText("RETURN", returnBackRect.centerX(), returnBackRect.centerY() + 8f, smallTextPaint)
                        } else if (eval.isBadMove && eval.bestShot != null) {
                            canvas.drawRoundRect(showBetterRect, 8f, 8f, railPaint)
                            smallTextPaint.textAlign = Paint.Align.CENTER
                            smallTextPaint.color = Color.WHITE
                            canvas.drawText("SHOW BETTER MOVE", showBetterRect.centerX(), showBetterRect.centerY() + 8f, smallTextPaint)
                        }
                    } else {
                        smallTextPaint.textAlign = Paint.Align.LEFT
                        smallTextPaint.color = Color.parseColor("#888888")
                        canvas.drawText("RATING MODE — TAKE A SHOT", 26f, 58f, smallTextPaint)
                    }
                }
            }
            GameMode.BASIC -> Unit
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

    private fun canPlayerShoot(): Boolean {
        return engine.areAllBallsStopped() &&
            !engine.cueBallInHand &&
            !engine.isTableCleared() &&
            !GameSession.isBotTurn &&
            !GameSession.isBotThinking &&
            !GameSession.isViewingBetterMove &&
            !GameSession.isPauseMenuOpen
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (GameSession.currentScreen) {
            ScreenMode.MENU -> {
                if (event.action == MotionEvent.ACTION_UP) {
                    when {
                        playBtnRect.contains(x, y) -> {
                            GameSession.currentScreen = ScreenMode.MODE_SELECT
                            invalidate()
                        }
                        exitBtnRect.contains(x, y) -> onExitRequested()
                    }
                }
                return true
            }

            ScreenMode.MODE_SELECT -> {
                if (event.action == MotionEvent.ACTION_UP) {
                    when {
                        modalBtn1.contains(x, y) -> {
                            GameSession.currentScreen = ScreenMode.BOT_DIFFICULTY
                            invalidate()
                        }
                        modalBtn2.contains(x, y) -> {
                            GameSession.startNewGame(GameMode.RATING)
                            invalidate()
                        }
                        modalBtn3.contains(x, y) -> {
                            GameSession.startNewGame(GameMode.BASIC)
                            invalidate()
                        }
                        modalBtn4.contains(x, y) -> {
                            GameSession.currentScreen = ScreenMode.MENU
                            invalidate()
                        }
                    }
                }
                return true
            }

            ScreenMode.BOT_DIFFICULTY -> {
                if (event.action == MotionEvent.ACTION_UP) {
                    when {
                        modalBtn1.contains(x, y) -> {
                            GameSession.startNewGame(GameMode.VS_BOT, BotDifficulty.NOVICE)
                            invalidate()
                        }
                        modalBtn2.contains(x, y) -> {
                            GameSession.startNewGame(GameMode.VS_BOT, BotDifficulty.MEDIUM)
                            invalidate()
                        }
                        modalBtn3.contains(x, y) -> {
                            GameSession.startNewGame(GameMode.VS_BOT, BotDifficulty.PRO)
                            invalidate()
                        }
                        modalBtn4.contains(x, y) -> {
                            GameSession.currentScreen = ScreenMode.MODE_SELECT
                            invalidate()
                        }
                    }
                }
                return true
            }

            ScreenMode.SUMMARY -> return handleSummaryTouch(event, x, y)

            ScreenMode.GAME -> return handleGameTouch(event, x, y)
        }
    }

    private fun handleSummaryTouch(event: MotionEvent, x: Float, y: Float): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (summaryListRect.contains(x, y)) {
                    isScrollingSummary = true
                    lastTouchY = y
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (isScrollingSummary) {
                    val dy = lastTouchY - y
                    summaryScrollY += dy
                    lastTouchY = y
                    invalidate()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isScrollingSummary) {
                    isScrollingSummary = false
                    return true
                }
                when {
                    summaryRackBtn.contains(x, y) -> {
                        GameSession.startNewGame(GameSession.gameMode, GameSession.botDifficulty)
                        invalidate()
                    }
                    summaryMenuBtn.contains(x, y) -> {
                        GameSession.currentScreen = ScreenMode.MENU
                        invalidate()
                    }
                }
            }
        }
        return true
    }

    private fun handleGameTouch(event: MotionEvent, x: Float, y: Float): Boolean {
        // Handle Pause Modal touches first
        if (GameSession.isPauseMenuOpen) {
            if (event.action == MotionEvent.ACTION_UP) {
                when {
                    pauseMenuBtnRect.contains(x, y) -> {
                        GameSession.isPauseMenuOpen = false
                        GameSession.currentScreen = ScreenMode.MENU
                        invalidate()
                    }
                    pauseRackBtnRect.contains(x, y) -> {
                        GameSession.startNewGame(GameSession.gameMode, GameSession.botDifficulty)
                        invalidate()
                    }
                    !pauseModalRect.contains(x, y) -> {
                        // Tapping outside pause modal resumes game
                        GameSession.isPauseMenuOpen = false
                        lastFrameNanos = System.nanoTime()
                        invalidate()
                    }
                }
            }
            return true
        }

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                // PAUSE button (inactive while rewatching suggested move)
                if (pauseRect.contains(x, y)) {
                    if (!GameSession.isViewingBetterMove) {
                        GameSession.isPauseMenuOpen = true
                        isAiming = false
                        invalidate()
                    }
                    return true
                }

                if (centerSpinRect.contains(x, y)) {
                    GameSession.tipOffsetX = 0f
                    GameSession.tipOffsetY = 0f
                    invalidate()
                    return true
                }

                // Rating Mode overlay buttons
                if (GameSession.gameMode == GameMode.RATING) {
                    if (GameSession.isViewingBetterMove) {
                        if (repeatBotRect.contains(x, y)) {
                            playBotBetterMove()
                            return true
                        }
                        if (returnBackRect.contains(x, y)) {
                            returnFromBetterMove()
                            return true
                        }
                    } else if (GameSession.lastEvaluation?.isBadMove == true && showBetterRect.contains(x, y)) {
                        playBotBetterMove()
                        return true
                    }
                }

                val distSpin = hypot(x - spinWidgetCx, y - spinWidgetCy)
                if (distSpin <= spinWidgetRadius * 1.25f) {
                    isAdjustingSpin = true
                    updateSpinFromTouch(x, y)
                    return true
                }

                if (engine.cueBallInHand && !GameSession.isBotTurn) {
                    engine.placeCueBall(toTableX(x, y), toTableY(x, y))
                    return true
                }

                if (canPlayerShoot()) {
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
                if (engine.cueBallInHand && !GameSession.isBotTurn) {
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
                if (engine.cueBallInHand && !GameSession.isBotTurn) {
                    engine.confirmCueBallPlacement()
                    return true
                }
                if (isAiming) {
                    if (shotPower > 0.04f && canPlayerShoot()) {
                        GameSession.preShotSnapshot = engine.createSnapshot()
                        if (GameSession.gameMode == GameMode.RATING) {
                            GameSession.lastEvaluation = null
                        }
                        GameSession.lastShotWasPlayer = true
                        GameSession.shotInProgress = true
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
