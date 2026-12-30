package com.minimalpool.physics

import kotlin.math.*

data class Pocket(val x: Double, val y: Double, val radius: Double)

/**
 * High-fidelity 2D-table / 3D-spin billiards physics engine.
 * Implements:
 * - Cue strike with tip offset (English, draw, follow) and deflection
 * - Sliding vs. rolling cloth friction with automatic state transitions
 * - Independent vertical spin (English) decay
 * - Frictional ball-ball collisions with Collision-Induced Throw (CIT) & Spin-Induced Throw (SIT)
 * - Cushion collisions with restitution, tangential friction, and spin-angle coupling
 */
class PoolPhysicsEngine {

    val balls = mutableListOf<Ball>()
    val pockets = listOf(
        // 4 Corner pockets
        Pocket(0.0, 0.0, PhysicsConstants.CORNER_POCKET_RADIUS),
        Pocket(PhysicsConstants.TABLE_LENGTH, 0.0, PhysicsConstants.CORNER_POCKET_RADIUS),
        Pocket(0.0, PhysicsConstants.TABLE_WIDTH, PhysicsConstants.CORNER_POCKET_RADIUS),
        Pocket(PhysicsConstants.TABLE_LENGTH, PhysicsConstants.TABLE_WIDTH, PhysicsConstants.CORNER_POCKET_RADIUS),
        // 2 Side pockets
        Pocket(PhysicsConstants.TABLE_LENGTH * 0.5, -0.012, PhysicsConstants.SIDE_POCKET_RADIUS),
        Pocket(PhysicsConstants.TABLE_LENGTH * 0.5, PhysicsConstants.TABLE_WIDTH + 0.012, PhysicsConstants.SIDE_POCKET_RADIUS)
    )

    var cueBallInHand: Boolean = false
        private set

    init {
        resetRack()
    }

    fun cueBall(): Ball = balls.first { it.isCueBall }

    fun areAllBallsStopped(): Boolean {
        return balls.all { it.isPocketed || it.state == MotionState.STATIONARY }
    }

    fun resetRack() {
        balls.clear()
        cueBallInHand = false

        val L = PhysicsConstants.TABLE_LENGTH
        val W = PhysicsConstants.TABLE_WIDTH
        val R = PhysicsConstants.BALL_RADIUS

        // Cue ball at head spot (1/4 table length)
        balls.add(
            Ball(
                id = 0,
                isCueBall = true,
                isSolid = true,
                pos = Vec3(L * 0.25, W * 0.5, 0.0)
            )
        )

        // Standard 15-ball triangle rack at foot spot (3/4 table length)
        val footX = L * 0.75
        val footY = W * 0.5
        val spacing = R * 2.004 // tiny gap to prevent initial overlap
        val rowDx = spacing * sqrt(3.0) * 0.5

        // Standard 8-ball rack order (8 in center, alternating solids/stripes)
        val rackIds = intArrayOf(
            1,
            9, 2,
            3, 8, 10,
            11, 4, 12, 5,
            6, 13, 14, 7, 15
        )

        var idx = 0
        for (row in 0 until 5) {
            val x = footX + row * rowDx
            val startY = footY - row * spacing * 0.5
            for (col in 0..row) {
                val id = rackIds[idx++]
                val y = startY + col * spacing
                balls.add(
                    Ball(
                        id = id,
                        isCueBall = false,
                        isSolid = id <= 8,
                        pos = Vec3(x, y, 0.0)
                    )
                )
            }
        }
    }

    /**
     * Place cue ball during ball-in-hand, ensuring no overlap with other balls or rails.
     */
    fun placeCueBall(x: Double, y: Double) {
        val R = PhysicsConstants.BALL_RADIUS
        val clampedX = x.coerceIn(R * 1.05, PhysicsConstants.TABLE_LENGTH - R * 1.05)
        val clampedY = y.coerceIn(R * 1.05, PhysicsConstants.TABLE_WIDTH - R * 1.05)

        // Check overlap with active object balls
        for (b in balls) {
            if (!b.isCueBall && !b.isPocketed) {
                val dx = clampedX - b.pos.x
                val dy = clampedY - b.pos.y
                if (dx * dx + dy * dy < (2.02 * R) * (2.02 * R)) {
                    return
                }
            }
        }

        val cb = cueBall()
        cb.pos.set(clampedX, clampedY, 0.0)
        cb.stop()
        cb.isPocketed = false
    }

