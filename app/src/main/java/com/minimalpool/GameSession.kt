package com.minimalpool

import com.minimalpool.physics.PoolPhysicsEngine

enum class ScreenMode {
    MENU,
    GAME
}

/**
 * Process-level singleton holding the active game state so locking the phone,
 * rotating the screen, or switching apps never resets the pool table.
 */
object GameSession {
    val engine = PoolPhysicsEngine()
    var currentScreen: ScreenMode = ScreenMode.MENU
    var tipOffsetX: Float = 0f
    var tipOffsetY: Float = 0f
}
