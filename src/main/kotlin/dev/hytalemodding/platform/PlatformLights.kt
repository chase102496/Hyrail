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

    fun turnOff(grid: ChunkGrid, at: Vector3i) {
        val section = section(grid) ?: return
        val id = idAt(section, at.x, at.y, at.z) ?: return
        val offId = BlockType.getAssetMap().getIndex("*${id.removePrefix("*")}$OFF")
        if (offId != AssetMapWithIndexes.NOT_FOUND) section.set(at.x, at.y, at.z, offId, section.getRotationIndex(at.x, at.y, at.z), section.getFiller(ChunkUtil.indexBlock(at.x, at.y, at.z)))
    }

    fun findSwitch(grid: ChunkGrid): Vector3i? {
        val section = section(grid) ?: return null
        for (x in 0 until 32) for (y in 0 until 31) for (z in 0 until 32) if (idAt(section, x, y, z) == "Rock_Gold_Brick_Smooth") return Vector3i(x, y + 1, z)
        return null
    }

    fun isOn(grid: ChunkGrid, at: Vector3i): Boolean {
        val id = section(grid)?.let { idAt(it, at.x, at.y, at.z) } ?: return false
        return isLight(id) && !id.endsWith(OFF)
    }

    private fun isLight(id: String): Boolean = id.endsWith(OFF) || BlockType.getAssetMap().getIndex("*$id$OFF") != AssetMapWithIndexes.NOT_FOUND

    fun setAll(grid: ChunkGrid, isOn: Boolean, skip: Vector3i?) {
        val section = section(grid) ?: return
        val blocks = BlockType.getAssetMap()

        for (x in 0 until 32) for (y in 0 until 32) for (z in 0 until 32) {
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