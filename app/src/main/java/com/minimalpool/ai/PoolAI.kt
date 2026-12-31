package com.minimalpool.ai

import com.minimalpool.physics.Ball
import com.minimalpool.physics.PhysicsConstants
import com.minimalpool.physics.Pocket
import com.minimalpool.physics.PoolPhysicsEngine
import com.minimalpool.physics.TableSnapshot
import kotlin.math.*
import kotlin.random.Random

enum class BotDifficulty(val label: String) {
    NOVICE("NOVICE"),
    MEDIUM("MEDIUM"),
    PRO("PRO")
}

enum class MoveRating(val label: String, val colorHex: String) {
    BEST("BEST", "#4CAF50"),
    GOOD("GOOD", "#8BC34A"),
    INACCURACY("INACCURACY", "#FFC107"),
    MISTAKE("MISTAKE", "#FF9800"),
    BLUNDER("BLUNDER", "#F44336")
}

data class ShotPlan(
    val dirX: Double,
    val dirY: Double,
    val power: Double,
    val tipOffsetX: Double,
    val tipOffsetY: Double,
    val ev: Double,
    val targetBallId: Int = -1,
    val description: String = ""
)

data class MoveEvaluation(
    val rating: MoveRating,
    val evLoss: Double,
    val comment: String,
    val advice: String?,
    val bestShot: ShotPlan?,
    val isBadMove: Boolean
)

/**
 * Combines candidate shot generation, analytical probability modeling,
 * and shallow game-tree positional scoring (diminishing-returns follow-up EV).
 */
object PoolAI {

    /**
     * Evaluates the best available shot from the given table snapshot.
     */
    fun findBestShot(snapshot: TableSnapshot): ShotPlan {
        val engine = PoolPhysicsEngine()
        engine.restoreSnapshot(snapshot)

        val cb = engine.cueBall()
        val objectBalls = engine.balls.filter { !it.isCueBall && !it.isPocketed }
        if (objectBalls.isEmpty()) {
            return ShotPlan(1.0, 0.0, 0.5, 0.0, 0.0, 0.0, -1, "No balls left")
        }

        // 1. Generate geometric potting candidates
        data class RawCandidate(
            val ball: Ball,
            val pocket: Pocket,
            val dirX: Double,
            val dirY: Double,
            val prob: Double,
            val distCueToObj: Double,
            val distObjToPocket: Double
        )

        val rawCandidates = mutableListOf<RawCandidate>()
        val R = PhysicsConstants.BALL_RADIUS

        for (b in objectBalls) {
            for (p in engine.pockets) {
                val dxOP = p.x - b.pos.x
                val dyOP = p.y - b.pos.y
                val distOP = hypot(dxOP, dyOP)
                if (distOP < 1e-4) continue
                val uxOP = dxOP / distOP
                val uyOP = dyOP / distOP

                // Ghost ball position
                val gx = b.pos.x - uxOP * (2.0 * R)
                val gy = b.pos.y - uyOP * (2.0 * R)

                val dxCG = gx - cb.pos.x
                val dyCG = gy - cb.pos.y
                val distCG = hypot(dxCG, dyCG)
                if (distCG < 1e-4) continue
                val uxCG = dxCG / distCG
                val uyCG = dyCG / distCG

                // Cut angle check: cos(theta) = dot(uCG, uOP)
                val cosCut = uxCG * uxOP + uyCG * uyOP
                if (cosCut < 0.22) continue // Cut > ~77 degrees is impractical

                // Path clearance check
                if (isPathBlocked(engine.balls, cb.pos.x, cb.pos.y, gx, gy, cb.id, b.id)) continue
                if (isPathBlocked(engine.balls, b.pos.x, b.pos.y, p.x, p.y, b.id, -1)) continue

                val prob = estimatePotProbability(cosCut, distCG, distOP)
                rawCandidates.add(RawCandidate(b, p, uxCG, uyCG, prob, distCG, distOP))
            }
        }

        // Keep top 8 most promising geometric shots to simulate
        val topCandidates = rawCandidates.sortedByDescending { it.prob }.take(8)

        var bestPlan: ShotPlan? = null
        val spinPresets = listOf(
            Pair(0.0, 0.0),   // center
            Pair(0.0, 0.45),  // follow
            Pair(0.0, -0.45)  // draw
        )

        for (cand in topCandidates) {
            val basePower = (0.38 + 0.14 * (cand.distCueToObj + cand.distObjToPocket)).coerceIn(0.35, 0.88)
            for ((sx, sy) in spinPresets) {
                val sim = engine.cloneForSimulation()
                sim.strikeCueBall(cand.dirX, cand.dirY, basePower, sx, sy)
                sim.simulateUntilStopped(6.0)

                val potted = sim.lastShotPocketedObjectBalls
                val scratched = sim.lastShotScratched

                val ev = if (scratched) {
                    -0.75
                } else if (potted > 0) {
                    val nextValue = evaluateTableValue(sim)
                    cand.prob * (0.65 + 0.35 * nextValue) - (1.0 - cand.prob) * 0.25
                } else {
                    // Missed in exact sim -> heavily penalize
                    -0.30
                }

                if (bestPlan == null || ev > bestPlan.ev) {
                    val spinLabel = when {
                        sy > 0.2 -> "with follow"
                        sy < -0.2 -> "with draw"
                        else -> "with center spin"
                    }
                    bestPlan = ShotPlan(
                        dirX = cand.dirX,
                        dirY = cand.dirY,
                        power = basePower,
                        tipOffsetX = sx,
                        tipOffsetY = sy,
                        ev = ev,
                        targetBallId = cand.ball.id,
                        description = "Pot ball #${cand.ball.id} $spinLabel"
                    )
                }
            }
        }

        // Fallback safety / contact shot if no clean pot exists
        if (bestPlan == null || bestPlan.ev < -0.15) {
            val nearest = objectBalls.minByOrNull { hypot(it.pos.x - cb.pos.x, it.pos.y - cb.pos.y) }!!
            val dx = nearest.pos.x - cb.pos.x
            val dy = nearest.pos.y - cb.pos.y
            val d = hypot(dx, dy).coerceAtLeast(1e-4)
            val safetyPlan = ShotPlan(
                dirX = dx / d,
                dirY = dy / d,
                power = 0.45,
                tipOffsetX = 0.0,
                tipOffsetY = 0.0,
                ev = 0.05,
                targetBallId = nearest.id,
                description = "Play safe off ball #${nearest.id}"
            )
            if (bestPlan == null || safetyPlan.ev > bestPlan.ev) {
                bestPlan = safetyPlan
            }
        }

        return bestPlan
    }

