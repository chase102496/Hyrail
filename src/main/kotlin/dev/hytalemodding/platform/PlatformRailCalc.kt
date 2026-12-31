package dev.hytalemodding.platform

import com.hypixel.hytale.protocol.RailPoint
import com.hypixel.hytale.server.core.util.FillerBlockUtil
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.floor

const val WIDE_RAIL = "Hyralium_Wide_Rail"

object PlatformRailCalc {
    private val SHAPES = listOf("", "Corner_Left", "Corner_Right", "Slope", "T", "Cross")
    private val JUNCTIONS = listOf("_State_Definitions_T", "_State_Definitions_Cross")

    fun blockIdAt(world: World, x: Int, y: Int, z: Int): String? {
        val ref = world.chunkStore.getChunkSectionReferenceAtBlock(x, y, z) ?: return null
        val section = world.chunkStore.store.getComponent(ref, BlockSection.getComponentType()) ?: return null
        return BlockType.getAssetMap().getAsset(section.get(x, y, z))?.id
    }

    private fun fillerAt(world: World, x: Int, y: Int, z: Int): Int {
        val ref = world.chunkStore.getChunkSectionReferenceAtBlock(x, y, z) ?: return 0
        return world.chunkStore.store.getComponent(ref, BlockSection.getComponentType())?.getFiller(x, y, z) ?: 0
    }

    /** Wrench on a wide rail: straight, left, right, slope, T, cross. They don't pick a shape by themselves. */
    fun nextShape(world: World, x: Int, y: Int, z: Int): String? {
        val filler = fillerAt(world, x, y, z)
        val originX = x - FillerBlockUtil.unpackX(filler)
        val originY = y - FillerBlockUtil.unpackY(filler)
        val originZ = z - FillerBlockUtil.unpackZ(filler)

        val id = blockIdAt(world, originX, originY, originZ) ?: return null
        val current = SHAPES.indexOf(id.substringAfter("_State_Definitions_", ""))
        val shape = SHAPES[(current + 1) % SHAPES.size]
        val next = BlockType.getAssetMap().getIndex(if (shape.isEmpty()) WIDE_RAIL else "*${WIDE_RAIL}_State_Definitions_$shape")
        if (next < 0) return null

        for (dx in -1..1) for (dz in -1..1) {
            val cx = originX + dx
            val cz = originZ + dz
            val ref = world.chunkStore.getChunkSectionReferenceAtBlock(cx, originY, cz) ?: continue
            val section = world.chunkStore.store.getComponent(ref, BlockSection.getComponentType()) ?: continue
            if (BlockType.getAssetMap().getAsset(section.get(cx, originY, cz))?.id != id) continue
            val cellFiller = section.getFiller(cx, originY, cz)
            // Only the cells that belong to this rail, not a neighbor's
            if (cx - FillerBlockUtil.unpackX(cellFiller) != originX || cz - FillerBlockUtil.unpackZ(cellFiller) != originZ) continue
            section.set(cx, originY, cz, next, section.getRotationIndex(cx, originY, cz), cellFiller)
        }
        return shape.ifEmpty { "Straight" }.replace('_', ' ')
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
        var x = floor(atX).toInt()
        var y = floor(atY).toInt()
        var z = floor(atZ).toInt()

        // A wide rail fills several cells. Its points are measured from the main one
        val filler = fillerAt(world, x, y, z)
        x -= FillerBlockUtil.unpackX(filler)
        y -= FillerBlockUtil.unpackY(filler)
        z -= FillerBlockUtil.unpackZ(filler)

        val found = PlatformRailCalc.pointsAt(world, x, y, z) ?: return null

        // T and Cross rails: carry straight on in whichever direction we're already going
        val id = blockIdAt(world, x, y, z)
        if (id != null && JUNCTIONS.any { id.endsWith(it) } && (heading.x != 0.0 || heading.z != 0.0)) {
            val height = y + found.first().point.y().toDouble()
            val half = if (WIDE_RAIL in id) 1.5 else 0.5
            return if (abs(heading.x) > abs(heading.z)) listOf(Vector3d(x + 0.5 - half, height, z + 0.5), Vector3d(x + 0.5 + half, height, z + 0.5))
            else listOf(Vector3d(x + 0.5, height, z + 0.5 - half), Vector3d(x + 0.5, height, z + 0.5 + half))
        }

        return found.map {
            Vector3d(x + it.point.x().toDouble(), y + it.point.y().toDouble(), z + it.point.z().toDouble())
        }.takeIf { it.size >= 2 }
    }
}