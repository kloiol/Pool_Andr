package com.minimalpool.physics

import kotlin.math.*

data class Pocket(val x: Double, val y: Double, val radius: Double)

data class TableSnapshot(
    val balls: List<Ball>,
    val cueBallInHand: Boolean
)

class PoolPhysicsEngine {

    val balls = mutableListOf<Ball>()
    val pockets = listOf(
        Pocket(0.0, 0.0, PhysicsConstants.CORNER_POCKET_RADIUS),
        Pocket(PhysicsConstants.TABLE_LENGTH, 0.0, PhysicsConstants.CORNER_POCKET_RADIUS),
        Pocket(0.0, PhysicsConstants.TABLE_WIDTH, PhysicsConstants.CORNER_POCKET_RADIUS),
        Pocket(PhysicsConstants.TABLE_LENGTH, PhysicsConstants.TABLE_WIDTH, PhysicsConstants.CORNER_POCKET_RADIUS),
        Pocket(PhysicsConstants.TABLE_LENGTH * 0.5, -0.012, PhysicsConstants.SIDE_POCKET_RADIUS),
        Pocket(PhysicsConstants.TABLE_LENGTH * 0.5, PhysicsConstants.TABLE_WIDTH + 0.012, PhysicsConstants.SIDE_POCKET_RADIUS)
    )

    var cueBallInHand: Boolean = false
        private set

    // Shot outcome tracking (reset on each strike)
    var lastShotPocketedObjectBalls: Int = 0
        private set
    var lastShotScratched: Boolean = false
        private set
    val lastShotPocketedIds = mutableListOf<Int>()

    // Fixed-timestep accumulator so live physics matches AI simulation bit-for-bit
    private var timeAccumulator = 0.0

    init {
        resetRack()
    }

    fun createSnapshot(): TableSnapshot {
        return TableSnapshot(
            balls = balls.map { it.deepCopy() },
            cueBallInHand = cueBallInHand
        )
    }

    fun restoreSnapshot(snapshot: TableSnapshot) {
        balls.clear()
        balls.addAll(snapshot.balls.map { it.deepCopy() })
        cueBallInHand = snapshot.cueBallInHand
        lastShotPocketedObjectBalls = 0
        lastShotScratched = false
        lastShotPocketedIds.clear()
        timeAccumulator = 0.0
    }

    fun cloneForSimulation(): PoolPhysicsEngine {
        val copy = PoolPhysicsEngine()
        copy.restoreSnapshot(createSnapshot())
        return copy
    }

    fun cueBall(): Ball = balls.first { it.isCueBall }

    fun areAllBallsStopped(): Boolean {
        return balls.all { it.isPocketed || it.state == MotionState.STATIONARY }
    }

    fun remainingObjectBalls(): Int {
        return balls.count { !it.isCueBall && !it.isPocketed }
    }

    fun isTableCleared(): Boolean {
        return remainingObjectBalls() == 0 && areAllBallsStopped()
    }