    /**
     * Generates a bot shot adjusted for the chosen difficulty level.
     */
    fun chooseBotShot(snapshot: TableSnapshot, difficulty: BotDifficulty): ShotPlan {
        val proShot = findBestShot(snapshot)
        return when (difficulty) {
            BotDifficulty.PRO -> proShot
            BotDifficulty.MEDIUM -> {
                val baseAngle = atan2(proShot.dirY, proShot.dirX)
                val noisyAngle = baseAngle + gaussianNoise(0.032) // ~1.8 deg std dev
                val noisyPower = (proShot.power + gaussianNoise(0.08)).coerceIn(0.25, 0.95)
                proShot.copy(
                    dirX = cos(noisyAngle),
                    dirY = sin(noisyAngle),
                    power = noisyPower
                )
            }
            BotDifficulty.NOVICE -> {
                // Novice barely aims: huge angle & power error
                val baseAngle = atan2(proShot.dirY, proShot.dirX)
                val noisyAngle = baseAngle + gaussianNoise(0.22) // ~12.5 deg std dev
                val noisyPower = (0.35 + Random.nextDouble() * 0.55).coerceIn(0.25, 0.95)
                proShot.copy(
                    dirX = cos(noisyAngle),
                    dirY = sin(noisyAngle),
                    power = noisyPower,
                    tipOffsetX = 0.0,
                    tipOffsetY = 0.0
                )
            }
        }
    }