    fun confirmCueBallPlacement() {
        cueBallInHand = false
    }

    /**
     * Strike the cue ball using realistic tip-offset physics (Alciatore / Marlow).
     * @param dirX, dirY Unit direction of the cue stick on the table plane.
     * @param power Normalized shot power in [0.0, 1.0].
     * @param tipOffsetX Normalized horizontal offset in [-1.0, 1.0] (right = +1, left = -1).
     * @param tipOffsetY Normalized vertical offset in [-1.0, 1.0] (top/follow = +1, bottom/draw = -1).
     */
    fun strikeCueBall(
        dirX: Double,
        dirY: Double,
        power: Double,
        tipOffsetX: Double,
        tipOffsetY: Double
    ) {
        if (!areAllBallsStopped() || cueBallInHand) return
        val cb = cueBall()
        if (cb.isPocketed) return

        val dirLen = hypot(dirX, dirY)
        if (dirLen < 1e-6) return
        val ux = dirX / dirLen
        val uy = dirY / dirLen

        val R = PhysicsConstants.BALL_RADIUS
        val m = PhysicsConstants.BALL_MASS
        val M = PhysicsConstants.CUE_MASS
        val I = PhysicsConstants.BALL_INERTIA
        val e = PhysicsConstants.E_CUE_TIP

        // Clamp tip offset within miscue circle (radius = MAX_TIP_OFFSET_RATIO * R)
        var a = tipOffsetX * PhysicsConstants.MAX_TIP_OFFSET_RATIO * R
        var b = tipOffsetY * PhysicsConstants.MAX_TIP_OFFSET_RATIO * R
        val offsetMag = hypot(a, b)
        val maxOffset = PhysicsConstants.MAX_TIP_OFFSET_RATIO * R
        if (offsetMag > maxOffset) {
            a *= maxOffset / offsetMag
            b *= maxOffset / offsetMag
        }

        // Cue speed mapped nonlinearly for finer touch on soft shots
        val p = power.coerceIn(0.02, 1.0)
        val vCue = PhysicsConstants.MAX_CUE_SPEED * (0.08 + 0.92 * p * p)

        // Impulse magnitude J (Marlow / Alciatore formula accounting for eccentric hit)
        val denom = 1.0 + (m / M) + (5.0 / 2.0) * ((a * a + b * b) / (R * R))
        val J = (m * vCue * (1.0 + e)) / denom

        // Initial linear speed of cue ball
        val v0 = J / m

        // Small realistic squirt (cue ball deflection opposite to horizontal English)
        val squirtAngle = -0.025 * (a / R)
        val cosS = cos(squirtAngle)
        val sinS = sin(squirtAngle)
        val vx = v0 * (ux * cosS - uy * sinS)
        val vy = v0 * (ux * sinS + uy * cosS)

        cb.vel.set(vx, vy, 0.0)

        // Angular velocity induced by eccentric impulse:
        // In cue frame (forward = u, right = r_perp = (-uy, ux), up = z):
        // Top/bottom spin (b > 0 -> topspin -> omega along -r_perp? Let's verify right-hand rule):
        // Contact point relative to center: r_c = -sqrt(R^2-a^2-b^2)*u + a*r_perp + b*z
        // Impulse vector: F_J = J * u
        // Torque impulse: L = r_c x F_J = (a*r_perp + b*z) x (J*u)
        // Since r_perp x u = -z, and z x u = r_perp:
        // L = J * b * r_perp - J * a * z
        // Let's double check:
        // If u = (1, 0, 0), r_perp = (0, 1, 0), z = (0, 0, 1):
        // r_perp x u = (0,1,0) x (1,0,0) = (0,0,-1) = -z.
        // z x u = (0,0,1) x (1,0,0) = (0,1,0) = r_perp.
        // For topspin (b > 0), L = +J*b*(0,1,0) => wy > 0.
        // Check contact velocity: u_c = (vx - R*wy, vy + R*wx). When vx > 0 and wy = vx/R, u_c = 0 (pure roll!).
        // Matches!
        val rPerpX = -uy
        val rPerpY = ux

        val wx = (J * b / I) * rPerpX
        val wy = (J * b / I) * rPerpY
        val wz = -(J * a / I)

        cb.omega.set(wx, wy, wz)
        cb.state = MotionState.SLIDING
    }

