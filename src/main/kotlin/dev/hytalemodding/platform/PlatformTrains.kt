package dev.hytalemodding.platform

import com.hypixel.hytale.component.AddReason
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.RemoveReason
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.RefSystem
import com.hypixel.hytale.server.core.entity.Dirty
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import org.joml.Vector3d

/**
 * Coupled cars form a chain: each follower remembers the id of the car directly ahead of it.
 * The head has no leader. The system part only keeps track of which car has which id.
 */
class PlatformTrains : RefSystem<EntityStore>() {

    // --- Events --- //

    override fun getQuery(): Query<EntityStore> = PlatformMotion.routeType

    override fun onEntityAdded(ref: Ref<EntityStore>, reason: AddReason, store: Store<EntityStore>, commandBuffer: CommandBuffer<EntityStore>) {
        val route = commandBuffer.getComponent(ref, PlatformMotion.routeType) ?: return
        ids[route.id] = ref
    }

    override fun onEntityRemove(ref: Ref<EntityStore>, reason: RemoveReason, store: Store<EntityStore>, commandBuffer: CommandBuffer<EntityStore>) {
        val route = commandBuffer.getComponent(ref, PlatformMotion.routeType) ?: return
        ids.remove(route.id, ref)
    }

    companion object {
        private val ids = ConcurrentHashMap<String, Ref<EntityStore>>()

        fun find(store: Store<EntityStore>, id: String): Ref<EntityStore>? = ids[id]?.takeIf { it.isValid && it.store === store }

        private fun route(world: World, car: Ref<EntityStore>) = world.entityStore.store.getComponent(car, PlatformMotion.routeType)

        private fun position(world: World, car: Ref<EntityStore>): Vector3d =
            world.entityStore.store.getComponent(car, TransformComponent.getComponentType())?.position?.let { Vector3d(it) } ?: Vector3d()

        /** The car at the front of this car's chain. It is the car itself if it leads nothing but itself. */
        fun headOf(store: Store<EntityStore>, car: Ref<EntityStore>): Ref<EntityStore> {
            var head = car
            val seen = mutableSetOf(car)
            while (true) {
                val id = store.getComponent(head, PlatformMotion.routeType)?.leaderId ?: return head
                val next = find(store, id) ?: return head
                if (!seen.add(next)) return head
                head = next
            }
        }

        private fun followerOf(world: World, car: Ref<EntityStore>): Ref<EntityStore>? {
            val id = route(world, car)?.id ?: return null
            return PlatformBreaker.findTrains(world).firstOrNull { it != car && route(world, it)?.leaderId == id }
        }

        /** Every car of the chain this car is in, head first. */
        fun consist(world: World, car: Ref<EntityStore>): List<Ref<EntityStore>> {
            val cars = mutableListOf(headOf(world.entityStore.store, car))
            while (true) {
                val next = followerOf(world, cars.last())?.takeIf { it !in cars } ?: return cars
                cars.add(next)
            }
        }

        private fun markDirty(world: World, car: Ref<EntityStore>) {
            world.entityStore.store.getComponent(car, Dirty.getComponentType())?.forceMarkDirty()
        }

        /** Swaps the direction of travel. Heading and base flip together, so the car looks the same. */
        private fun flip(route: PlatformMotion.Route) {
            route.velocity.negate()
            route.baseYaw = route.baseYaw?.let { it + PI.toFloat() }
            route.points?.let { points ->
                route.points = points.reversed()
                route.index = (points.size - route.index).coerceIn(0, points.size - 1)
            }
        }

        private fun face(route: PlatformMotion.Route, direction: Vector3d) {
            if (route.velocity.x * direction.x + route.velocity.z * direction.z < 0.0) flip(route)
            if (route.velocity.lengthSquared() < 1.0) route.velocity.set(direction.x, 0.0, direction.z)
            if (route.velocity.lengthSquared() > 1e-6 && route.velocity.lengthSquared() < CRUISE_SPEED * CRUISE_SPEED) route.velocity.normalize(CRUISE_SPEED)
        }

        /** Makes a follower stand on its own. It waits until it finds its rail again. */
        private fun promote(route: PlatformMotion.Route) {
            route.leaderId = null
            route.leader = null
            route.points = null
            route.isLoading = true
            route.checkTimer = 0f
            route.throttle = 0.0
            route.trail.clear()
        }

        /** Links the cars in this order, head first. */
        private fun arrange(world: World, cars: List<Ref<EntityStore>>) {
            val head = route(world, cars.first()) ?: return
            if (head.leaderId != null) promote(head)
            if (cars.size > 1) face(head, position(world, cars[0]).sub(position(world, cars[1])))

            for (i in 1 until cars.size) {
                val route = route(world, cars[i]) ?: continue
                route.leaderId = route(world, cars[i - 1])?.id
                route.leader = null
                route.points = null
                route.isLoading = false
                route.waitTimer = 0f
                route.trail.clear()
                face(route, position(world, cars[i - 1]).sub(position(world, cars[i])))
            }
            cars.forEach { markDirty(world, it) }
        }

        /** Moves the fire to the new head. */
        private fun handOver(world: World, from: Ref<EntityStore>, to: Ref<EntityStore>) {
            if (from == to) return
            val old = route(world, from) ?: return
            val new = route(world, to) ?: return
            new.fuelTimer = maxOf(new.fuelTimer, old.fuelTimer)
            old.fuelTimer = 0f

            val oldGrid = old.grid ?: return
            val engine = PlatformLights.findEngine(oldGrid) ?: return
            if (!PlatformLights.isOn(oldGrid, engine)) return
            PlatformLights.turnOff(oldGrid, engine)
            new.grid?.let { grid -> PlatformLights.findEngine(grid)?.let { PlatformLights.turnOn(grid, it) } }
        }

        /** Joins the two chains at their closest ends. The chain of [second] leads. */
        fun couple(world: World, first: Ref<EntityStore>, second: Ref<EntityStore>) {
            val a = consist(world, first)
            val b = consist(world, second)
            val (endA, endB) = listOf(a.first(), a.last()).flatMap { x -> listOf(b.first(), b.last()).map { x to it } }
                .minBy { (x, y) -> position(world, x).distance(position(world, y)) }

            val fromA = if (endA == a.first()) a else a.reversed()
            // The head is always an outer car, so joining in front of it makes the far car the new head
            val cars = if (b.size == 1 || endB == b.last()) b + fromA else fromA.reversed() + b
            arrange(world, cars)
            handOver(world, b.first(), cars.first())
        }

        /** Splits two neighbouring cars. False if they are not neighbours. */
        fun uncouple(world: World, one: Ref<EntityStore>, two: Ref<EntityStore>): Boolean {
            val a = route(world, one) ?: return false
            val b = route(world, two) ?: return false
            val (rear, car) = when {
                a.leaderId == b.id -> a to one
                b.leaderId == a.id -> b to two
                else -> return false
            }
            promote(rear)
            markDirty(world, car)
            return true
        }

        /** Drives the whole chain the other way. Null on success, otherwise why not. */
        fun turn(world: World, car: Ref<EntityStore>): String? {
            val cars = consist(world, car)
            if (cars.size == 1) {
                val route = route(world, cars[0]) ?: return "That train is gone."
                if (route.velocity.lengthSquared() < 1e-6) return "This train hasn't moved yet, so there is nothing to turn around."
                flip(route)
                markDirty(world, cars[0])
                return null
            }
            arrange(world, cars.reversed())
            handOver(world, cars.first(), cars.last())
            return null
        }

        /** Closes the chain around a car that is about to be removed. */
        fun detach(world: World, car: Ref<EntityStore>) {
            val leaving = route(world, car) ?: return
            val behind = followerOf(world, car) ?: return
            val next = route(world, behind) ?: return
            val ahead = leaving.leaderId
            if (ahead == null) promote(next) else {
                next.leaderId = ahead
                next.leader = null
            }
            markDirty(world, behind)
        }
    }
}
