package dev.hytalemodding.platform

import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.universe.world.ParticleUtil
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3d

private const val SMOKE_PARTICLE_ID = "HyRail_Smoke_Puff"
private const val SMOKE_BLOCK_ID = "Metal_Goblin_Iron_Pipe_Large_Mouthpiece"

object PlatformEffects {
    // --- Public --- //

    /** Puffs smoke from every furnace on the train. */
    fun smoke(grid: ChunkGrid, position: Vector3d, yaw: Float, pitch: Float, store: Store<EntityStore>) {
        val ref = grid.getChunkSectionReference(0, 0, 0) ?: return
        val section = grid.store.getComponent(ref, BlockSection.getComponentType()) ?: return
        val pivot = Vector3d(OFFSET + SIZE / 2.0, OFFSET.toDouble(), OFFSET + SIZE / 2.0)

        for (x in 0 until 31) for (y in 0 until 32) for (z in 0 until 32) {
            val id = BlockType.getAssetMap().getAsset(section.get(x, y, z))?.id ?: continue
            if (SMOKE_BLOCK_ID !in id) continue

            val puff = Vector3d(x + 0.5, y + 1.0, z + 0.5).sub(pivot).rotateX(pitch.toDouble()).rotateY(yaw.toDouble()).add(position)
            ParticleUtil.spawnParticleEffect(SMOKE_PARTICLE_ID, puff, store)
        }
    }
}