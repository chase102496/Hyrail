package dev.hytalemodding.platform

import com.hypixel.hytale.component.Holder
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore
import com.hypixel.hytale.server.core.universe.world.worldgen.GenerationContext
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider.VoidWorldGen
import com.hypixel.hytale.server.core.work.WorkItem

class PlatformGenerator(private val blockId: Int) : VoidWorldGen() {

    override fun generate(seed: Int, cx: Int, cy: Int, cz: Int, context: GenerationContext): WorkItem<Holder<ChunkStore>> {

        val section = BlockSection()

        for (x in 0..4) {
            for (z in 0..4) {
                section.set(x, 0, z, blockId, 0, 0)
            }
        }

        val holder = ChunkStore.REGISTRY.newHolder()
        holder.putComponent(BlockSection.getComponentType(), section)

        return WorkItem.completed(holder)

    }
}