package dev.hytalemodding.platform

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.EntityTickingSystem
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import com.hypixel.hytale.server.core.util.TargetUtil

class LookDebug : EntityTickingSystem<EntityStore>() {
    private var timer = 0f

    // --- Events --- //

    override fun getQuery(): Query<EntityStore> = PlayerRef.getComponentType()

    override fun tick(dt: Float, index: Int, chunk: ArchetypeChunk<EntityStore>, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>) {
        timer += dt
        if (timer < 1f) return
        timer = 0f

        val target = TargetUtil.getTargetBlock(chunk.getReferenceTo(index), 8.0, store) ?: return
        val chunkStore = store.externalData.world.chunkStore
        val ref = chunkStore.getChunkSectionReferenceAtBlock(target.x, target.y, target.z) ?: return
        val section = chunkStore.store.getComponent(ref, BlockSection.getComponentType()) ?: return
        val blockType = BlockType.getAssetMap().getAsset(section.get(target.x, target.y, target.z)) ?: return

        println("Looking at ${blockType.id} at $target")
    }
}