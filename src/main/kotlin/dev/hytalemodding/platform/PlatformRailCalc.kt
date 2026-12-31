package dev.hytalemodding.platform

import com.hypixel.hytale.protocol.RailPoint
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.floor

object PlatformRailCalc {
    private val JUNCTIONS = listOf("_State_Definitions_T", "_State_Definitions_Cross")

    fun blockIdAt(world: World, x: Int, y: Int, z: Int): String? {
        val ref = world.chunkStore.getChunkSectionReferenceAtBlock(x, y, z) ?: return null
        val section = world.chunkStore.store.getComponent(ref, BlockSection.getComponentType()) ?: return null
        return BlockType.getAssetMap().getAsset(section.get(x, y, z))?.id
    }

    fun pointsAt(world: World, x: Int, y: Int, z: Int): Array<RailPoint>? {

        // Which 32x32x32 piece of the world holds this block?
        val chunkStore = world.chunkStore
        val ref = chunkStore.getChunkSectionReferenceAtBlock(x, y, z) ?: return null
        if (!ref.isValid) return null

        // Get that piece's blocks
        val section = chunkStore.store.getComponent(ref, BlockSection.getComponentType()) ?: return null

        // What block is it, and which way is it turned?
        val blockType = BlockType.getAssetMap().getAsset(section.get(x, y, z)) ?: return null
        return blockType.getRailConfig(section.getRotationIndex(x, y, z))?.points

    }

    fun findRail(world: World, atX: Double, atY: Double, atZ: Double, heading: Vector3d): List<Vector3d>? {
        val x = floor(atX).toInt()
        val y = floor(atY).toInt()
        val z = floor(atZ).toInt()

        val found = PlatformRailCalc.pointsAt(world, x, y, z) ?: return null

        // T and Cross rails: carry straight on in whichever direction we're already going
        val id = blockIdAt(world, x, y, z)
        if (id != null && JUNCTIONS.any { id.endsWith(it) } && (heading.x != 0.0 || heading.z != 0.0)) {
            val height = y + found.first().point.y().toDouble()
            return if (abs(heading.x) > abs(heading.z)) listOf(Vector3d(x.toDouble(), height, z + 0.5), Vector3d(x + 1.0, height, z + 0.5))
            else listOf(Vector3d(x + 0.5, height, z.toDouble()), Vector3d(x + 0.5, height, z + 1.0))
        }

        return found.map {
            Vector3d(x + it.point.x().toDouble(), y + it.point.y().toDouble(), z + it.point.z().toDouble())
        }.takeIf { it.size >= 2 }
    }
}