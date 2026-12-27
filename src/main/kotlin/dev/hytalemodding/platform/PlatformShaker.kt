package dev.hytalemodding.platform

import org.joml.Vector3d
import kotlin.math.sin

private const val SHAKE_SIZE = 0.1 // blocks

class PlatformShaker(private var time: Double = 0.0, private val offset: Vector3d = Vector3d()) {
    // --- Public --- //

    /** Call before moving, to get the true position back. */
    fun remove(position: Vector3d) {
        position.sub(offset)
    }

    /** Call after moving. */
    fun apply(position: Vector3d, dt: Double, strength: Double) {
        time += dt
        // Mismatched speeds so it doesn't look like a repeating circle
        offset.set(sin(time * 23.0), sin(time * 31.0), sin(time * 17.0)).mul(SHAKE_SIZE * strength)
        position.add(offset)
    }

    fun copy(): PlatformShaker = PlatformShaker(time, Vector3d(offset))
}