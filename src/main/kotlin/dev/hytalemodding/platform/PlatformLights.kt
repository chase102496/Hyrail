package dev.hytalemodding.platform

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes
import com.hypixel.hytale.math.util.ChunkUtil
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.universe.world.ParticleUtil
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import org.joml.Vector3i

private const val OFF = "_State_Definitions_Off"

object PlatformLights {
    // --- Private --- //

    private fun section(grid: ChunkGrid): BlockSection? = grid.getChunkSectionReference(0, 0, 0)?.let { grid.store.getComponent(it, BlockSection.getComponentType()) }

    private fun idAt(section: BlockSection, x: Int, y: Int, z: Int): String? = BlockType.getAssetMap().getAsset(section.get(x, y, z))?.id

    // --- Public --- //

    fun findEngine(grid: ChunkGrid): Vector3i? {
        val section = section(grid) ?: return null
        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) if (idAt(section, x, y, z)?.contains(ENGINE_BLOCK) == true) return Vector3i(x, y, z)
        return null
    }

    fun isOn(grid: ChunkGrid, at: Vector3i): Boolean = section(grid)?.let { idAt(it, at.x, at.y, at.z) }?.endsWith("_State_Definitions_On") == true

    fun turnOn(grid: ChunkGrid, at: Vector3i) {
        val on = BlockType.getAssetMap().getIndex("*${ENGINE_BLOCK}_State_Definitions_On")
        if (on == AssetMapWithIndexes.NOT_FOUND) return
        section(grid)?.let { it.set(at.x, at.y, at.z, on, it.getRotationIndex(at.x, at.y, at.z), it.getFiller(at.x, at.y, at.z)) }
    }

    fun turnOff(grid: ChunkGrid, at: Vector3i) {
        section(grid)?.let { it.set(at.x, at.y, at.z, BlockType.getAssetMap().getIndex(ENGINE_BLOCK), it.getRotationIndex(at.x, at.y, at.z), it.getFiller(at.x, at.y, at.z)) }
    }

    private fun isLight(id: String): Boolean = id.endsWith(OFF) || BlockType.getAssetMap().getIndex("*$id$OFF") != AssetMapWithIndexes.NOT_FOUND

    fun setAll(grid: ChunkGrid, isOn: Boolean, skip: Vector3i?) {
        val section = section(grid) ?: return
        val blocks = BlockType.getAssetMap()

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            if (skip != null && skip.equals(x, y, z)) continue
            val id = idAt(section, x, y, z) ?: continue
            if (!isLight(id) || id.endsWith(OFF) != isOn) continue

            val base = id.removePrefix("*").removeSuffix(OFF)
            var newId = blocks.getIndex(if (isOn) base else "*$base$OFF")
            if (newId == AssetMapWithIndexes.NOT_FOUND && !isOn) newId = blocks.getIndex("$base$OFF")
            if (newId == AssetMapWithIndexes.NOT_FOUND) continue

            section.set(x, y, z, newId, section.getRotationIndex(x, y, z), section.getFiller(ChunkUtil.indexBlock(x, y, z)))

        }
    }
}