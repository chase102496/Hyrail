package dev.hytalemodding.platform

import com.hypixel.hytale.component.*
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.EntityTickingSystem
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.physics.component.Velocity
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import kotlin.math.abs

class PlatformMotion : EntityTickingSystem<EntityStore>() {

    @JvmRecord data class Route(val startX: Double) : Component<EntityStore> {
        override fun clone(): Route {
            return Route(startX)
        }
    }

    override fun getQuery(): Query<EntityStore> {
        return Query.and<EntityStore>(routeType, TransformComponent.getComponentType(), Velocity.getComponentType())
    }

    override fun tick(dt: Float, index: Int, chunk: ArchetypeChunk<EntityStore>, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>) {
        val route = chunk.getComponent(index, routeType)
        val transform = chunk.getComponent(index, TransformComponent.getComponentType())
        val velocity = chunk.getComponent(index, Velocity.getComponentType())
        val position = transform!!.position
        val start = route!!.startX
        val end: Double = start + DISTANCE
        val speed = velocity!!.x
        var next = position.x + speed * dt

        if (next >= end) {
            next = end
            velocity.x = -abs(speed)
        } else if (next <= start) {
            next = start
            velocity.x = abs(speed)
        }
        position.x = next
    }

    companion object {
        lateinit var routeType: ComponentType<EntityStore, Route>
        private const val DISTANCE = 8.0
    }
}