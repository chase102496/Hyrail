package dev.hytalemodding.platform

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.EntityEventSystem
import com.hypixel.hytale.protocol.BenchType
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.entity.ItemUtils
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3i

const val WRENCH_ITEM = "Hyralium_Wrench"

/**
 * Hits on blocks. A first hit is a tap: on a car's Core with the wrench it couples, on a Train Stop it changes the wait.
 * Otherwise the wrench does not mine, except Cores: breaking one is handled in PlatformBreaker.
 */
class PlatformWrench : EntityEventSystem<EntityStore, DamageBlockEvent>(DamageBlockEvent::class.java) {

    // --- Events --- //

    override fun getQuery(): Query<EntityStore> = PlayerRef.getComponentType()

    override fun handle(index: Int, chunk: ArchetypeChunk<EntityStore>, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>, event: DamageBlockEvent) {
        if (event.isCancelled) return
        val player = chunk.getComponent(index, PlayerRef.getComponentType()) ?: return
        val isWrench = event.itemInHand?.itemId == WRENCH_ITEM
        val grid = event.chunkGrid
        val at = Vector3i(event.targetBlock)
        val world = store.externalData.world

        if (grid.isMainChunkGrid) {
            if (STOP_BLOCK in event.blockType.id && PlatformCoupling.isNewTap(player, at)) world.execute { PlatformStop.nextWait(player, grid, at) }
            if (isWrench) event.isCancelled = true
            return
        }
        if (!isWrench) return
        if (ENGINE_BLOCK !in event.blockType.id) {
            event.isCancelled = true
            return
        }
        world.execute { PlatformBreaker.findTrain(world, grid)?.let { PlatformCoupling.tap(world, player, it) } }
    }

    // --- Public --- //

    companion object {
        /** Null on success, otherwise why not (and the train is left alone). */
        fun dismantle(world: World, train: Ref<EntityStore>, player: Ref<EntityStore>): String? {
            val store = world.entityStore.store
            val route = store.getComponent(train, PlatformMotion.routeType) ?: return "That train is gone."
            if (route.savedBlocks.any { !PlatformBlocks.isKnown(it.id) }) return "This train has blocks from a missing mod or asset, so it was left as it is."
            val grid = route.grid ?: return "The train is still loading."
            val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return "The train is still loading."
            val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return "The train is still loading."

            // Work out every drop before giving any, so a failure changes nothing
            val drops = mutableListOf<ItemStack>()
            val counts = mutableMapOf<String, Int>()
            try {
                for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
                    val index = section.get(x, y, z)
                    if (index == 0 || section.getFiller(x, y, z) != 0) continue // big blocks drop once
                    val type = BlockType.getAssetMap().getAsset(index) ?: continue
                    // Benches like the furnace keep their contents somewhere we can't read
                    if (type.bench?.type == BenchType.Processing) return "Break the processing benches (furnace etc.) off the train first."

                    PlatformBlocks.copyChest(grid.store, sectionRef, x, y, z)
                        ?.getComponent(ItemContainerBlock.getComponentType())?.itemContainer?.let { container ->
                            for (slot in 0 until container.capacity) {
                                val stack = container.getItemStack(slot.toShort()) ?: continue
                                if (!stack.isEmpty) drops.add(stack)
                            }
                        }

                    val item = type.item
                    if (item == null) PlatformBlocks.warn("No item for ${type.id}, so it was not dropped")
                    else counts.merge(item.id, 1, Int::plus)
                }

                for ((id, count) in counts) {
                    var left = count
                    val max = ItemStack(id, 1).item.maxStack.coerceAtLeast(1)
                    while (left > 0) {
                        val size = minOf(left, max)
                        drops.add(ItemStack(id, size))
                        left -= size
                    }
                }
            } catch (e: Exception) {
                PlatformBlocks.warn("Could not dismantle a train", e)
                return "Could not dismantle the train. It was left as it is."
            }

            PlatformDisassembler.emptyGrid(grid, sectionRef)
            PlatformBreaker.remove(world, train)
            drops.forEach { ItemUtils.dropItem(player, it, store) }
            return null
        }
    }
}
