package dev.hytalemodding.platform

import com.hypixel.hytale.component.*
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.EntityEventSystem
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import java.util.function.BiConsumer

class PlatformBreaker : EntityEventSystem<EntityStore, BreakBlockEvent>(BreakBlockEvent::class.java) {

    // --- Events --- //

    override fun getQuery(): Query<EntityStore> = PlayerRef.getComponentType()

    override fun handle(index: Int, chunk: ArchetypeChunk<EntityStore>, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>, event: BreakBlockEvent) {
        if (ENGINE_BLOCK !in event.blockType.id || event.chunkGrid.isMainChunkGrid) return // normal blocks in the world
        event.isCancelled = true

        val player = chunk.getComponent(index, PlayerRef.getComponentType()) ?: return
        val world = store.externalData.world
        val grid = event.chunkGrid

        world.execute {
            val train = findTrains(world).firstOrNull { world.entityStore.store.getComponent(it, PlatformMotion.routeType)?.grid == grid }
            if (train != null && !PlatformDisassembler.place(player, world, train)) player.sendMessage(Message.raw("No room to place the train here."))
        }
    }

    // --- Public --- //

    companion object {
        fun findTrains(world: World): List<Ref<EntityStore>> {
            val trains = mutableListOf<Ref<EntityStore>>()
            world.entityStore.store.forEachChunk(PlatformMotion.routeType, BiConsumer { chunk: ArchetypeChunk<EntityStore>, _: CommandBuffer<EntityStore> ->
                for (i in 0 until chunk.size()) trains.add(chunk.getReferenceTo(i))
            })
            return trains
        }

        fun remove(world: World, ref: Ref<EntityStore>) {
            val store = world.entityStore.store
            val route = store.getComponent(ref, PlatformMotion.routeType) ?: return
            store.removeEntity(ref, RemoveReason.REMOVE)
            PlatformWheels.despawnAll(route, store)
            route.gridRef?.let { world.chunkStore.store.removeEntity(it, RemoveReason.REMOVE) }
        }

        /** Deletes every train. Nothing drops. */
        fun breakAllTrains(world: World) = findTrains(world).forEach { remove(world, it) }
    }
}