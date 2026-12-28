package dev.hytalemodding.platform

import com.hypixel.hytale.component.*
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.RefSystem
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollision
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollisionConfig
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore

class PlatformLoader : RefSystem<EntityStore>() {
    override fun getQuery(): Query<EntityStore> = PlatformMotion.routeType

    override fun onEntityAdded(
        ref: Ref<EntityStore>,
        reason: AddReason,
        store: Store<EntityStore>,
        commandBuffer: CommandBuffer<EntityStore>
    ) {
        if (reason != AddReason.LOAD) return
        commandBuffer.getComponent(ref, PlatformMotion.routeType)?.wheels = null // removed on unload, so respawn them
        val archetype = store.getArchetype(ref)

        val networkIdType = NetworkId.getComponentType()
        if (!archetype.contains(networkIdType)) {
            commandBuffer.addComponent(ref, networkIdType, NetworkId(store.externalData.takeNextNetworkId()))
        }

        val hitboxType = HitboxCollision.getComponentType()
        if (!archetype.contains(hitboxType)) {
            HitboxCollisionConfig.getAssetMap().getAsset("HardCollision")?.let {
                commandBuffer.addComponent(ref, hitboxType, HitboxCollision(it))
            }
        }
    }

    override fun onEntityRemove(
        ref: Ref<EntityStore>,
        reason: RemoveReason,
        store: Store<EntityStore>,
        commandBuffer: CommandBuffer<EntityStore>
    ) {
        val route = store.getComponent(ref, PlatformMotion.routeType) ?: return
        PlatformMotion.captureBlocksSnapshot(route) // last chance to read the chests
        val gridRef = route.gridRef
        route.grid = null
        route.gridRef = null
        if (gridRef == null) return
        val world = store.externalData.world
        // The stores are busy during an unload. A world that is shutting down refuses the task, and drops the grid anyway.
        runCatching { world.execute { if (gridRef.isValid) world.chunkStore.store.removeEntity(gridRef, RemoveReason.REMOVE) } }
    }
}