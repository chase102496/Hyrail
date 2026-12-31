package dev.hytalemodding.platform

import org.joml.Vector3d
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.world.SoundUtil
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent
import com.hypixel.hytale.protocol.SoundCategory
import com.hypixel.hytale.component.*
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.EntityEventSystem
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import com.hypixel.hytale.server.core.entity.ItemUtils
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import org.joml.Vector3i
import java.util.function.BiConsumer

class PlatformBreaker : EntityEventSystem<EntityStore, BreakBlockEvent>(BreakBlockEvent::class.java) {

    // --- Events --- //

    override fun getQuery(): Query<EntityStore> = PlayerRef.getComponentType()

    private fun playBreakSound(world: World, at: Vector3d) {
        val sound = SoundEvent.getAssetMap().getIndex("HyRail_Train_Break")
        SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, at.x, at.y, at.z, world.entityStore.store)
    }

    override fun handle(index: Int, chunk: ArchetypeChunk<EntityStore>, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>, event: BreakBlockEvent) {
        if (event.isCancelled) return
        if (event.chunkGrid.isMainChunkGrid) return stopHit(index, chunk, store, event) // normal blocks in the world

        val isWrench = event.itemInHand?.itemId == WRENCH_ITEM
        val isCore = ENGINE_BLOCK in event.blockType.id
        if (!isWrench && !isCore) return
        event.isCancelled = true
        if (!isCore) return // the wrench never breaks other parts of a train

        val player = chunk.getComponent(index, PlayerRef.getComponentType()) ?: return
        val world = store.externalData.world
        val grid = event.chunkGrid
        val broken = Vector3i(event.targetBlock)
        val isCouplingTap = isWrench && PlatformCoupling.isCreativeCrouch(store, chunk.getReferenceTo(index))

        world.execute {
            val train = findTrain(world, grid) ?: return@execute
            val playerRef = player.reference?.takeIf { it.isValid } ?: return@execute
            if (isCouplingTap) return@execute PlatformCoupling.tap(world, player, train)
            PlatformCoupling.cancel(player)
            val error = if (isWrench) {
                val at = world.entityStore.store.getComponent(train, TransformComponent.getComponentType())?.position?.let { Vector3d(it) }
                PlatformWrench.dismantle(world, train, playerRef).also { if (it == null && at != null) playBreakSound(world, at) }
            } else {
                PlatformDisassembler.place(player, world, train, broken)
                    ?: run {
                        ItemUtils.dropItem(playerRef, ItemStack(ENGINE_BLOCK, 1), world.entityStore.store)
                        null
                    }
            }
            if (error != null) player.sendMessage(Message.raw(error))
        }
    }

    /** A crouched hit on a Train Stop in creative changes its wait instead of breaking it. */
    private fun stopHit(index: Int, chunk: ArchetypeChunk<EntityStore>, store: Store<EntityStore>, event: BreakBlockEvent) {
        if (STOP_BLOCK !in event.blockType.id || !PlatformCoupling.isCreativeCrouch(store, chunk.getReferenceTo(index))) return
        event.isCancelled = true
        val player = chunk.getComponent(index, PlayerRef.getComponentType()) ?: return
        val grid = event.chunkGrid
        val at = Vector3i(event.targetBlock)
        store.externalData.world.execute { PlatformStop.nextWait(player, grid, at) }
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

        fun findTrain(world: World, grid: ChunkGrid): Ref<EntityStore>? =
            findTrains(world).firstOrNull { world.entityStore.store.getComponent(it, PlatformMotion.routeType)?.grid == grid }

        fun remove(world: World, ref: Ref<EntityStore>) {
            val store = world.entityStore.store
            val route = store.getComponent(ref, PlatformMotion.routeType) ?: return
            PlatformTrains.detach(world, ref)
            store.removeEntity(ref, RemoveReason.REMOVE)
            PlatformWheels.despawnAll(route, store)
            PlatformChain.despawn(route, store)
            route.gridRef?.let { world.chunkStore.store.removeEntity(it, RemoveReason.REMOVE) }
        }

        /** Deletes every train. Nothing drops. */
        fun breakAllTrains(world: World) = findTrains(world).forEach { remove(world, it) }
    }
}