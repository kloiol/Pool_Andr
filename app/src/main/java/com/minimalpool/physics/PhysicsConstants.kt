package com.minimalpool.physics

object PhysicsConstants {
    const val TABLE_LENGTH = 2.54
    const val TABLE_WIDTH = 1.27

    const val BALL_RADIUS = 0.028575
    const val BALL_MASS = 0.170
    const val BALL_INERTIA = 0.4 * BALL_MASS * BALL_RADIUS * BALL_RADIUS

    const val GRAVITY = 9.80665

    const val MU_SLIDING = 0.20
    const val MU_ROLLING = 0.016
    const val MU_SPINNING = 0.044

    const val E_BALL_BALL = 0.94
    const val MU_BALL_BALL = 0.06

    const val E_CUSHION = 0.80
    const val MU_CUSHION = 0.20
    const val CUSHION_HEIGHT = 1.4 * BALL_RADIUS

    const val CUE_MASS = 0.54
    const val E_CUE_TIP = 0.78
    const val MAX_CUE_SPEED = 4.2
    const val MAX_TIP_OFFSET_RATIO = 0.50

    const val CORNER_POCKET_RADIUS = 0.062
    const val SIDE_POCKET_RADIUS = 0.058

    const val VELOCITY_EPS = 0.0025
    const val SPIN_EPS = 0.05
    const val SLIP_EPS = 0.004

    const val FIXED_DT = 1.0 / 60.0
    const val SUBSTEPS = 16
}
