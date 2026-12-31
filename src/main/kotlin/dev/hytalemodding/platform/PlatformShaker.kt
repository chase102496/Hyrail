package dev.hytalemodding.platform

import org.joml.Vector3d
import kotlin.math.sin

private const val SHAKE_SIZE = 0.1 // blocks

class PlatformShaker(private val offset: Vector3d = Vector3d()) {
    // --- Public --- //

    /** Call before moving, to get the true position back. */
    fun remove(position: Vector3d) {
        position.sub(offset)
    }

    /** Call after moving. Timed by one shared clock, so coupled cars and chains bounce together. */
    fun apply(position: Vector3d, strength: Double) {
        val time = System.nanoTime() * 1e-9 * 0.5
        // Mismatched speeds so it doesn't look like a repeating circle
        offset.set(sin(time * 23.0), sin(time * 31.0), sin(time * 17.0)).mul(SHAKE_SIZE * strength)
        position.add(offset)
    }

    /** How far the last apply moved things. */
    fun current(): Vector3d = Vector3d(offset)

    fun copy(): PlatformShaker = PlatformShaker(Vector3d(offset))
}
