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

/**
 * Right click with the wrench.
 * Core: blocks <-> platform. Any other block of a platform: drive the other way. Train Stop: change its mode.
 */
class PlatformWrenchUse : SimpleBlockInteraction() {
    override fun interactWithBlock(world: World, commandBuffer: CommandBuffer<EntityStore>, type: InteractionType, context: InteractionContext, itemInHand: ItemStack?, chunkGrid: ChunkGrid, targetBlock: Vector3i, cooldownHandler: CooldownHandler) {
        val player = commandBuffer.getComponent(context.entity, PlayerRef.getComponentType()) ?: return
        val at = Vector3i(targetBlock)

        world.execute {
            val sectionRef = chunkGrid.getChunkSectionReferenceAtBlock(at.x, at.y, at.z) ?: return@execute
            val section = chunkGrid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return@execute
            val id = BlockType.getAssetMap().getAsset(section.get(at.x, at.y, at.z))?.id ?: return@execute
            val isCore = ENGINE_BLOCK in id

            if (chunkGrid.isMainChunkGrid) {
                if (isCore) PlatformAssembler.assemble(world, at)?.let { player.sendMessage(Message.raw(it)) }
                else if (STOP_BLOCK in id) PlatformStop.toggleMode(player, chunkGrid, at)
                else if (WIDE_RAIL in id) PlatformRailCalc.nextShape(world, at.x, at.y, at.z)?.let { player.sendMessage(Message.raw("Rail shape: $it.")) }
                return@execute
            }
            val train = PlatformBreaker.findTrain(world, chunkGrid) ?: return@execute
            val error = if (isCore) PlatformDisassembler.place(player, world, train) else PlatformTrains.turn(world, train)
            player.sendMessage(Message.raw(error ?: if (isCore) "Platform turned into blocks." else "The train now drives the other way."))
        }
    }

    override fun simulateInteractWithBlock(type: InteractionType, context: InteractionContext, itemInHand: ItemStack?, world: World, chunkGrid: ChunkGrid, targetBlock: Vector3i) {}

    companion object {
        val CODEC: BuilderCodec<PlatformWrenchUse> = BuilderCodec.builder(PlatformWrenchUse::class.java, ::PlatformWrenchUse, SimpleBlockInteraction.CODEC).build()
    }
}
