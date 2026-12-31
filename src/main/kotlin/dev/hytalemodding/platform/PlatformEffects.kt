package dev.hytalemodding.platform

import com.hypixel.hytale.component.Store
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.protocol.SoundCategory
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent
import com.hypixel.hytale.server.core.universe.world.ParticleUtil
import com.hypixel.hytale.server.core.universe.world.SoundUtil
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3d

private const val SMOKE_PARTICLE_ID = "HyRail_Smoke_Puff"
// Which blocks smoke, and with what
private val SMOKERS = mapOf(
    "Metal_Gold_Pipe_Large_Mouthpiece" to SMOKE_PARTICLE_ID,
    "Metal_Gold_Pipe_Chimney" to "HyRail_Smoke_Puff_Small",
)
private const val BURST_PARTICLE_ID = "HyRail_Smoke_Burst"

object PlatformEffects {
    // --- Public --- //

    fun play(sound: String, position: Vector3d, store: Store<EntityStore>) {
        SoundUtil.playSoundEvent3d(SoundEvent.getAssetMap().getIndex(sound), SoundCategory.SFX, position, store)
    }

    fun burst(position: Vector3d, store: Store<EntityStore>) {
        ParticleUtil.spawnParticleEffect(BURST_PARTICLE_ID, position, store)
    }

    /** Puffs smoke from every chimney on the car, and says how many there were. */
    fun smoke(grid: ChunkGrid, pivot: Vector3d, position: Vector3d, rotation: Rotation3f, store: Store<EntityStore>, isBurst: Boolean = false): Int {
        var chimneys = 0
        val ref = grid.getChunkSectionReference(0, 0, 0) ?: return 0
        val section = grid.store.getComponent(ref, BlockSection.getComponentType()) ?: return 0

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            val id = BlockType.getAssetMap().getAsset(section.get(x, y, z))?.id ?: continue
            val particle = SMOKERS[PlatformBlocks.baseId(id)] ?: continue

            val puff = Vector3d(x + 0.5, y + 1.0, z + 0.5).sub(pivot).orient(rotation).add(position)
            ParticleUtil.spawnParticleEffect(if (isBurst) BURST_PARTICLE_ID else particle, puff, store)
            chimneys++
        }
        return chimneys
    }
}