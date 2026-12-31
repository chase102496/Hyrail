package dev.hytalemodding.platform

import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.protocol.InteractionType
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.entity.InteractionContext
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3i

const val STOP_BLOCK = "Hyralium_Train_Stop"
private const val STATE = "_State_Definitions_"
private val WAITS = listOf(15, 30, 45, 60)

/** A stop's settings live in its block state, so they are saved with the world. */
data class StopSetting(val turns: Boolean, val seconds: Int) {
    private val state get() = (if (turns) "Turn" else "Loop") + seconds

    // Loop15 is the plain block
    val blockId get() = if (!turns && seconds == 15) STOP_BLOCK else "*$STOP_BLOCK$STATE$state"

    companion object {
        /** Null if the block is not a Train Stop. */
        fun of(blockId: String?): StopSetting? {
            if (blockId == null || STOP_BLOCK !in blockId) return null
            val state = blockId.substringAfter(STATE, "Loop15")
            return StopSetting(state.startsWith("Turn"), state.drop(4).toIntOrNull() ?: 15)
        }
    }
}

/** F on a Train Stop switches between driving on and turning around. */
class PlatformStop : SimpleBlockInteraction() {
    override fun interactWithBlock(world: World, commandBuffer: CommandBuffer<EntityStore>, type: InteractionType, context: InteractionContext, itemInHand: ItemStack?, chunkGrid: ChunkGrid, targetBlock: Vector3i, cooldownHandler: CooldownHandler) {
        val player = commandBuffer.getComponent(context.entity, PlayerRef.getComponentType()) ?: return
        val at = Vector3i(targetBlock)
        world.execute { toggleMode(player, chunkGrid, at) }
    }

    override fun simulateInteractWithBlock(type: InteractionType, context: InteractionContext, itemInHand: ItemStack?, world: World, chunkGrid: ChunkGrid, targetBlock: Vector3i) {}

    companion object {
        val CODEC: BuilderCodec<PlatformStop> = BuilderCodec.builder(PlatformStop::class.java, ::PlatformStop, SimpleBlockInteraction.CODEC).build()

        private fun change(player: PlayerRef, grid: ChunkGrid, at: Vector3i, to: (StopSetting) -> StopSetting, say: (StopSetting) -> String) {
            val sectionRef = grid.getChunkSectionReferenceAtBlock(at.x, at.y, at.z) ?: return
            val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return
            val setting = StopSetting.of(BlockType.getAssetMap().getAsset(section.get(at.x, at.y, at.z))?.id) ?: return
            val next = to(setting)
            if (!PlatformBlocks.isKnown(next.blockId)) return
            section.set(at.x, at.y, at.z, BlockType.getAssetMap().getIndex(next.blockId), section.getRotationIndex(at.x, at.y, at.z), section.getFiller(at.x, at.y, at.z))
            player.sendMessage(Message.raw(say(next)))
        }

        fun toggleMode(player: PlayerRef, grid: ChunkGrid, at: Vector3i) =
            change(player, grid, at, { it.copy(turns = !it.turns) }) { "Train Stop mode: ${if (it.turns) "turn around" else "loop"}." }

        fun nextWait(player: PlayerRef, grid: ChunkGrid, at: Vector3i) =
            change(player, grid, at, { it.copy(seconds = WAITS[(WAITS.indexOf(it.seconds) + 1) % WAITS.size]) }) { "Train Stop time: ${it.seconds} seconds." }
    }
}
