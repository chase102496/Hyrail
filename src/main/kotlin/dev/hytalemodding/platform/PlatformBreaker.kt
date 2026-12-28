package dev.hytalemodding.platform

import com.hypixel.hytale.component.*
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.EntityEventSystem
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3d
import java.util.function.BiConsumer

class PlatformBreaker : EntityEventSystem<EntityStore, BreakBlockEvent>(BreakBlockEvent::class.java) {

    // --- Public --- //

    companion object {
        fun breakAllTrains(world: World) {
            val store = world.entityStore.store
            val broken = mutableListOf<Ref<EntityStore>>()

            store.forEachChunk(PlatformMotion.routeType, BiConsumer { chunk: ArchetypeChunk<EntityStore>, _: CommandBuffer<EntityStore> ->
                for (i in 0 until chunk.size()) {
                    val route = chunk.getComponent(i, PlatformMotion.routeType) ?: continue
                    val grid = route.grid ?: continue
                    broken.add(chunk.getReferenceTo(i))
                }
            })
            breakTrains(world,broken)
        }

        private fun breakTrains(world: World, store: List<Ref<EntityStore>>) {
            for (ref in store) {
                breakApart(world, world.entityStore.store, ref)
            }
        }

        private fun breakApart(world: World, store: Store<EntityStore>, ref: Ref<EntityStore>) {
            val route = store.getComponent(ref, PlatformMotion.routeType) ?: return
            val grid = route.grid ?: return
            val position = store.getComponent(ref, TransformComponent.getComponentType())?.position ?: return
            val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return
            val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return
            val items = mutableListOf(ItemStack(ENGINE_BLOCK, 1)) // already gone from the grid, and drops nothing itself

            for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
                val index = section.get(x, y, z)
                if (index == 0 || section.getFiller(x, y, z) != 0) continue // air, or an extra cell of a big block
                val id = BlockType.getAssetMap().getAsset(index)?.id ?: continue

                items.add(ItemStack(id, 1))
            }

            val drops = ItemComponent.generateItemDrops(store, items, Vector3d(position).add(0.0, 1.0, 0.0), Rotation3f(0f, 0f, 0f))
            store.addEntities(drops, AddReason.SPAWN)
            store.removeEntity(ref, RemoveReason.REMOVE)
            PlatformWheels.despawnAll(route,store)
            route.gridRef?.let { world.chunkStore.store.removeEntity(it, RemoveReason.REMOVE) }
        }
    }

    // --- Events --- //

    override fun getQuery(): Query<EntityStore> = PlayerRef.getComponentType()

    override fun handle(index: Int, chunk: ArchetypeChunk<EntityStore>, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>, event: BreakBlockEvent) {
        if (ENGINE_BLOCK !in event.blockType.id) return
        val world = store.externalData.world
        world.execute { breakTrainsWithoutEngine(world) } // after the block is actually gone
    }

    // --- Private --- //



    private fun breakTrainsWithoutEngine(world: World) {
        val store = world.entityStore.store
        val broken = mutableListOf<Ref<EntityStore>>()

        store.forEachChunk(PlatformMotion.routeType, BiConsumer { chunk: ArchetypeChunk<EntityStore>, _: CommandBuffer<EntityStore> ->
            for (i in 0 until chunk.size()) {
                val route = chunk.getComponent(i, PlatformMotion.routeType) ?: continue
                val grid = route.grid ?: continue
                if (route.hadEngine && PlatformLights.findEngine(grid) == null) broken.add(chunk.getReferenceTo(i))
            }
        })
        breakTrains(world,broken)
    }
}