    fun resetRack() {
        balls.clear()
        cueBallInHand = false
        lastShotPocketedObjectBalls = 0
        lastShotScratched = false
        lastShotPocketedIds.clear()
        timeAccumulator = 0.0

        val L = PhysicsConstants.TABLE_LENGTH
        val W = PhysicsConstants.TABLE_WIDTH
        val R = PhysicsConstants.BALL_RADIUS

        balls.add(
            Ball(
                id = 0,
                isCueBall = true,
                isSolid = true,
                pos = Vec3(L * 0.25, W * 0.5, 0.0)
            )
        )

        val footX = L * 0.75
        val footY = W * 0.5
        val spacing = R * 2.004
        val rowDx = spacing * sqrt(3.0) * 0.5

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

    fun isValidCueBallPosition(x: Double, y: Double): Boolean {
        val R = PhysicsConstants.BALL_RADIUS
        if (x < R * 1.05 || x > PhysicsConstants.TABLE_LENGTH - R * 1.05) return false
        if (y < R * 1.05 || y > PhysicsConstants.TABLE_WIDTH - R * 1.05) return false
        for (b in balls) {
            if (!b.isCueBall && !b.isPocketed) {
                val dx = x - b.pos.x
                val dy = y - b.pos.y
                if (dx * dx + dy * dy < (2.05 * R) * (2.05 * R)) return false
            }
        }
        return true
    }

    fun placeCueBall(x: Double, y: Double) {
        val R = PhysicsConstants.BALL_RADIUS
        val clampedX = x.coerceIn(R * 1.05, PhysicsConstants.TABLE_LENGTH - R * 1.05)
        val clampedY = y.coerceIn(R * 1.05, PhysicsConstants.TABLE_WIDTH - R * 1.05)
        if (!isValidCueBallPosition(clampedX, clampedY)) return

        val cb = cueBall()
        cb.pos.set(clampedX, clampedY, 0.0)
        cb.stop()
        cb.isPocketed = false
    }

    fun confirmCueBallPlacement() {
        cueBallInHand = false
    }

    fun strikeCueBall(
        dirX: Double,
        dirY: Double,
        power: Double,
        tipOffsetX: Double,
        tipOffsetY: Double
    ) {
        if (!areAllBallsStopped() || cueBallInHand || isTableCleared()) return
        val cb = cueBall()
        if (cb.isPocketed) return

        val dirLen = hypot(dirX, dirY)
        if (dirLen < 1e-6) return
        val ux = dirX / dirLen
        val uy = dirY / dirLen

        lastShotPocketedObjectBalls = 0
        lastShotScratched = false
        lastShotPocketedIds.clear()
        timeAccumulator = 0.0

        val R = PhysicsConstants.BALL_RADIUS
        val m = PhysicsConstants.BALL_MASS
        val M = PhysicsConstants.CUE_MASS
        val I = PhysicsConstants.BALL_INERTIA
        val e = PhysicsConstants.E_CUE_TIP

        var a = tipOffsetX * PhysicsConstants.MAX_TIP_OFFSET_RATIO * R
        var b = tipOffsetY * PhysicsConstants.MAX_TIP_OFFSET_RATIO * R
        val offsetMag = hypot(a, b)
        val maxOffset = PhysicsConstants.MAX_TIP_OFFSET_RATIO * R
        if (offsetMag > maxOffset) {
            a *= maxOffset / offsetMag
            b *= maxOffset / offsetMag
        }

        val p = power.coerceIn(0.02, 1.0)
        val vCue = PhysicsConstants.MAX_CUE_SPEED * (0.08 + 0.92 * p * p)

        val denom = 1.0 + (m / M) + (5.0 / 2.0) * ((a * a + b * b) / (R * R))
        val J = (m * vCue * (1.0 + e)) / denom
        val v0 = J / m

        val squirtAngle = -0.025 * (a / R)
        val cosS = cos(squirtAngle)
        val sinS = sin(squirtAngle)
        val vx = v0 * (ux * cosS - uy * sinS)
        val vy = v0 * (ux * sinS + uy * cosS)

        cb.vel.set(vx, vy, 0.0)

        val rPerpX = -uy
        val rPerpY = ux

        val wx = (J * b / I) * rPerpX
        val wy = (J * b / I) * rPerpY
        val wz = -(J * a / I)

        cb.omega.set(wx, wy, wz)
        cb.state = MotionState.SLIDING
    }

    private fun stepFixedFrame() {
        val subDt = PhysicsConstants.FIXED_DT / PhysicsConstants.SUBSTEPS
        for (s in 0 until PhysicsConstants.SUBSTEPS) {
            integrateMotion(subDt)
            resolveCushionCollisions()
            resolveBallCollisions()
            checkPockets()
        }
    }

    /**
     * Exact headless simulation using identical fixed timestep and substeps as live gameplay.
     */
    fun simulateUntilStopped(maxSeconds: Double = 8.0) {
        var elapsed = 0.0
        while (!areAllBallsStopped() && elapsed < maxSeconds) {
            stepFixedFrame()
            elapsed += PhysicsConstants.FIXED_DT
        }
    }

    fun step(dt: Double) {
        val clampedDt = dt.coerceAtMost(0.05)
        timeAccumulator += clampedDt

        while (timeAccumulator >= PhysicsConstants.FIXED_DT) {
            stepFixedFrame()
            timeAccumulator -= PhysicsConstants.FIXED_DT
        }

        // If cue ball was pocketed and table is not cleared, enable ball-in-hand once stopped
        val cb = cueBall()
        if (cb.isPocketed && areAllBallsStopped() && !cueBallInHand && remainingObjectBalls() > 0) {
            cueBallInHand = true
            cb.isPocketed = false
            val L = PhysicsConstants.TABLE_LENGTH
            val W = PhysicsConstants.TABLE_WIDTH
            if (isValidCueBallPosition(L * 0.25, W * 0.5)) {
                cb.pos.set(L * 0.25, W * 0.5, 0.0)
            } else {
                cb.pos.set(L * 0.25, W * 0.25, 0.0)
            }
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

            b.pos.x += b.vel.x * dt
            b.pos.y += b.vel.y * dt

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

            val u = b.contactVelocity()
            val uMag = u.len2D()

            if (uMag > PhysicsConstants.SLIP_EPS) {
                b.state = MotionState.SLIDING
                val ux = u.x / uMag
                val uy = u.y / uMag

                val dv = muS * g * dt
                val dOmega = (2.5 * muS * g / R) * dt

                val maxSlipReduction = dv + R * dOmega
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

    private fun resolveCushionCollisions() {
        val R = PhysicsConstants.BALL_RADIUS
        val L = PhysicsConstants.TABLE_LENGTH
        val W = PhysicsConstants.TABLE_WIDTH

        for (b in balls) {
            if (b.isPocketed) continue
            if (isNearPocketMouth(b.pos.x, b.pos.y)) continue

            if (b.pos.x < R) {
                b.pos.x = R
                if (b.vel.x < 0.0) applyCushionImpulse(b, 1.0, 0.0)
            }
            if (b.pos.x > L - R) {
                b.pos.x = L - R
                if (b.vel.x > 0.0) applyCushionImpulse(b, -1.0, 0.0)
            }
            if (b.pos.y < R) {
                b.pos.y = R
                if (b.vel.y < 0.0) applyCushionImpulse(b, 0.0, 1.0)
            }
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

        val vn = b.vel.x * nx + b.vel.y * ny
        if (vn >= 0.0) return

        val jn = -(1.0 + e) * m * vn
        b.vel.x += (jn / m) * nx
        b.vel.y += (jn / m) * ny

        val tx = -ny
        val ty = nx

        val rz = PhysicsConstants.CUSHION_HEIGHT - R
        val rc = Vec3(-R * nx, -R * ny, rz)

        val vc = b.vel + b.omega.cross(rc)
        val vt = vc.x * tx + vc.y * ty

        val invMassT = (1.0 / m) + (R * R / I)
        val jtUnclamped = -vt / invMassT
        val maxJt = mu * jn
        val jt = jtUnclamped.coerceIn(-maxJt, maxJt)

        val jVec = Vec3(jt * tx, jt * ty, 0.0)
        b.vel.addScaledAssign(jVec, 1.0 / m)

        val totalJ = Vec3(jn * nx + jt * tx, jn * ny + jt * ty, 0.0)
        val dOmega = rc.cross(totalJ) / I
        b.omega.addAssign(dOmega)

        b.state = MotionState.SLIDING
    }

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

                val overlap = minDist - dist
                val corr = overlap * 0.501
                b1.pos.x -= nx * corr
                b1.pos.y -= ny * corr
                b2.pos.x += nx * corr
                b2.pos.y += ny * corr

                val rvx = b2.vel.x - b1.vel.x
                val rvy = b2.vel.y - b1.vel.y
                val vn = rvx * nx + rvy * ny
                if (vn >= 0.0) continue

                val jn = -(1.0 + e) * vn * (m * 0.5)
                b1.vel.x -= (jn / m) * nx
                b1.vel.y -= (jn / m) * ny
                b2.vel.x += (jn / m) * nx
                b2.vel.y += (jn / m) * ny

                val r1 = Vec3(R * nx, R * ny, 0.0)
                val r2 = Vec3(-R * nx, -R * ny, 0.0)
                val v1c = b1.vel + b1.omega.cross(r1)
                val v2c = b2.vel + b2.omega.cross(r2)
                val relC = v2c - v1c

                val relCn = relC.x * nx + relC.y * ny
                val slip = Vec3(relC.x - relCn * nx, relC.y - relCn * ny, relC.z)
                val slipMag = slip.len()

                if (slipMag > 1e-6) {
                    val tDir = slip / slipMag
                    val jtNoSlip = slipMag / (7.0 / m)
                    val jt = min(jtNoSlip, mu * jn)

                    val jTan = tDir * jt
                    b1.vel.x += jTan.x / m
                    b1.vel.y += jTan.y / m
                    b2.vel.x -= jTan.x / m
                    b2.vel.y -= jTan.y / m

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
                    if (b.isCueBall) {
                        lastShotScratched = true
                    } else {
                        lastShotPocketedObjectBalls++
                        lastShotPocketedIds.add(b.id)
                    }
                    break
                }
            }
        }
    }
}
