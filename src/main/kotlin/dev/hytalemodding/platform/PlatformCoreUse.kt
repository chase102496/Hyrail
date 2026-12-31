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

private const val ON = "_State_Definitions_On"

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

            val turnOn = !id.endsWith(ON)
            val next = BlockType.getAssetMap().getIndex(if (turnOn) "*$ENGINE_BLOCK$ON" else ENGINE_BLOCK)
            if (!PlatformBlocks.isKnown(if (turnOn) "*$ENGINE_BLOCK$ON" else ENGINE_BLOCK)) return@execute
            if (turnOn && !hasFuel(world, chunkGrid, player)) return@execute
            section.set(at.x, at.y, at.z, next, section.getRotationIndex(at.x, at.y, at.z), section.getFiller(at.x, at.y, at.z))
        }
    }

    /** Lights the engine from a chest on this car or one coupled behind it, or says why not. */
    private fun hasFuel(world: World, grid: ChunkGrid, player: PlayerRef): Boolean {
        val store = world.entityStore.store
        val train = PlatformBreaker.findTrain(world, grid) ?: return false
        val route = store.getComponent(train, PlatformMotion.routeType) ?: return false
        if (route.leader != null) {
            player.sendMessage(Message.raw("Use the Core on the lead car."))
            return false
        }
        if (route.fuelTimer > 0f) return true // still burning from before

        val cars = PlatformBreaker.findTrains(world).filter { it == train || PlatformMotion.headOf(store, it) == train }
        val isFed = cars.any { car -> store.getComponent(car, PlatformMotion.routeType)?.grid?.let { PlatformFuel.eatWood(it) } == true }
        if (isFed) route.fuelTimer = BURN_TIME
        else player.sendMessage(Message.raw("No fuel. It needs a chest with wood in it, on this car or one of its followers."))
        return isFed
    }

    override fun simulateInteractWithBlock(type: InteractionType, context: InteractionContext, itemInHand: ItemStack?, world: World, chunkGrid: ChunkGrid, targetBlock: Vector3i) {}

    companion object {
        val CODEC: BuilderCodec<PlatformCoreUse> = BuilderCodec.builder(PlatformCoreUse::class.java, ::PlatformCoreUse, SimpleBlockInteraction.CODEC).build()
    }
}
