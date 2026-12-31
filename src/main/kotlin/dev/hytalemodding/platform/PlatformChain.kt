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
private const val COUPLE_GAP = 2 * LINK + LINK_GAP + 2 * END_GAP // open space between two cars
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

    /** Stretches the chain from this follower to the car ahead, adding or removing links to fit. */
    fun update(route: PlatformMotion.Route, position: Vector3d, ahead: PlatformMotion.Route, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>) {
        val leadPosition = ahead.truePosition ?: return
        val flat = Vector3d(leadPosition.x - position.x, 0.0, leadPosition.z - position.z)
        if (flat.lengthSquared() < 1e-4) return
        flat.normalize()

        val own = ends(route)
        val lead = ends(ahead)
        // Where the two cars' faces are
        val start = Vector3d(flat).mul(own.hookFront).add(position).add(0.0, own.hookHeight, 0.0)
        val end = Vector3d(flat).mul(-lead.hookBack).add(leadPosition).add(0.0, lead.hookHeight, 0.0)

        val line = Vector3d(end).sub(start)
        val length = line.length()
        if (length < 1e-3) return
        line.div(length)
        val middle = Vector3d(start).add(end).mul(0.5)

        val count = ((length - LINK_GAP + 0.1) / (LINK + LINK_GAP)).toInt().coerceIn(1, 32)
        if (route.chain.size != count || route.chain.any { !it.isValid }) {
            despawn(route, commands)
            val time = store.getResource(TimeResource.getResourceType())
            repeat(count) {
                val holder = BlockEntity.assembleDefaultBlockEntity(time, CHAIN_BLOCK, Vector3d(start))
                holder.tryRemoveComponent(DespawnComponent.getComponentType())
                holder.addComponent(NetworkId.getComponentType(), NetworkId(store.externalData.takeNextNetworkId()))
                holder.addComponent(EntityStore.REGISTRY.nonSerializedComponentType, NonSerialized.get())
                holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE)
                holder.putComponent(EntityScaleComponent.getComponentType(), EntityScaleComponent(1f))
                route.chain.add(commands.addEntity(holder, AddReason.SPAWN))
            }
            return // they can be moved from the next tick
        }

        val rotation = Rotation3f((PI / 2 - asin(line.y.coerceIn(-1.0, 1.0))).toFloat(), atan2(line.x, line.z).toFloat(), 0f)
        route.chain.forEachIndexed { i, ref ->
            val transform = store.getComponent(ref, TransformComponent.getComponentType()) ?: return@forEachIndexed
            // The game draws these centered on their position, so place each by its middle
            transform.position.set(line).mul((i - (count - 1) / 2.0) * (LINK + LINK_GAP)).add(middle)
            transform.rotation.set(rotation.pitch(), rotation.yaw(), rotation.roll())
        }
    }
}
