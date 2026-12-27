package dev.hytalemodding.platform

import com.hypixel.hytale.component.AddReason
import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.RemoveReason
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.system.RefSystem
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import java.util.function.BiConsumer
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.Ref

private const val PAIR_RANGE = 8.0

class PlatformPairing : RefSystem<EntityStore>() {

    // --- Events --- //

    override fun getQuery(): Query<EntityStore> = PlatformMotion.routeType

    override fun onEntityAdded(ref: Ref<EntityStore>, reason: AddReason, store: Store<EntityStore>, commandBuffer: CommandBuffer<EntityStore>) {
        val route = commandBuffer.getComponent(ref, PlatformMotion.routeType) ?: return
        val position = commandBuffer.getComponent(ref, TransformComponent.getComponentType())?.position ?: return
        var nearest = PAIR_RANGE

        store.forEachChunk(PlatformMotion.routeType, BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>> { chunk, _ ->
            for (i in 0 until chunk.size()) {
                val otherRef = chunk.getReferenceTo(i)
                if (otherRef == ref) continue
                val distance = chunk.getComponent(i, TransformComponent.getComponentType())?.position?.distance(position) ?: continue
                if (distance < nearest) {
                    nearest = distance
                    route.leader = otherRef
                }
            }
        })
    }

    override fun onEntityRemove(ref: Ref<EntityStore>, reason: RemoveReason, store: Store<EntityStore>, commandBuffer: CommandBuffer<EntityStore>) {}
}