package com.minimalpool.physics

/**
 * Regulation 9-foot billiard table & ball parameters grounded in
 * Alciatore, Shepard, Marlow, Mathavan, and Kim billiards physics models.
 */
object PhysicsConstants {
    // Playing surface dimensions (meters): 100 in x 50 in
    const val TABLE_LENGTH = 2.54
    const val TABLE_WIDTH = 1.27

    // Regulation pool ball
    const val BALL_RADIUS = 0.028575           // 2.25 in diameter
    const val BALL_MASS = 0.170                // kg
    const val BALL_INERTIA = 0.4 * BALL_MASS * BALL_RADIUS * BALL_RADIUS // (2/5) m R^2

    // Gravity
    const val GRAVITY = 9.80665

    // Cloth friction coefficients
    const val MU_SLIDING = 0.20                // Ball-cloth sliding friction
    const val MU_ROLLING = 0.016               // Ball-cloth rolling resistance
    const val MU_SPINNING = 0.044              // Ball-cloth vertical spin (pivoting) friction

    // Ball-ball collision parameters (Mathavan / Kim / Peskin)
    const val E_BALL_BALL = 0.94               // Coefficient of restitution
    const val MU_BALL_BALL = 0.06              // Ball-ball sliding friction (causes throw)

    // Cushion collision parameters
    const val E_CUSHION = 0.80                 // Cushion restitution
    const val MU_CUSHION = 0.20                // Cushion tangential friction (English response)
    const val CUSHION_HEIGHT = 1.4 * BALL_RADIUS // Standard 7/5 R rail nose height

    // Cue parameters
    const val CUE_MASS = 0.54                  // kg (~19 oz)
    const val E_CUE_TIP = 0.78                 // Tip-ball restitution
    const val MAX_CUE_SPEED = 4.2              // m/s (strong break speed)
    const val MAX_TIP_OFFSET_RATIO = 0.50      // Max offset as fraction of R (miscue limit ~0.5R)

    // Pockets
    const val CORNER_POCKET_RADIUS = 0.062     // m
    const val SIDE_POCKET_RADIUS = 0.058       // m

    // Simulation thresholds
    const val VELOCITY_EPS = 0.0025            // m/s
    const val SPIN_EPS = 0.05                  // rad/s
    const val SLIP_EPS = 0.004                 // m/s
    const val SUBSTEPS = 16
}
