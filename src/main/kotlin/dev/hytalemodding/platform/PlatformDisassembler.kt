package dev.hytalemodding.platform

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.math.Axis
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.CommandSender
import com.hypixel.hytale.server.core.modules.block.BlockEntity
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.prefab.selection.standard.BlockSelection
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3d
import org.joml.Vector3i
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.roundToInt

private const val MAX_LIFT = 2 // how many blocks up to look for room

object PlatformDisassembler {
    // --- Private --- //

    private fun isAir(world: World, at: Vector3i): Boolean {
        val ref = world.chunkStore.getChunkSectionReferenceAtBlock(at.x, at.y, at.z) ?: return false
        val section = world.chunkStore.store.getComponent(ref, BlockSection.getComponentType()) ?: return false
        val fluid = world.chunkStore.store.getComponent(ref, FluidSection.getComponentType())?.getFluidId(at.x, at.y, at.z) ?: 0
        return section.get(at.x, at.y, at.z) == 0 && fluid == 0
    }

    // --- Public --- //

    /** False if there's no room for the train. */
    fun place(feedback: CommandSender, world: World, ref: Ref<EntityStore>): Boolean {
        val store = world.entityStore.store
        val route = store.getComponent(ref, PlatformMotion.routeType) ?: return false
        val transform = store.getComponent(ref, TransformComponent.getComponentType()) ?: return false
        val grid = route.grid ?: return false
        val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return false
        val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return false

        val angle = (transform.rotation.yaw() / (PI / 2)).roundToInt() * 90
        val position = Vector3d(transform.position)
        route.shaker.remove(position)
        val base = Vector3i(floor(position.x).toInt(), floor(position.y).toInt(), floor(position.z).toInt())

        val selection = BlockSelection()
        val offsets = mutableListOf<Vector3i>()
        val cells = mutableListOf<Vector3i>()

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            val index = section.get(x, y, z)
            if (index == 0) continue
            val local = Vector3i(x - floor(route.pivot.x).toInt(), y - floor(route.pivot.y).toInt(), z - floor(route.pivot.z).toInt())
            cells.add(Vector3i(x, y, z))
            Axis.Y.rotate(local, angle)
            offsets.add(local)
        }

        val lift = (0..MAX_LIFT).firstOrNull { up -> offsets.all { isAir(world, Vector3i(it).add(base).add(0, up, 0)) } } ?: return false

        val components = grid.store.getComponent(sectionRef, BlockComponentSection.getComponentType())
        for (cell in cells) {
            val contents = components?.let { BlockEntity.takeBlockEntity(grid.store, it, cell.x, cell.y, cell.z) }
            val local = Vector3i(cell).sub(floor(route.pivot.x).toInt(), floor(route.pivot.y).toInt(), floor(route.pivot.z).toInt())
            selection.addBlockAtLocalPos(local.x, local.y, local.z, section.get(cell.x, cell.y, cell.z), section.getRotationIndex(cell.x, cell.y, cell.z), section.getFiller(cell.x, cell.y, cell.z), 0, contents)
        }

        val rotated = selection.rotate(Axis.Y, angle)
        rotated.setPosition(base.x, base.y + lift, base.z)
        rotated.place(feedback, world)
        PlatformBreaker.remove(world, ref)
        return true
    }
}