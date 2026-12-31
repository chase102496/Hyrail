package dev.hytalemodding.platform

import com.hypixel.hytale.component.*
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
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
import org.joml.Vector3d
import kotlin.math.PI

const val WHEEL_MOUNT = "Metal_Gold_Pipe_Large"
private val WHEEL_BLOCK get() = "Furniture_Human_Ruins_Stool" // !Rune_Thrift, Furniture_Human_Ruins_Table, Furniture_Human_Ruins_Stool, Furniture_Goblin_Table
private val WHEEL_CENTER get() = Vector3d(0.0, 0.5, 0.0) //Vector3d(-0.5, 1.5, -0.5) * 1.0 Scale 2x2 Table | X = Forward/Back, Y = In/Out, Z = Up/Down
private val WHEEL_SCALE get() = 2.0f
private val WHEEL_RADIUS get() = 1.5
data class Wheel(val ref: Ref<EntityStore>, val local: Vector3d, val side: Float)

object PlatformWheels {
    // --- Private --- //

    private fun despawn(wheel: Wheel, store: Store<EntityStore>) {
        val store = store
        if (!wheel.ref.isValid) return
        store.removeEntity(wheel.ref, RemoveReason.REMOVE)
    }

    private fun spawn(
        grid: ChunkGrid,
        pivot: Vector3d,
        base: Float,
        position: Vector3d,
        store: Store<EntityStore>,
        commands: CommandBuffer<EntityStore>
    ): MutableList<Wheel>? {
        val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return null
        val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return null
        val time = store.getResource(TimeResource.getResourceType())
        val wheels = mutableListOf<Wheel>()

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            val id = BlockType.getAssetMap().getAsset(section.get(x, y, z))?.id ?: continue
            if (PlatformBlocks.baseId(id) != WHEEL_MOUNT) continue // exact: the chimney id starts the same
            val right = Vector3d(1.0, 0.0, 0.0).rotateY(base.toDouble())
            val offset = Vector3d(x + 0.5, y + 0.5, z + 0.5).sub(pivot)
            val side = if (offset.dot(right) < -0.1) -1f else 1f
            val local = right.mul(side.toDouble()).add(offset)

            val holder = BlockEntity.assembleDefaultBlockEntity(time, WHEEL_BLOCK, Vector3d(position))

            // Configure all components on the Holder BEFORE calling commands.addEntity
            holder.tryRemoveComponent(DespawnComponent.getComponentType()) // don't vanish
            holder.addComponent(NetworkId.getComponentType(), NetworkId(store.externalData.takeNextNetworkId()))
            holder.addComponent(EntityStore.REGISTRY.nonSerializedComponentType, NonSerialized.get())
            holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE)
            holder.putComponent(EntityScaleComponent.getComponentType(), EntityScaleComponent(WHEEL_SCALE))

            val ref = commands.addEntity(holder, AddReason.SPAWN)
            wheels.add(Wheel(ref, local, side))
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
        val store = store
        val wheels = route.wheels
        wheels ?: return

        for (wheel in wheels) {
            despawn(wheel, store)
        }
    }

    fun update(route: PlatformMotion.Route, rotation: Rotation3f, position: Vector3d, moved: Double, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>) {
        val grid = route.grid ?: return
        val base = route.baseYaw ?: return
        val wheels = route.wheels ?: spawn(grid, route.pivot, base, position, store, commands)?.also { route.wheels = it } ?: return
        route.wheelSpin -= (moved / WHEEL_RADIUS * WHEEL_SCALE).toFloat()

        for (wheel in wheels) {
            if (!wheel.ref.isValid) continue
            val transform = store.getComponent(wheel.ref, TransformComponent.getComponentType()) ?: continue
            val pitch = (rotation.pitch() + route.wheelSpin).toDouble()
            val roll = -wheel.side * (PI / 2)
            val hub = Vector3d(wheel.local).orient(rotation).add(position)
            val toCenter = Vector3d(WHEEL_CENTER).mul(WHEEL_SCALE.toDouble()).rotateZ(roll).rotateX(pitch).rotateY(rotation.yaw().toDouble())

            transform.position.set(hub.sub(toCenter))
            transform.rotation.set(pitch.toFloat(), rotation.yaw(), roll.toFloat())
        }
    }
}