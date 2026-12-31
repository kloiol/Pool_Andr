package com.minimalpool

import com.minimalpool.ai.BotDifficulty
import com.minimalpool.ai.MoveEvaluation
import com.minimalpool.ai.RecordedMove
import com.minimalpool.physics.PoolPhysicsEngine
import com.minimalpool.physics.TableSnapshot

enum class ScreenMode {
    MENU,
    MODE_SELECT,
    BOT_DIFFICULTY,
    GAME,
    SUMMARY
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

    // Pause menu overlay state
    var isPauseMenuOpen: Boolean = false

    // VS Bot state
    var isBotTurn: Boolean = false
    var isBotThinking: Boolean = false

    // Rating & Statistics state
    var preShotSnapshot: TableSnapshot? = null
    var postShotSnapshot: TableSnapshot? = null
    var lastEvaluation: MoveEvaluation? = null
    var isEvaluatingMove: Boolean = false
    var isViewingBetterMove: Boolean = false
    var shotInProgress: Boolean = false
    var lastShotWasPlayer: Boolean = false

    // Recorded player moves for the End-of-Game Summary screen
    val moveHistory = mutableListOf<RecordedMove>()

    fun startNewGame(mode: GameMode, difficulty: BotDifficulty = botDifficulty) {
        gameMode = mode
        botDifficulty = difficulty
        engine.resetRack()
        tipOffsetX = 0f
        tipOffsetY = 0f
        isPauseMenuOpen = false
        isBotTurn = false
        isBotThinking = false
        preShotSnapshot = null
        postShotSnapshot = null
        lastEvaluation = null
        isEvaluatingMove = false
        isViewingBetterMove = false
        shotInProgress = false
        lastShotWasPlayer = false
        moveHistory.clear()
        currentScreen = ScreenMode.GAME
    }
}
