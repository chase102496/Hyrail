package dev.hytalemodding.platform

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes
import com.hypixel.hytale.component.Holder
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.logger.HytaleLogger
import com.hypixel.hytale.math.util.ChunkUtil
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.modules.block.BlockModule
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore
import org.bson.BsonDocument
import java.util.logging.Level

data class PlatformFile(val pivot: List<Double>, val blocks: List<PlatformBlock>)

object PlatformBlocks {
    private val logger = HytaleLogger.forEnclosingClass()

    fun warn(message: String, cause: Throwable? = null) {
        logger.at(Level.WARNING).withCause(cause).log("[HyRail] %s", message)
    }

    /** "*Some_Block_State_Definitions_On" -> "Some_Block" */
    fun baseId(id: String): String = id.removePrefix("*").substringBefore("_State_")

    /** False for blocks whose mod or asset is gone. */
    fun isKnown(id: String): Boolean = BlockType.getAssetMap().getIndex(id) != AssetMapWithIndexes.NOT_FOUND

    /** A copy of the block's contents (chest etc). The original stays where it is. */
    fun copyChest(store: Store<ChunkStore>, sectionRef: Ref<ChunkStore>, x: Int, y: Int, z: Int): Holder<ChunkStore>? =
        BlockModule.getBlockEntity(store, sectionRef, x, y, z)?.let { store.copyEntity(it) }
            ?: store.getComponent(sectionRef, BlockComponentSection.getComponentType())?.copyBlockHolder(ChunkUtil.indexBlock(x, y, z))

    fun writeChest(holder: Holder<ChunkStore>): String = ChunkStore.REGISTRY.serialize(holder).toJson()

    fun readChest(json: String): Holder<ChunkStore>? =
        runCatching { ChunkStore.REGISTRY.deserialize(BsonDocument.parse(json)) }
            .onFailure { warn("Could not read a saved block's contents: $json", it) }
            .getOrNull()
}