    /**
     * Evaluates a player's completed shot in Rating Mode against the optimal EV.
     */
    fun evaluatePlayerMove(
        beforeSnapshot: TableSnapshot,
        afterEngine: PoolPhysicsEngine
    ): MoveEvaluation {
        val bestShot = findBestShot(beforeSnapshot)

        val potted = afterEngine.lastShotPocketedObjectBalls
        val scratched = afterEngine.lastShotScratched
        val nextTableVal = evaluateTableValue(afterEngine)

        val playedEv = when {
            scratched -> -0.80
            potted > 0 -> (0.65 + 0.35 * nextTableVal).coerceAtMost(1.0)
            else -> -0.10 + 0.15 * nextTableVal
        }

        val evLoss = (bestShot.ev - playedEv).coerceAtLeast(0.0)

        val rating = when {
            scratched -> MoveRating.BLUNDER
            evLoss <= 0.05 -> MoveRating.BEST
            evLoss <= 0.14 -> MoveRating.GOOD
            evLoss <= 0.28 -> MoveRating.INACCURACY
            evLoss <= 0.45 -> MoveRating.MISTAKE
            else -> MoveRating.BLUNDER
        }

        val isBad = rating == MoveRating.INACCURACY || rating == MoveRating.MISTAKE || rating == MoveRating.BLUNDER

        val comment = when (rating) {
            MoveRating.BEST -> if (potted > 0) "Clean pot with strong position." else "Smart positional play."
            MoveRating.GOOD -> if (potted > 0) "Solid pot, slightly tougher leave." else "Decent control."
            MoveRating.INACCURACY -> "Missed an easier high-percentage option."
            MoveRating.MISTAKE -> "Risky shot—left a poor table state."
            MoveRating.BLUNDER -> if (scratched) "Scratch! Gave up ball-in-hand." else "Major missed opportunity."
        }

        val advice = if (isBad) "Better: ${bestShot.description}" else null

        return MoveEvaluation(
            rating = rating,
            evLoss = evLoss,
            comment = comment,
            advice = advice,
            bestShot = bestShot,
            isBadMove = isBad
        )
    }

    /**
     * Scores a table state using diminishing-returns sum of top available shot probabilities.
     */
    private fun evaluateTableValue(engine: PoolPhysicsEngine): Double {
        val cb = engine.cueBall()
        if (cb.isPocketed) return 0.0
        val objectBalls = engine.balls.filter { !it.isCueBall && !it.isPocketed }
        if (objectBalls.isEmpty()) return 1.0

        val R = PhysicsConstants.BALL_RADIUS
        val probs = mutableListOf<Double>()

        for (b in objectBalls) {
            for (p in engine.pockets) {
                val dxOP = p.x - b.pos.x
                val dyOP = p.y - b.pos.y
                val distOP = hypot(dxOP, dyOP)
                if (distOP < 1e-4) continue
                val uxOP = dxOP / distOP
                val uyOP = dyOP / distOP

                val gx = b.pos.x - uxOP * (2.0 * R)
                val gy = b.pos.y - uyOP * (2.0 * R)
                val dxCG = gx - cb.pos.x
                val dyCG = gy - cb.pos.y
                val distCG = hypot(dxCG, dyCG)
                if (distCG < 1e-4) continue

                val cosCut = (dxCG / distCG) * uxOP + (dyCG / distCG) * uyOP
                if (cosCut < 0.25) continue

                if (isPathBlocked(engine.balls, cb.pos.x, cb.pos.y, gx, gy, cb.id, b.id)) continue
                if (isPathBlocked(engine.balls, b.pos.x, b.pos.y, p.x, p.y, b.id, -1)) continue

                probs.add(estimatePotProbability(cosCut, distCG, distOP))
            }
        }

        if (probs.isEmpty()) return 0.05
        probs.sortDescending()

        val weights = doubleArrayOf(0.55, 0.25, 0.12, 0.08)
        var score = 0.0
        for (i in 0 until min(probs.size, weights.size)) {
            score += weights[i] * probs[i]
        }
        return score.coerceIn(0.0, 1.0)
    }

    private fun estimatePotProbability(cosCut: Double, distCG: Double, distOP: Double): Double {
        val angleFactor = cosCut.coerceIn(0.0, 1.0).pow(1.4)
        val distFactor = exp(-0.32 * (distCG + distOP * 1.15))
        return (0.96 * angleFactor * distFactor).coerceIn(0.02, 0.96)
    }

    private fun isPathBlocked(
        balls: List<Ball>,
        x1: Double, y1: Double,
        x2: Double, y2: Double,
        ignoreId1: Int, ignoreId2: Int
    ): Boolean {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-8) return false

        val minClearance = PhysicsConstants.BALL_RADIUS * 2.02
        val minClearanceSq = minClearance * minClearance

        for (b in balls) {
            if (b.isPocketed || b.id == ignoreId1 || b.id == ignoreId2) continue
            val t = (((b.pos.x - x1) * dx + (b.pos.y - y1) * dy) / lenSq).coerceIn(0.0, 1.0)
            val px = x1 + t * dx
            val py = y1 + t * dy
            val distSq = (b.pos.x - px) * (b.pos.x - px) + (b.pos.y - py) * (b.pos.y - py)
            if (distSq < minClearanceSq) return true
        }
        return false
    }

    private fun gaussianNoise(stdDev: Double): Double {
        val u1 = Random.nextDouble().coerceAtLeast(1e-9)
        val u2 = Random.nextDouble()
        return sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2) * stdDev
    }
}