    /**
     * Advance the physics simulation by dt seconds using sub-stepping.
     */
    fun step(dt: Double) {
        val clampedDt = dt.coerceAtMost(0.05)
        val subDt = clampedDt / PhysicsConstants.SUBSTEPS

        for (s in 0 until PhysicsConstants.SUBSTEPS) {
            integrateMotion(subDt)
            resolveCushionCollisions()
            resolveBallCollisions()
            checkPockets()
        }

        // If cue ball was pocketed and all balls have stopped, enable ball-in-hand
        val cb = cueBall()
        if (cb.isPocketed && areAllBallsStopped() && !cueBallInHand) {
            cueBallInHand = true
            cb.isPocketed = false
            cb.pos.set(PhysicsConstants.TABLE_LENGTH * 0.25, PhysicsConstants.TABLE_WIDTH * 0.5, 0.0)
            cb.stop()
        }
    }

    private fun integrateMotion(dt: Double) {
        val R = PhysicsConstants.BALL_RADIUS
        val g = PhysicsConstants.GRAVITY
        val muS = PhysicsConstants.MU_SLIDING
        val muR = PhysicsConstants.MU_ROLLING
        val muSp = PhysicsConstants.MU_SPINNING

        for (b in balls) {
            if (b.isPocketed || b.state == MotionState.STATIONARY) continue

            // 1. Advance position
            b.pos.x += b.vel.x * dt
            b.pos.y += b.vel.y * dt

            // 2. Vertical spin (English) decay via pivoting friction
            if (abs(b.omega.z) > PhysicsConstants.SPIN_EPS) {
                val dwz = (2.5 * muSp * g / R) * dt
                if (abs(b.omega.z) <= dwz) {
                    b.omega.z = 0.0
                } else {
                    b.omega.z -= sign(b.omega.z) * dwz
                }
            } else {
                b.omega.z = 0.0
            }

            // 3. Sliding vs Rolling cloth friction
            val u = b.contactVelocity()
            val uMag = u.len2D()

            if (uMag > PhysicsConstants.SLIP_EPS) {
                b.state = MotionState.SLIDING
                val ux = u.x / uMag
                val uy = u.y / uMag

                // Linear acceleration from sliding friction: a = -mu_s * g * u_hat
                val dv = muS * g * dt
                // Angular acceleration: alpha = (5 / (2*R)) * mu_s * g * (uy, -ux, 0)
                // Because torque = (0, 0, -R) x (-mu_s*m*g*(ux, uy, 0)) = mu_s*m*g*R * (-uy, ux, 0)
                // Wait: (0,0,-R) x (-ux, -uy, 0) = ( (-R)*(-uy) - 0, 0 - (-R)*(-ux), 0 ) = (-R*uy, R*ux, 0)?
                // Let's verify cross product: a x b = (ay*bz - az*by, az*bx - ax*bz, ax*by - ay*bx)
                // a = (0, 0, -R), b = (-ux, -uy, 0)
                // x: 0*0 - (-R)*(-uy) = -R*uy
                // y: (-R)*(-ux) - 0*0 = +R*ux
                // Check: if sliding forward with no spin, u = (+1, 0), so ux=1, uy=0.
                // alpha_y = + (5/(2R)) * mu_s * g * (+1) > 0 => wy increases toward vx/R! Correct!
                val dOmega = (2.5 * muS * g / R) * dt

                // Prevent overshooting pure rolling in a single substep
                val maxSlipReduction = dv + R * dOmega // = 3.5 * mu_s * g * dt
                if (uMag <= maxSlipReduction) {
                    val scale = uMag / maxSlipReduction
                    b.vel.x -= ux * dv * scale
                    b.vel.y -= uy * dv * scale
                    b.omega.x = -b.vel.y / R
                    b.omega.y = b.vel.x / R
                    b.state = MotionState.ROLLING
                } else {
                    b.vel.x -= ux * dv
                    b.vel.y -= uy * dv
                    b.omega.x -= uy * dOmega
                    b.omega.y += ux * dOmega
                }
            } else {
                // Pure rolling
                val speed = b.vel.len2D()
                if (speed > PhysicsConstants.VELOCITY_EPS) {
                    b.state = MotionState.ROLLING
                    val decel = muR * g * dt
                    if (speed <= decel) {
                        b.vel.set(0.0, 0.0, 0.0)
                        b.omega.x = 0.0
                        b.omega.y = 0.0
                    } else {
                        val factor = (speed - decel) / speed
                        b.vel.x *= factor
                        b.vel.y *= factor
                        b.omega.x = -b.vel.y / R
                        b.omega.y = b.vel.x / R
                    }
                } else {
                    b.vel.set(0.0, 0.0, 0.0)
                    b.omega.x = 0.0
                    b.omega.y = 0.0
                    if (abs(b.omega.z) > PhysicsConstants.SPIN_EPS) {
                        b.state = MotionState.SPINNING
                    } else {
                        b.stop()
                    }
                }
            }
        }
    }

