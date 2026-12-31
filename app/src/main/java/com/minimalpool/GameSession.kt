package com.minimalpool

import com.minimalpool.ai.BotDifficulty
import com.minimalpool.ai.MoveEvaluation
import com.minimalpool.physics.PoolPhysicsEngine
import com.minimalpool.physics.TableSnapshot

enum class ScreenMode {
    MENU,
    MODE_SELECT,
    BOT_DIFFICULTY,
    GAME
}

enum class GameMode(val label: String) {
    BASIC("BASIC"),
    VS_BOT("VS BOT"),
    RATING("RATING")
}

object GameSession {
    val engine = PoolPhysicsEngine()
    var currentScreen: ScreenMode = ScreenMode.MENU
    var gameMode: GameMode = GameMode.BASIC
    var botDifficulty: BotDifficulty = BotDifficulty.MEDIUM

    var tipOffsetX: Float = 0f
    var tipOffsetY: Float = 0f

    // VS Bot state
    var isBotTurn: Boolean = false
    var isBotThinking: Boolean = false

    // Rating Mode state
    var preShotSnapshot: TableSnapshot? = null
    var postShotSnapshot: TableSnapshot? = null
    var lastEvaluation: MoveEvaluation? = null
    var isEvaluatingMove: Boolean = false
    var isViewingBetterMove: Boolean = false
    var shotInProgress: Boolean = false

    fun startNewGame(mode: GameMode, difficulty: BotDifficulty = botDifficulty) {
        gameMode = mode
        botDifficulty = difficulty
        engine.resetRack()
        tipOffsetX = 0f
        tipOffsetY = 0f
        isBotTurn = false
        isBotThinking = false
        preShotSnapshot = null
        postShotSnapshot = null
        lastEvaluation = null
        isEvaluatingMove = false
        isViewingBetterMove = false
        shotInProgress = false
        currentScreen = ScreenMode.GAME
    }
}
