package dev.hytalemodding.platform

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.math.Axis
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.command.system.CommandSender
import com.hypixel.hytale.server.core.modules.block.BlockEntity
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.prefab.selection.standard.BlockSelection
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore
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

    /**
     * Turns the train back into blocks. Null on success, otherwise why not (and the train is left alone).
     * The block at [skip] (train grid coordinates) is not placed.
     */
    fun place(feedback: CommandSender, world: World, ref: Ref<EntityStore>, skip: Vector3i? = null): String? {
        val store = world.entityStore.store
        val route = store.getComponent(ref, PlatformMotion.routeType) ?: return "That train is gone."
        val transform = store.getComponent(ref, TransformComponent.getComponentType()) ?: return "That train is gone."
        if (route.savedBlocks.any { !PlatformBlocks.isKnown(it.id) }) return "This train has blocks from a missing mod or asset, so it was left as it is."
        val grid = route.grid ?: return "The train is still loading."
        val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return "The train is still loading."
        val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return "The train is still loading."

        val angle = (transform.rotation.yaw() / (PI / 2)).roundToInt() * 90
        val position = Vector3d(transform.position)
        route.shaker.copy().remove(position)
        val base = Vector3i(floor(position.x).toInt(), floor(position.y).toInt(), floor(position.z).toInt())
        val pivot = Vector3i(floor(route.pivot.x).toInt(), floor(route.pivot.y).toInt(), floor(route.pivot.z).toInt())

        val offsets = mutableListOf<Vector3i>()
        val cells = mutableListOf<Vector3i>()

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            if (section.get(x, y, z) == 0) continue
            val cell = Vector3i(x, y, z)
            if (cell == skip) continue
            cells.add(cell)
            val offset = Vector3i(cell).sub(pivot)
            Axis.Y.rotate(offset, angle)
            offsets.add(offset)
        }

        val lift = (0..MAX_LIFT).firstOrNull { up -> offsets.all { isAir(world, Vector3i(it).add(base).add(0, up, 0)) } }
            ?: return "No room to place the train here."

        try {
            val selection = BlockSelection()
            for (cell in cells) {
                val local = Vector3i(cell).sub(pivot)
                val contents = PlatformBlocks.copyChest(grid.store, sectionRef, cell.x, cell.y, cell.z)
                var block = section.get(cell.x, cell.y, cell.z)
                // Power only exists on a platform, so the Core is placed switched off
                if (BlockType.getAssetMap().getAsset(block)?.id?.contains(ENGINE_BLOCK) == true) block = BlockType.getAssetMap().getIndex(ENGINE_BLOCK)
                selection.addBlockAtLocalPos(local.x, local.y, local.z, block, section.getRotationIndex(cell.x, cell.y, cell.z), section.getFiller(cell.x, cell.y, cell.z), 0, contents)
            }
            val rotated = selection.rotate(Axis.Y, angle)
            rotated.setPosition(base.x, base.y + lift, base.z)
            rotated.place(feedback, world)
        } catch (e: Exception) {
            PlatformBlocks.warn("Could not place a train", e)
            return "Could not place the train. It was left as it is."
        }

        emptyGrid(grid, sectionRef)
        PlatformBreaker.remove(world, ref)
        return null
    }

    /** Takes the contents out, so removing the grid can't drop a second copy of them. */
    fun emptyGrid(grid: ChunkGrid, sectionRef: Ref<ChunkStore>) {
        val components = grid.store.getComponent(sectionRef, BlockComponentSection.getComponentType()) ?: return
        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) BlockEntity.takeBlockEntity(grid.store, components, x, y, z)
    }
}