    /**
     * Cushion collision with restitution and tangential friction (spin-angle coupling).
     */
    private fun resolveCushionCollisions() {
        val R = PhysicsConstants.BALL_RADIUS
        val L = PhysicsConstants.TABLE_LENGTH
        val W = PhysicsConstants.TABLE_WIDTH

        for (b in balls) {
            if (b.isPocketed) continue
            if (isNearPocketMouth(b.pos.x, b.pos.y)) continue

            // Left rail (x = 0, normal = +x)
            if (b.pos.x < R) {
                b.pos.x = R
                if (b.vel.x < 0.0) applyCushionImpulse(b, 1.0, 0.0)
            }
            // Right rail (x = L, normal = -x)
            if (b.pos.x > L - R) {
                b.pos.x = L - R
                if (b.vel.x > 0.0) applyCushionImpulse(b, -1.0, 0.0)
            }
            // Top rail (y = 0, normal = +y)
            if (b.pos.y < R) {
                b.pos.y = R
                if (b.vel.y < 0.0) applyCushionImpulse(b, 0.0, 1.0)
            }
            // Bottom rail (y = W, normal = -y)
            if (b.pos.y > W - R) {
                b.pos.y = W - R
                if (b.vel.y > 0.0) applyCushionImpulse(b, 0.0, -1.0)
            }
        }
    }

    private fun applyCushionImpulse(b: Ball, nx: Double, ny: Double) {
        val R = PhysicsConstants.BALL_RADIUS
        val m = PhysicsConstants.BALL_MASS
        val I = PhysicsConstants.BALL_INERTIA
        val e = PhysicsConstants.E_CUSHION
        val mu = PhysicsConstants.MU_CUSHION

        // Normal velocity component (negative when approaching rail)
        val vn = b.vel.x * nx + b.vel.y * ny
        if (vn >= 0.0) return

        // Normal impulse
        val jn = -(1.0 + e) * m * vn
        b.vel.x += (jn / m) * nx
        b.vel.y += (jn / m) * ny

        // Tangent unit vector along rail: t = (-ny, nx, 0)
        val tx = -ny
        val ty = nx

        // Contact point relative to ball center: r_c = (-R*nx, -R*ny, h - R)
        val rz = PhysicsConstants.CUSHION_HEIGHT - R
        val rc = Vec3(-R * nx, -R * ny, rz)

        // Tangential velocity at contact point: v_c = v + omega x r_c
        val vc = b.vel + b.omega.cross(rc)
        val vt = vc.x * tx + vc.y * ty

        // Effective tangential mass accounting for rotation
        val invMassT = (1.0 / m) + (R * R / I)
        val jtUnclamped = -vt / invMassT
        val maxJt = mu * jn
        val jt = jtUnclamped.coerceIn(-maxJt, maxJt)

        // Apply tangential impulse
        val jVec = Vec3(jt * tx, jt * ty, 0.0)
        b.vel.addScaledAssign(jVec, 1.0 / m)

        // Apply torque impulse from both normal (due to cushion height) and tangential impulses
        val totalJ = Vec3(jn * nx + jt * tx, jn * ny + jt * ty, 0.0)
        val dOmega = rc.cross(totalJ) / I
        b.omega.addAssign(dOmega)

        b.state = MotionState.SLIDING
    }

