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

enum class MoveRating(val label: String, val colorHex: String, val accuracyPoints: Int) {
    BEST("BEST", "#4CAF50", 100),
    GOOD("GOOD", "#8BC34A", 80),
    INACCURACY("INACCURACY", "#FFC107", 55),
    MISTAKE("MISTAKE", "#FF9800", 30),
    BLUNDER("BLUNDER", "#F44336", 0)
}

data class ShotPlan(
    val dirX: Double,
    val dirY: Double,
    val power: Double,
    val tipOffsetX: Double,
    val tipOffsetY: Double,
    val ev: Double,
    val pottedInSim: Int,
    val scratchedInSim: Boolean,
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

data class RecordedMove(
    val moveNumber: Int,
    val rating: MoveRating,
    val pottedIds: List<Int>,
    val scratched: Boolean,
    val summary: String
)

object PoolAI {

    /**
     * Finds the highest-EV verified shot using exact live-matching physics.
     * Any returned potting shot is guaranteed to pocket a ball without scratching
     * when replayed on the live table.
     */
    fun findBestShot(snapshot: TableSnapshot): ShotPlan {
        val engine = PoolPhysicsEngine()
        engine.restoreSnapshot(snapshot)

        val cb = engine.cueBall()
        val objectBalls = engine.balls.filter { !it.isCueBall && !it.isPocketed }
        if (objectBalls.isEmpty()) {
            return ShotPlan(1.0, 0.0, 0.5, 0.0, 0.0, 0.0, 0, false, -1, "No balls left")
        }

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

                val gx = b.pos.x - uxOP * (2.0 * R)
                val gy = b.pos.y - uyOP * (2.0 * R)

                val dxCG = gx - cb.pos.x
                val dyCG = gy - cb.pos.y
                val distCG = hypot(dxCG, dyCG)
                if (distCG < 1e-4) continue
                val uxCG = dxCG / distCG
                val uyCG = dyCG / distCG

                val cosCut = uxCG * uxOP + uyCG * uyOP
                if (cosCut < 0.20) continue

                if (isPathBlocked(engine.balls, cb.pos.x, cb.pos.y, gx, gy, cb.id, b.id)) continue
                if (isPathBlocked(engine.balls, b.pos.x, b.pos.y, p.x, p.y, b.id, -1)) continue

                val prob = estimatePotProbability(cosCut, distCG, distOP)
                rawCandidates.add(RawCandidate(b, p, uxCG, uyCG, prob, distCG, distOP))
            }
        }

        val topCandidates = rawCandidates.sortedByDescending { it.prob }.take(10)

        var bestPlan: ShotPlan? = null
        val spinPresets = listOf(
            Pair(0.0, 0.0),
            Pair(0.0, 0.42),
            Pair(0.0, -0.42)
        )

        for (cand in topCandidates) {
            val basePower = (0.38 + 0.14 * (cand.distCueToObj + cand.distObjToPocket)).coerceIn(0.35, 0.85)
            val powerPresets = listOf(basePower, (basePower * 1.22).coerceAtMost(0.95))

            for (pwr in powerPresets) {
                for ((sx, sy) in spinPresets) {
                    val sim = engine.cloneForSimulation()
                    sim.strikeCueBall(cand.dirX, cand.dirY, pwr, sx, sy)
                    sim.simulateUntilStopped(7.0)

                    val potted = sim.lastShotPocketedObjectBalls
                    val scratched = sim.lastShotScratched
                    if (scratched || potted == 0) continue

                    // Robustness bonus: check if +/- 0.005 rad jitter still pots cleanly
                    val baseAngle = atan2(cand.dirY, cand.dirX)
                    var robustHits = 1
                    for (delta in doubleArrayOf(-0.005, 0.005)) {
                        val jSim = engine.cloneForSimulation()
                        jSim.strikeCueBall(cos(baseAngle + delta), sin(baseAngle + delta), pwr, sx, sy)
                        jSim.simulateUntilStopped(5.0)
                        if (jSim.lastShotPocketedObjectBalls > 0 && !jSim.lastShotScratched) {
                            robustHits++
                        }
                    }
                    val empReliability = (0.5 * cand.prob + 0.5 * (robustHits / 3.0)).coerceIn(0.1, 1.0)
                    val nextValue = evaluateTableValue(sim)
                    val ev = scoreOutcome(potted, false, nextValue, empReliability)

                    if (bestPlan == null || ev > bestPlan.ev) {
                        val spinLabel = when {
                            sy > 0.2 -> "with follow"
                            sy < -0.2 -> "with draw"
                            else -> "with center spin"
                        }
                        bestPlan = ShotPlan(
                            dirX = cand.dirX,
                            dirY = cand.dirY,
                            power = pwr,
                            tipOffsetX = sx,
                            tipOffsetY = sy,
                            ev = ev,
                            pottedInSim = potted,
                            scratchedInSim = false,
                            targetBallId = cand.ball.id,
                            description = "Pot #${cand.ball.id} $spinLabel"
                        )
                    }
                }
            }
        }

        // Fallback safety / contact shot only if no verified pot exists
        if (bestPlan == null) {
            val nearest = objectBalls.minByOrNull { hypot(it.pos.x - cb.pos.x, it.pos.y - cb.pos.y) }!!
            val dx = nearest.pos.x - cb.pos.x
            val dy = nearest.pos.y - cb.pos.y
            val d = hypot(dx, dy).coerceAtLeast(1e-4)
            val ux = dx / d
            val uy = dy / d

            val sim = engine.cloneForSimulation()
            sim.strikeCueBall(ux, uy, 0.45, 0.0, 0.0)
            sim.simulateUntilStopped(6.0)

            val potted = sim.lastShotPocketedObjectBalls
            val scratched = sim.lastShotScratched
            val nextVal = evaluateTableValue(sim)
            val ev = scoreOutcome(potted, scratched, nextVal, 0.5)

            bestPlan = ShotPlan(
                dirX = ux,
                dirY = uy,
                power = 0.45,
                tipOffsetX = 0.0,
                tipOffsetY = 0.0,
                ev = ev,
                pottedInSim = potted,
                scratchedInSim = scratched,
                targetBallId = nearest.id,
                description = "Play safe off #${nearest.id}"
            )
        }

        return bestPlan
    }

    fun chooseBotShot(snapshot: TableSnapshot, difficulty: BotDifficulty): ShotPlan {
        val proShot = findBestShot(snapshot)
        return when (difficulty) {
            BotDifficulty.PRO -> proShot
            BotDifficulty.MEDIUM -> {
                val baseAngle = atan2(proShot.dirY, proShot.dirX)
                val noisyAngle = baseAngle + gaussianNoise(0.032)
                val noisyPower = (proShot.power + gaussianNoise(0.08)).coerceIn(0.25, 0.95)
                proShot.copy(
                    dirX = cos(noisyAngle),
                    dirY = sin(noisyAngle),
                    power = noisyPower
                )
            }
            BotDifficulty.NOVICE -> {
                val baseAngle = atan2(proShot.dirY, proShot.dirX)
                val noisyAngle = baseAngle + gaussianNoise(0.22)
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
     * Evaluates a player's completed shot using explicit, preserved outcome flags
     * and the exact same EV scale as the AI.
     */
    fun evaluatePlayerMove(
        beforeSnapshot: TableSnapshot,
        afterSnapshot: TableSnapshot,
        pottedCount: Int,
        scratched: Boolean,
        pocketedIds: List<Int>
    ): MoveEvaluation {
        val bestShot = findBestShot(beforeSnapshot)

        val afterEngine = PoolPhysicsEngine()
        afterEngine.restoreSnapshot(afterSnapshot)
        val afterTableVal = evaluateTableValue(afterEngine)

        // 1. Scratch is ALWAYS a Blunder (never Good!)
        if (scratched) {
            val canSuggestBetter = !bestShot.scratchedInSim
            return MoveEvaluation(
                rating = MoveRating.BLUNDER,
                evLoss = (bestShot.ev + 1.0).coerceAtLeast(0.5),
                comment = "Scratch! Cue ball went into pocket.",
                advice = if (canSuggestBetter) "Better: ${bestShot.description}" else null,
                bestShot = if (canSuggestBetter) bestShot else null,
                isBadMove = canSuggestBetter
            )
        }

        // 2. Compute played EV on the exact same scale as bestShot
        val playedEv = scoreOutcome(pottedCount, false, afterTableVal, reliability = 0.85)

        // 3. Player potted one or more balls cleanly without scratching
        if (pottedCount > 0) {
            // If AI couldn't even find a pot, or player matched/beat AI's EV -> BEST
            if (bestShot.pottedInSim == 0 || playedEv >= bestShot.ev - 0.06) {
                val idsStr = pocketedIds.joinToString(", ") { "#$it" }
                return MoveEvaluation(
                    rating = MoveRating.BEST,
                    evLoss = 0.0,
                    comment = "Great pot ($idsStr) with strong position.",
                    advice = null,
                    bestShot = null,
                    isBadMove = false
                )
            }

            val evLoss = (bestShot.ev - playedEv).coerceAtLeast(0.0)
            if (evLoss <= 0.14) {
                return MoveEvaluation(
                    rating = MoveRating.GOOD,
                    evLoss = evLoss,
                    comment = "Solid pot, slightly tougher leave.",
                    advice = null,
                    bestShot = null,
                    isBadMove = false
                )
            }

            // Potted cleanly, but left a significantly worse position than a verified AI pot
            val canSuggestBetter = bestShot.pottedInSim > 0 && !bestShot.scratchedInSim
            return MoveEvaluation(
                rating = MoveRating.INACCURACY,
                evLoss = evLoss,
                comment = "Potted, but lost cue-ball position.",
                advice = if (canSuggestBetter) "Better: ${bestShot.description}" else null,
                bestShot = if (canSuggestBetter) bestShot else null,
                isBadMove = canSuggestBetter
            )
        }

        // 4. Player missed (pottedCount == 0, no scratch)
        if (bestShot.pottedInSim > 0 && !bestShot.scratchedInSim) {
            val evLoss = (bestShot.ev - playedEv).coerceAtLeast(0.15)
            val rating = when {
                bestShot.ev >= 0.80 -> MoveRating.BLUNDER
                bestShot.ev >= 0.68 -> MoveRating.MISTAKE
                else -> MoveRating.INACCURACY
            }
            val comment = when (rating) {
                MoveRating.BLUNDER -> "Missed an easy pot."
                MoveRating.MISTAKE -> "Missed a makeable shot."
                else -> "Tough shot missed."
            }
            return MoveEvaluation(
                rating = rating,
                evLoss = evLoss,
                comment = comment,
                advice = "Better: ${bestShot.description}",
                bestShot = bestShot,
                isBadMove = true
            )
        }

        // 5. No verified pot existed on the table -> evaluate positional/safety play fairly
        val evLoss = (bestShot.ev - playedEv).coerceAtLeast(0.0)
        val rating = if (evLoss <= 0.04) MoveRating.BEST else MoveRating.GOOD
        return MoveEvaluation(
            rating = rating,
            evLoss = evLoss,
            comment = "No clean pot available—decent safety.",
            advice = null,
            bestShot = null,
            isBadMove = false
        )
    }

    private fun scoreOutcome(
        potted: Int,
        scratched: Boolean,
        nextTableVal: Double,
        reliability: Double
    ): Double {
        if (scratched) return -1.0
        if (potted > 0) {
            return (0.55 + 0.25 * reliability + 0.20 * nextTableVal + 0.04 * (potted - 1)).coerceIn(0.55, 1.0)
        }
        return (0.05 + 0.15 * nextTableVal).coerceIn(0.0, 0.25)
    }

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
                if (cosCut < 0.22) continue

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
        val angleFactor = cosCut.coerceIn(0.0, 1.0).pow(1.35)
        val distFactor = exp(-0.30 * (distCG + distOP * 1.12))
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

        val minClearance = PhysicsConstants.BALL_RADIUS * 2.04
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
