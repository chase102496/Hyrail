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

/** F on the Core: power on and off, and only while it is a platform. */
class PlatformCoreUse : SimpleBlockInteraction() {
    override fun interactWithBlock(world: World, commandBuffer: CommandBuffer<EntityStore>, type: InteractionType, context: InteractionContext, itemInHand: ItemStack?, chunkGrid: ChunkGrid, targetBlock: Vector3i, cooldownHandler: CooldownHandler) {
        val player = commandBuffer.getComponent(context.entity, PlayerRef.getComponentType()) ?: return
        if (chunkGrid.isMainChunkGrid) {
            player.sendMessage(Message.raw("Right click the Core with a Hyralium Wrench to turn this into a platform first."))
            return
        }
        val at = Vector3i(targetBlock)

        world.execute {
            val sectionRef = chunkGrid.getChunkSectionReferenceAtBlock(at.x, at.y, at.z) ?: return@execute
            val section = chunkGrid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return@execute
            val id = BlockType.getAssetMap().getAsset(section.get(at.x, at.y, at.z))?.id ?: return@execute
            if (ENGINE_BLOCK !in id) return@execute

            // Any car's Core runs the whole train
            val train = PlatformBreaker.findTrain(world, chunkGrid) ?: return@execute
            if (!PlatformTrains.setEngine(world, train, !PlatformTrains.isEngineOn(world, train))) {
                player.sendMessage(Message.raw("No fuel. It needs a chest with wood in it, on any car of the train."))
            }
        }
    }

    override fun simulateInteractWithBlock(type: InteractionType, context: InteractionContext, itemInHand: ItemStack?, world: World, chunkGrid: ChunkGrid, targetBlock: Vector3i) {}

    companion object {
        val CODEC: BuilderCodec<PlatformCoreUse> = BuilderCodec.builder(PlatformCoreUse::class.java, ::PlatformCoreUse, SimpleBlockInteraction.CODEC).build()
    }
}