    /**
     * Ball-ball collision with restitution, Coulomb friction (throw), and spin transfer.
     */
    private fun resolveBallCollisions() {
        val R = PhysicsConstants.BALL_RADIUS
        val minDist = 2.0 * R
        val minDistSq = minDist * minDist
        val m = PhysicsConstants.BALL_MASS
        val I = PhysicsConstants.BALL_INERTIA
        val e = PhysicsConstants.E_BALL_BALL
        val mu = PhysicsConstants.MU_BALL_BALL

        val n = balls.size
        for (i in 0 until n) {
            val b1 = balls[i]
            if (b1.isPocketed) continue
            for (j in i + 1 until n) {
                val b2 = balls[j]
                if (b2.isPocketed) continue

                val dx = b2.pos.x - b1.pos.x
                val dy = b2.pos.y - b1.pos.y
                val distSq = dx * dx + dy * dy
                if (distSq >= minDistSq || distSq < 1e-12) continue

                val dist = sqrt(distSq)
                val nx = dx / dist
                val ny = dy / dist

                // 1. Positional correction (prevent overlap)
                val overlap = minDist - dist
                val corr = overlap * 0.501
                b1.pos.x -= nx * corr
                b1.pos.y -= ny * corr
                b2.pos.x += nx * corr
                b2.pos.y += ny * corr

                // 2. Relative velocity along normal (from b1 to b2)
                val rvx = b2.vel.x - b1.vel.x
                val rvy = b2.vel.y - b1.vel.y
                val vn = rvx * nx + rvy * ny
                if (vn >= 0.0) continue

                // Normal impulse
                val jn = -(1.0 + e) * vn * (m * 0.5)
                b1.vel.x -= (jn / m) * nx
                b1.vel.y -= (jn / m) * ny
                b2.vel.x += (jn / m) * nx
                b2.vel.y += (jn / m) * ny

                // 3. Tangential friction impulse (Collision-Induced & Spin-Induced Throw)
                val r1 = Vec3(R * nx, R * ny, 0.0)
                val r2 = Vec3(-R * nx, -R * ny, 0.0)
                val v1c = b1.vel + b1.omega.cross(r1)
                val v2c = b2.vel + b2.omega.cross(r2)
                val relC = v2c - v1c

                // Project out normal component to get tangential slip vector at contact patch
                val relCn = relC.x * nx + relC.y * ny
                val slip = Vec3(relC.x - relCn * nx, relC.y - relCn * ny, relC.z)
                val slipMag = slip.len()

                if (slipMag > 1e-6) {
                    val tDir = slip / slipMag
                    // Effective tangential mass for two equal spheres: 2/m + 2*R^2/I = 7/m
                    val jtNoSlip = slipMag / (7.0 / m)
                    val jt = min(jtNoSlip, mu * jn)

                    val jTan = tDir * jt
                    // Apply horizontal components to linear velocity
                    b1.vel.x += jTan.x / m
                    b1.vel.y += jTan.y / m
                    b2.vel.x -= jTan.x / m
                    b2.vel.y -= jTan.y / m

                    // Apply full 3D torque impulse to both balls' angular velocities
                    b1.omega.addAssign(r1.cross(jTan) / I)
                    b2.omega.addAssign(r2.cross(jTan * -1.0) / I)
                }

                b1.state = MotionState.SLIDING
                b2.state = MotionState.SLIDING
            }
        }
    }

    private fun isNearPocketMouth(x: Double, y: Double): Boolean {
        for (p in pockets) {
            val dx = x - p.x
            val dy = y - p.y
            val mouthR = p.radius * 1.15
            if (dx * dx + dy * dy < mouthR * mouthR) return true
        }
        return false
    }

    private fun checkPockets() {
        for (b in balls) {
            if (b.isPocketed) continue
            for (p in pockets) {
                val dx = b.pos.x - p.x
                val dy = b.pos.y - p.y
                if (dx * dx + dy * dy < p.radius * p.radius) {
                    b.isPocketed = true
                    b.stop()
                    break
                }
            }
        }
    }
}
