package com.minimalpool.physics

enum class MotionState {
    STATIONARY,
    SLIDING,
    ROLLING,
    SPINNING
}

data class Ball(
    val id: Int,
    val isCueBall: Boolean = false,
    val isSolid: Boolean = true,
    val pos: Vec3 = Vec3(),
    val vel: Vec3 = Vec3(),
    val omega: Vec3 = Vec3(),
    var isPocketed: Boolean = false,
    var state: MotionState = MotionState.STATIONARY
) {
    fun contactVelocity(): Vec3 {
        val r = PhysicsConstants.BALL_RADIUS
        return Vec3(
            vel.x - r * omega.y,
            vel.y + r * omega.x,
            0.0
        )
    }

    fun stop() {
        vel.set(0.0, 0.0, 0.0)
        omega.set(0.0, 0.0, 0.0)
        state = MotionState.STATIONARY
    }
}
