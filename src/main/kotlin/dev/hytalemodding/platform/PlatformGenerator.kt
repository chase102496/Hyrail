package dev.hytalemodding.platform

import com.hypixel.hytale.component.Holder
import com.hypixel.hytale.math.util.ChunkUtil
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore
import com.hypixel.hytale.server.core.universe.world.worldgen.GenerationContext
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider.VoidWorldGen
import com.hypixel.hytale.server.core.work.WorkItem
import org.bson.BsonDocument

class PlatformGenerator(private val blocks: List<PlatformBlock>) : VoidWorldGen() {
    override fun generate(seed: Int, cx: Int, cy: Int, cz: Int, context: GenerationContext): WorkItem<Holder<ChunkStore>> {
        val section = BlockSection()
        for (block in blocks) {
            section.set(
                block.x,
                block.y,
                block.z,
                BlockType.getAssetMap().getIndex(block.id),
                block.rot,
                block.filler
            )
        }

        val holder = ChunkStore.REGISTRY.newHolder()
        holder.putComponent(BlockSection.getComponentType(), section)

        val components = BlockComponentSection()
        for (block in blocks) {
            val chest = block.chest ?: continue
            val blockHolder = ChunkStore.REGISTRY.deserialize(BsonDocument.parse(chest)) ?: continue
            components.addBlockHolder(ChunkUtil.indexBlock(block.x, block.y, block.z), blockHolder)
        }
        holder.putComponent(BlockComponentSection.getComponentType(), components)

        return WorkItem.completed(holder)
    }
}