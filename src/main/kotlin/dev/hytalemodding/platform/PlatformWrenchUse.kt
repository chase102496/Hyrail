package dev.hytalemodding.platform

import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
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
import kotlin.math.PI

/**
 * Right click with the wrench.
 * Core: blocks <-> platform. Any other block of a platform: drive the other way.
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
                return@execute
            }
            val train = PlatformBreaker.findTrain(world, chunkGrid) ?: return@execute
            val error = if (isCore) PlatformDisassembler.place(player, world, train) else reverse(world, train)
            player.sendMessage(Message.raw(error ?: if (isCore) "Platform turned into blocks." else "The train now drives the other way."))
        }
    }

    override fun simulateInteractWithBlock(type: InteractionType, context: InteractionContext, itemInHand: ItemStack?, world: World, chunkGrid: ChunkGrid, targetBlock: Vector3i) {}

    /** Swaps the direction of travel without turning the car itself around. */
    private fun reverse(world: World, train: Ref<EntityStore>): String? {
        val route = world.entityStore.store.getComponent(train, PlatformMotion.routeType) ?: return "That train is gone."
        val coupled = route.leader != null || PlatformBreaker.findTrains(world).any {
            world.entityStore.store.getComponent(it, PlatformMotion.routeType)?.leader == train
        }
        if (coupled) return "Turning coupled cars around isn't built yet."
        if (route.velocity.lengthSquared() < 1e-6) return "This train hasn't moved yet, so there is nothing to turn around."

        route.velocity.negate()
        // Heading and base flip together, so the car's facing stays the same
        route.baseYaw = route.baseYaw?.let { it + PI.toFloat() }
        route.points?.let { points ->
            route.points = points.reversed()
            route.index = (points.size - route.index).coerceIn(0, points.size - 1)
        }
        return null
    }

    companion object {
        val CODEC: BuilderCodec<PlatformWrenchUse> = BuilderCodec.builder(PlatformWrenchUse::class.java, ::PlatformWrenchUse, SimpleBlockInteraction.CODEC).build()
    }
}
