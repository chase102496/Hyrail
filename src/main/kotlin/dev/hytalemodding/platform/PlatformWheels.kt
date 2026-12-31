package dev.hytalemodding.platform

import com.hypixel.hytale.component.*
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple
import com.hypixel.hytale.server.core.entity.entities.BlockEntity
import com.hypixel.hytale.server.core.modules.entity.DespawnComponent
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent
import com.hypixel.hytale.server.core.modules.entity.component.Intangible
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId
import com.hypixel.hytale.server.core.modules.time.TimeResource
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.roundToInt

const val WHEEL_MOUNT = "Metal_Gold_Pipe_Short" // the spoke a wheel sits on
private const val WHEEL_BLOCK = "Hyralium_Train_Wheel"
private val SPOKE_AXIS get() = Vector3d(0.0, 0.0, 1.0) // which way the unrotated spoke points
private val UP get() = Vector3d(0.0, 1.0, 0.0)
private val WHEEL_CENTER get() = Vector3d(0.0, 0.5, 0.0) // from the entity's origin, before scaling
private const val WHEEL_SCALE = 2.0f
private const val WHEEL_RADIUS = 0.75 // blocks, after scaling
private const val WHEEL_OFFSET = 0.75 // blocks from the spoke's center, along the spoke

/** [local] and [axle] are relative to the train, unrotated. The axle points away from the spoke. */
data class Wheel(val ref: Ref<EntityStore>, val local: Vector3d, val axle: Vector3d, var spin: Double = 0.0)

object PlatformWheels {
    // --- Private --- //

    /** A block the spoke can be stuck to: anything that is not air or another spoke. */
    private fun isBody(section: BlockSection, x: Int, y: Int, z: Int): Boolean {
        if (x !in 0 until BOUNDS || y !in 0 until BOUNDS || z !in 0 until BOUNDS) return false
        val id = BlockType.getAssetMap().getAsset(section.get(x, y, z))?.id ?: return false
        return section.get(x, y, z) != 0 && PlatformBlocks.baseId(id) != WHEEL_MOUNT
    }

    /** Spokes only lie sideways. The wheel goes on the end away from the train. */
    private fun outward(section: BlockSection, x: Int, y: Int, z: Int, offset: Vector3d): Vector3d {
        val rotated = RotationTuple.get(section.getRotationIndex(x, y, z)).rotatedVector(SPOKE_AXIS)
        var ax = rotated.x.roundToInt()
        var az = rotated.z.roundToInt()
        // If nothing is at either end but something is beside it, the spoke runs the other way
        if (!isBody(section, x + ax, y, z + az) && !isBody(section, x - ax, y, z - az) && (isBody(section, x + az, y, z + ax) || isBody(section, x - az, y, z - ax))) {
            ax = az.also { az = ax }
        }
        val isBodyInFront = isBody(section, x + ax, y, z + az)
        val isBodyBehind = isBody(section, x - ax, y, z - az)
        val isFlipped = if (isBodyInFront != isBodyBehind) isBodyInFront else offset.x * ax + offset.z * az < -0.1
        return Vector3d(ax.toDouble(), 0.0, az.toDouble()).mul(if (isFlipped) -1.0 else 1.0)
    }

    private fun spawn(grid: ChunkGrid, pivot: Vector3d, position: Vector3d, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>): MutableList<Wheel>? {
        val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return null
        val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return null
        val time = store.getResource(TimeResource.getResourceType())
        val wheels = mutableListOf<Wheel>()

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            val id = BlockType.getAssetMap().getAsset(section.get(x, y, z))?.id ?: continue
            if (PlatformBlocks.baseId(id) != WHEEL_MOUNT) continue
            val offset = Vector3d(x + 0.5, y + 0.5, z + 0.5).sub(pivot)
            val axle = outward(section, x, y, z, offset)
            val local = Vector3d(axle).mul(WHEEL_OFFSET).add(offset)

            val holder = BlockEntity.assembleDefaultBlockEntity(time, WHEEL_BLOCK, Vector3d(position))

            // Configure all components on the Holder BEFORE calling commands.addEntity
            holder.tryRemoveComponent(DespawnComponent.getComponentType()) // don't vanish
            holder.addComponent(NetworkId.getComponentType(), NetworkId(store.externalData.takeNextNetworkId()))
            holder.addComponent(EntityStore.REGISTRY.nonSerializedComponentType, NonSerialized.get())
            holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE)
            holder.putComponent(EntityScaleComponent.getComponentType(), EntityScaleComponent(WHEEL_SCALE))

            val ref = commands.addEntity(holder, AddReason.SPAWN)
            wheels.add(Wheel(ref, local, axle))
        }
        return wheels
    }

    // --- Public --- //

    fun refresh(route: PlatformMotion.Route, commands: CommandBuffer<EntityStore>) {
        val grid = route.grid ?: return
        val wheels = route.wheels ?: return
        val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return
        val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return

        var mounts = 0
        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            if (BlockType.getAssetMap().getAsset(section.get(x, y, z))?.id?.let { PlatformBlocks.baseId(it) } == WHEEL_MOUNT) mounts++
        }
        if (mounts == wheels.size) return

        wheels.forEach { if (it.ref.isValid) commands.removeEntity(it.ref, RemoveReason.REMOVE) }
        route.wheels = null // update() builds them again
    }

    fun despawnAll(route: PlatformMotion.Route, store: Store<EntityStore>) {
        route.wheels?.forEach { if (it.ref.isValid) store.removeEntity(it.ref, RemoveReason.REMOVE) }
    }

    fun update(route: PlatformMotion.Route, rotation: Rotation3f, position: Vector3d, moved: Double, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>) {
        val grid = route.grid ?: return
        val wheels = route.wheels ?: spawn(grid, route.pivot, position, store, commands)?.also { route.wheels = it } ?: return

        val rollingAxis = UP.cross(Vector3d(route.velocity.x, 0.0, route.velocity.z))

        for (wheel in wheels) {
            if (!wheel.ref.isValid) continue
            val transform = store.getComponent(wheel.ref, TransformComponent.getComponentType()) ?: continue

            // Wheels on opposite sides turn opposite ways about their own axles
            val axle = Vector3d(wheel.axle).orient(rotation)
            val direction = if (axle.dot(rollingAxis) < 0.0) -1.0 else 1.0
            wheel.spin += direction * moved / WHEEL_RADIUS

            // The model lies flat, so stand it up on the axle
            val heading = atan2(axle.x, axle.z)
            val isEndWheel = route.baseYaw?.let {
                val travel = rotation.yaw().toDouble() + it
                abs(axle.x * sin(travel) + axle.z * cos(travel)) > 0.7 * hypot(axle.x, axle.z)
            } == true

            // A front or rear wheel faces along the track, so it tilts with the slope and does not roll.
            // A side wheel is written so that only its pitch changes as it rolls.
            val pitch = if (isEndWheel) PI / 2 - asin(axle.y.coerceIn(-1.0, 1.0)) else PI / 2 - wheel.spin
            val yaw = if (isEndWheel) heading else heading + PI / 2
            val roll = if (isEndWheel) 0.0 else PI / 2
            val turn = Quaterniond().rotateY(yaw).rotateX(pitch).rotateZ(roll)

            val hub = Vector3d(wheel.local).orient(rotation).add(position)
            val toCenter = turn.transform(WHEEL_CENTER.mul(WHEEL_SCALE.toDouble()))

            transform.position.set(hub.sub(toCenter))
            transform.rotation.set(pitch.toFloat(), yaw.toFloat(), roll.toFloat())
        }
    }
}
