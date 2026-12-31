package dev.hytalemodding.platform

import com.hypixel.hytale.component.*
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.entity.entities.BlockEntity
import com.hypixel.hytale.server.core.modules.entity.DespawnComponent
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent
import com.hypixel.hytale.server.core.modules.entity.component.Intangible
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId
import com.hypixel.hytale.server.core.modules.time.TimeResource
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import org.joml.Vector3d

private const val CHAIN_BLOCK = "Deco_Iron_Chains_Vertical" // one block long, standing up
private const val END_GAP = 0.25 // space between a car and the chain
private const val LINK_GAP = 0.25 // space between two links
private const val LINK = 1.0 // length of one chain block
private const val LINKS = 2 // always the same, so links are never respawned mid-drive
const val COUPLE_GAP = 2 * LINK + LINK_GAP + 2 * END_GAP // open space between two cars
private const val DEFAULT_HALF = 2.0 // used until a car's blocks are known

/** How far a car reaches from its center along the track, and where the chain hooks on. */
data class CarEnds(val front: Double, val back: Double, val hookFront: Double, val hookBack: Double, val hookHeight: Double)

object PlatformChain {
    fun ends(route: PlatformMotion.Route): CarEnds {
        if (route.cells.isEmpty()) return CarEnds(DEFAULT_HALF, DEFAULT_HALF, DEFAULT_HALF, DEFAULT_HALF, 0.5)
        val base = (route.baseYaw ?: 0f).toDouble()
        val forward = Vector3d(-sin(base), 0.0, -cos(base))
        fun along(cell: Vector3d) = cell.x * forward.x + cell.z * forward.z

        // Chains hook onto the lowest blocks down the middle of the car
        val middle = route.cells.filter { abs(it.x * forward.z - it.z * forward.x) < 0.6 }.ifEmpty { route.cells }
        val height = middle.minOf { it.y }
        val bottom = middle.filter { it.y - height < 0.1 }

        return CarEnds(
            front = route.cells.maxOf { along(it) } + 0.5,
            back = 0.5 - route.cells.minOf { along(it) },
            hookFront = bottom.maxOf { along(it) } + 0.5,
            hookBack = 0.5 - bottom.minOf { along(it) },
            hookHeight = height,
        )
    }

    /** Distance between the centers of two coupled cars. */
    fun spacing(ahead: PlatformMotion.Route, behind: PlatformMotion.Route): Double = ends(ahead).back + ends(behind).front + COUPLE_GAP

    fun despawn(route: PlatformMotion.Route, commands: CommandBuffer<EntityStore>) {
        route.chain.forEach { if (it.isValid) commands.removeEntity(it, RemoveReason.REMOVE) }
        route.chain.clear()
    }

    fun despawn(route: PlatformMotion.Route, store: Store<EntityStore>) {
        route.chain.forEach { if (it.isValid) store.removeEntity(it, RemoveReason.REMOVE) }
        route.chain.clear()
    }

    /** The way this car drives, before the train's rotation is applied. */
    fun forward(route: PlatformMotion.Route): Vector3d {
        val base = (route.baseYaw ?: 0f).toDouble()
        return Vector3d(-sin(base), 0.0, -cos(base))
    }

    /** A point on a car, tilted and turned with it. */
    private fun hook(route: PlatformMotion.Route, along: Double, height: Double, rotation: Rotation3f, position: Vector3d): Vector3d =
        forward(route).mul(along).add(0.0, height, 0.0).orient(rotation).add(position)

    /** Height of the track halfway between the two cars. */
    private fun trackMiddle(trail: List<Vector3d>): Double? {
        var left = (1 until trail.size).sumOf { trail[it - 1].distance(trail[it]) } / 2
        for (i in 1 until trail.size) {
            val length = trail[i - 1].distance(trail[i])
            if (length >= left && length > 0.0) return trail[i - 1].y + (trail[i].y - trail[i - 1].y) * left / length
            left -= length
        }
        return null
    }

    /** Hangs the chain between this follower and the car ahead. */
    fun update(
        route: PlatformMotion.Route, position: Vector3d, rotation: Rotation3f,
        ahead: PlatformMotion.Route, leadPosition: Vector3d, leadRotation: Rotation3f,
        shake: Vector3d, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>,
    ) {
        val own = ends(route)
        val lead = ends(ahead)
        val start = hook(route, own.hookFront, own.hookHeight, rotation, position)
        val end = hook(ahead, -lead.hookBack, lead.hookHeight, leadRotation, leadPosition)

        val line = Vector3d(end).sub(start)
        if (line.lengthSquared() < 1e-6) return
        line.normalize()
        val middle = Vector3d(start).add(end).mul(0.5)
        // Over the top of a slope a straight line would dip into the track, so ride up with it
        trackMiddle(route.trail)?.let { middle.y = maxOf(middle.y, it + own.hookHeight) }

        middle.add(shake)

        // A chain looks the same both ways round. Pointing it upward keeps the tilt within what the game can draw
        val up = if (line.y < 0.0) Vector3d(line).negate() else line
        val rotationOfLink = Rotation3f((PI / 2 - asin(up.y.coerceIn(-1.0, 1.0))).toFloat(), atan2(up.x, up.z).toFloat(), 0f)
        // The game draws these centered on their position, so place each by its middle
        fun place(i: Int) = Vector3d(line).mul((i - (LINKS - 1) / 2.0) * (LINK + LINK_GAP)).add(middle)

        if (route.chain.size != LINKS || route.chain.any { !it.isValid }) {
            despawn(route, commands)
            val time = store.getResource(TimeResource.getResourceType())
            repeat(LINKS) { i ->
                val holder = BlockEntity.assembleDefaultBlockEntity(time, CHAIN_BLOCK, place(i))
                holder.getComponent(TransformComponent.getComponentType())?.rotation?.set(rotationOfLink.pitch(), rotationOfLink.yaw(), 0f)
                holder.tryRemoveComponent(DespawnComponent.getComponentType())
                holder.addComponent(NetworkId.getComponentType(), NetworkId(store.externalData.takeNextNetworkId()))
                holder.addComponent(EntityStore.REGISTRY.nonSerializedComponentType, NonSerialized.get())
                holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE)
                holder.putComponent(EntityScaleComponent.getComponentType(), EntityScaleComponent(1f))
                route.chain.add(commands.addEntity(holder, AddReason.SPAWN))
            }
            return
        }

        route.chain.forEachIndexed { i, ref ->
            val transform = store.getComponent(ref, TransformComponent.getComponentType()) ?: return@forEachIndexed
            transform.position.set(place(i))
            transform.rotation.set(rotationOfLink.pitch(), rotationOfLink.yaw(), 0f)
        }
    }
}
