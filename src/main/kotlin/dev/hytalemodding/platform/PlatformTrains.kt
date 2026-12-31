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
import kotlin.math.abs
import org.joml.Vector3d

private const val MIN_BUMP_SPEED = 0.5 // blocks per second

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
            route.stop = null
            route.trail.clear()
        }

        /** Whether the head's engine, which the whole train follows, is on. */
        fun isEngineOn(world: World, car: Ref<EntityStore>): Boolean {
            val grid = route(world, headOf(world.entityStore.store, car))?.grid ?: return false
            return PlatformLights.findEngine(grid)?.let { PlatformLights.isOn(grid, it) } == true
        }

        fun setCore(route: PlatformMotion.Route, on: Boolean) {
            val grid = route.grid ?: return
            val engine = PlatformLights.findEngine(grid) ?: return
            if (on) PlatformLights.turnOn(grid, engine) else PlatformLights.turnOff(grid, engine)
        }

        /** Switches the whole train. False if it has no fuel to start with. Cancels any wait at a stop. */
        fun setEngine(world: World, car: Ref<EntityStore>, on: Boolean): Boolean {
            val cars = consist(world, car).mapNotNull { route(world, it) }
            val head = cars.firstOrNull() ?: return false
            if (on && head.fuelTimer <= 0f) {
                if (cars.none { it.grid?.let { grid -> PlatformFuel.eatWood(grid) } == true }) return false
                head.fuelTimer = BURN_TIME
            }
            head.stop = null
            cars.forEach {
                setCore(it, on)
                it.checkTimer = 0f
            }
            return true
        }

        /** Smoke and whistle from the whole train. */
        fun horn(world: World, car: Ref<EntityStore>) {
            val store = world.entityStore.store
            var chimneys = 0
            val cars = consist(world, car)
            for (ref in cars) {
                val route = route(world, ref) ?: continue
                val transform = store.getComponent(ref, TransformComponent.getComponentType()) ?: continue
                chimneys += route.grid?.let { PlatformEffects.smoke(it, route.pivot, transform.position, transform.rotation, store, true) } ?: 0
            }
            val front = position(world, cars.first())
            if (chimneys == 0) PlatformEffects.burst(Vector3d(front).add(0.0, 2.0, 0.0), store)
            PlatformEffects.play("HyRail_Train_Whistle", front, store)
        }

        /** The wait at a stop is over: turn around if asked to, then start up again. */
        fun depart(world: World, car: Ref<EntityStore>) {
            if (!car.isValid) return
            val stop = route(world, car)?.stop ?: return // cancelled in the meantime
            if (stop.turns) turn(world, car)
            setEngine(world, consist(world, car).first(), true)
        }

        /** Links the cars in this order, head first. */
        private fun arrange(world: World, cars: List<Ref<EntityStore>>) {
            val head = route(world, cars.first()) ?: return
            if (head.leaderId != null) promote(head)
            head.stop = null
            if (cars.size > 1) face(head, position(world, cars[0]).sub(position(world, cars[1])))

            for (i in 1 until cars.size) {
                val route = route(world, cars[i]) ?: continue
                route.leaderId = route(world, cars[i - 1])?.id
                route.leader = null
                route.points = null
                route.isLoading = false
                route.stop = null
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
            val grid = old.grid ?: return
            setCore(new, PlatformLights.findEngine(grid)?.let { PlatformLights.isOn(grid, it) } == true)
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

        /** Couples a moving train to any car it has run up to. */
        fun collide(world: World, car: Ref<EntityStore>) {
            if (!car.isValid) return
            val mover = route(world, car) ?: return
            if (mover.leaderId != null || mover.velocity.length() * mover.throttle < MIN_BUMP_SPEED) return
            val heading = Vector3d(mover.velocity.x, 0.0, mover.velocity.z)
            if (heading.lengthSquared() < 1e-6) return
            heading.normalize()
            val from = position(world, car)

            for (other in PlatformBreaker.findTrains(world)) {
                if (other == car) continue
                val target = route(world, other) ?: continue
                val to = position(world, other).sub(from)
                val distance = to.x * heading.x + to.z * heading.z
                if (distance <= 0.0 || abs(to.x * heading.z - to.z * heading.x) > 1.5 || abs(to.y) > 2.0) continue

                // Link while there is still just room for the chain, so the cars never overlap
                val facing = PlatformChain.forward(target)
                val isFacingUs = facing.x * to.x + facing.z * to.z < 0.0
                val targetEnds = PlatformChain.ends(target)
                val reach = PlatformChain.ends(mover).front + if (isFacingUs) targetEnds.front else targetEnds.back
                if (distance > reach + COUPLE_GAP) continue

                val mine = consist(world, car)
                if (other in mine) continue
                val theirs = consist(world, other)
                if (other != theirs.first() && other != theirs.last()) continue // only end cars can be coupled

                // The far end of the train that was hit leads, so it all carries on the way we were going
                val cars = (if (other == theirs.first()) theirs.reversed() else theirs) + mine
                val throttle = mover.throttle
                arrange(world, cars)
                handOver(world, car, cars.first())
                route(world, cars.first())?.let { it.throttle = maxOf(it.throttle, throttle) }
                return
            }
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
            setEngine(world, car, false)
            markDirty(world, car)
            return true
        }

        /** Drives the whole chain the other way. Null on success, otherwise why not. */
        fun turn(world: World, car: Ref<EntityStore>): String? {
            val cars = consist(world, car)
            val head = route(world, cars.first()) ?: return "That train is gone."
            val stop = head.stop
            val heading = Vector3d(head.velocity)
            val newHead: Ref<EntityStore>

            if (cars.size == 1) {
                if (head.velocity.lengthSquared() < 1e-6) return "This train hasn't moved yet, so there is nothing to turn around."
                flip(head)
                head.stop = null
                newHead = cars[0]
                markDirty(world, newHead)
            } else {
                newHead = cars.last()
                arrange(world, cars.reversed())
                handOver(world, cars.first(), newHead)
            }

            // Turning back from beyond a stop means driving over it again, which shouldn't count
            if (stop != null) {
                val past = position(world, newHead).sub(stop.at.x + 0.5, stop.at.y + 0.5, stop.at.z + 0.5)
                if (past.x * heading.x + past.z * heading.z > 0.0) route(world, newHead)?.skipStop = stop.at
            }
            return null
        }

        /** Closes the chain around a car that is about to be removed. */
        fun detach(world: World, car: Ref<EntityStore>) {
            val leaving = route(world, car) ?: return
            val behind = followerOf(world, car) ?: return
            val next = route(world, behind) ?: return
            val ahead = leaving.leaderId
            if (ahead == null) {
                promote(next)
                setEngine(world, behind, false)
            } else {
                next.leaderId = ahead
                next.leader = null
            }
            markDirty(world, behind)
        }
    }
}
