package com.minimalpool.physics

import kotlin.math.sqrt

data class Vec3(
    var x: Double = 0.0,
    var y: Double = 0.0,
    var z: Double = 0.0
) {
    fun copyOf(): Vec3 = Vec3(x, y, z)

    fun set(nx: Double, ny: Double, nz: Double) {
        x = nx; y = ny; z = nz
    }

    fun set(other: Vec3) {
        x = other.x; y = other.y; z = other.z
    }

    operator fun plus(o: Vec3): Vec3 = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3): Vec3 = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double): Vec3 = Vec3(x * s, y * s, z * s)
    operator fun div(s: Double): Vec3 = Vec3(x / s, y / s, z / s)

    fun addAssign(o: Vec3) {
        x += o.x; y += o.y; z += o.z
    }

    fun addScaledAssign(o: Vec3, s: Double) {
        x += o.x * s; y += o.y * s; z += o.z * s
    }

    fun scaleAssign(s: Double) {
        x *= s; y *= s; z *= s
    }

    fun dot(o: Vec3): Double = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lenSq(): Double = x * x + y * y + z * z
    fun len(): Double = sqrt(lenSq())
    fun len2D(): Double = sqrt(x * x + y * y)

    fun normalized(): Vec3 {
        val l = len()
        return if (l > 1e-12) Vec3(x / l, y / l, z / l) else Vec3()
    }
}
