package dev.hytalemodding.platform

import com.hypixel.hytale.component.*
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.EntityTickingSystem
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3d
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

// blocks per second, per second
private const val GRAVITY = 20.0
private const val TURN_SPEED = 6f

// give up falling after this many seconds
private const val MAX_AIR_TIME = 5.0

private const val BURN_TIME = 15f
private const val ACCEL_TIME = 4.0 // seconds from stopped to full speed
private const val GAP = 4.0 // blocks between platform centers
private const val SMOKE_INTERVAL = 0.1f
private const val EFFECT_INTERVAL = 2 // rails per clack; higher is quieter
private const val CRUISE_SPEED = 8.0

/** Rotates a train-local offset (in place) to match the train. */
fun Vector3d.orient(rotation: Rotation3f): Vector3d = rotateZ(rotation.roll().toDouble()).rotateX(rotation.pitch().toDouble()).rotateY(rotation.yaw().toDouble())

class PlatformMotion : EntityTickingSystem<EntityStore>() {

    data class Route(
        var points: List<Vector3d>? = null,
        var index: Int = 0,
        var velocity: Vector3d = Vector3d(0.0, 0.0, 0.0),
        var airTime: Double = 0.0,
        var shaker: PlatformShaker = PlatformShaker(),
        var grid: ChunkGrid? = null,
        var fuelTimer: Float = 0f,
        var isPowered: Boolean = false,
        var throttle: Double = 0.0,
        var leader: Ref<EntityStore>? = null,
        var truePosition: Vector3d? = null,
        var trail: MutableList<Vector3d> = mutableListOf(),
        var checkTimer: Float = 0f,
        var smokeTimer: Float = 0f,
        var hadEngine: Boolean = false,
        var gridRef: Ref<ChunkStore>? = null,
        var pivot: Vector3d = Vector3d(),
        var wheels: MutableList<Wheel>? = null,
        var wheelSpin: Float = 0f,
        var chuffTimer: Float = 0f,
        var railCount: Int = 0,
        var baseYaw: Float? = null,
    ) : Component<EntityStore> {
        override fun clone() = copy(velocity = Vector3d(velocity), shaker = shaker.copy(), trail = trail.toMutableList(), hadEngine = hadEngine, gridRef = gridRef, pivot = Vector3d(pivot))
    }

    companion object {
        lateinit var routeType: ComponentType<EntityStore, Route>
    }

    override fun getQuery(): Query<EntityStore> = Query.and<EntityStore>(routeType, TransformComponent.getComponentType())

    override fun tick(
        dt: Float,
        index: Int,
        chunk: ArchetypeChunk<EntityStore>,
        store: Store<EntityStore>,
        commands: CommandBuffer<EntityStore>
    ) {
        val route = chunk.getComponent(index, routeType) ?: return
        val transform = chunk.getComponent(index, TransformComponent.getComponentType()) ?: return
        val position = transform.position
        val world = store.externalData.world

        route.shaker.remove(position)

        if (route.leader != null) {
            follow(route, store, position)
        } else {
            route.checkTimer -= dt
            if (route.checkTimer <= 0f) {
                route.checkTimer = 1f
                route.grid?.let { updatePower(route, it) }
                PlatformWheels.refresh(route, commands) // new
            }
            val step = dt / ACCEL_TIME

            if (route.isPowered) {
                route.throttle += (1.0 - route.throttle).coerceIn(-step, step)
            } else {
                route.throttle += (-route.throttle).coerceIn(-step, step)
            }

            if (route.points == null) fly(route, world, position, dt.toDouble())
            else ride(route, world, position, dt.toDouble() * route.throttle)
        }

        val moved = route.truePosition?.distance(position) ?: 0.0
        route.truePosition = Vector3d(position)

        if (route.leader != null) {
            route.checkTimer -= dt
            if (route.checkTimer <= 0f) {
                route.checkTimer = 1f
                PlatformWheels.refresh(route, commands)
            }
        }

        turnTowardsVelocity(route, transform.rotation, dt)
        PlatformWheels.update(route, transform.rotation, position, moved, store, commands)
        route.shaker.apply(position, dt.toDouble() * 0.5, route.throttle)

        route.smokeTimer -= dt
        if (route.smokeTimer <= 0f) {
            route.smokeTimer = if (route.isPowered) SMOKE_INTERVAL else SMOKE_INTERVAL * 10f
            route.grid?.let { PlatformEffects.smoke(it, route.pivot, position, transform.rotation, store) }
        }

        route.chuffTimer -= dt
        if (route.isPowered && route.chuffTimer <= 0f) {
            route.chuffTimer = (1.2f - 0.9f * route.throttle.toFloat()) * EFFECT_INTERVAL
            PlatformEffects.play("SFX_Emit_Goblin_Steam_A", position, store) // or SFX_Emit_Goblin_Steam_B
        }
    }

    private fun follow(route: Route, store: Store<EntityStore>, position: Vector3d) {
        val leader = route.leader?.takeIf { it.isValid } ?: return
        val lead = store.getComponent(leader, routeType) ?: return
        val head = lead.truePosition ?: return
        route.throttle = lead.throttle

        val trail = route.trail
        if (trail.isEmpty()) trail.add(Vector3d(position))
        if (trail.last().distance(head) > 1e-4) trail.add(Vector3d(head))

        var left = GAP
        for (i in trail.lastIndex downTo 1) {
            val length = trail[i].distance(trail[i - 1])
            if (length >= left) {
                val target = along(trail[i], trail[i - 1], left / length)
                if (target.distance(position) > 1e-4) route.velocity.set(target).sub(position)
                position.set(target)
                trail.subList(0, i - 1).clear()
                return
            }
            left -= length
        }
    }

    private fun updatePower(route: Route, grid: ChunkGrid) {
        val engine = PlatformLights.findEngine(grid)
        val isSwitchedOn = engine == null || PlatformLights.isOn(grid, engine)
        if (isSwitchedOn) {
            route.fuelTimer -= 1f
            if (route.fuelTimer <= 0f && PlatformFuel.eatWood(grid)) route.fuelTimer = BURN_TIME
        }

        route.isPowered = isSwitchedOn && route.fuelTimer > 0f
        PlatformLights.setAll(grid, route.isPowered, null)
    }

    private fun turnTowardsVelocity(route: Route, rot: Rotation3f, dt: Float) {
        if (route.points == null && route.baseYaw == null && route.leader == null) return
        if (hypot(route.velocity.x, route.velocity.z) < 1e-3) return // nothing horizontal to face
        if (route.throttle <= 0.0) return // parked

        val v = route.velocity
        val heading = atan2(-v.x, -v.z).toFloat()
        val base = route.baseYaw ?: heading.also { route.baseYaw = it }
        val slope = atan2(v.y, hypot(v.x, v.z)).toFloat()
        val step = TURN_SPEED * dt
        rot.set(turnAngle(rot.pitch(), slope * cos(base), step), turnAngle(rot.yaw(), heading - base, step), turnAngle(rot.roll(), -slope * sin(base), step))
    }

    private fun turnAngle(
        current: Float,
        target: Float,
        maxStep: Float
    ): Float { // Wrap so it always turns the short way round
        val diff = atan2(sin(target - current), cos(target - current))
        return current + diff.coerceIn(-maxStep, maxStep)
    }

    private fun ride(route: Route, world: World, position: Vector3d, dt: Double) {
        val speed = route.velocity.length()
        var budget = speed * dt
        var tries = 0

        while (budget > 0.0 && tries++ < 16) {
            val points = route.points ?: return
            val target = points[route.index]
            val remaining = position.distance(target)

            // If it's near-zero
            if (remaining > 1e-6) {
                val s = speed / remaining
                route.velocity.set((target.x - position.x) * s, (target.y - position.y) * s, (target.z - position.z) * s)
            }

            if (remaining > budget) {
                position.set(along(position, target, budget / remaining))
                return
            }

            position.set(target)
            budget -= remaining
            route.index++

            if (route.index >= points.size) nextRail(route, world, position, points)
        }
    }

    private fun nextRail(route: Route, world: World, position: Vector3d, old: List<Vector3d>) {
        val end = old.last()
        val previous = old[old.size - 2]
        val probe = along(previous, end, 1.0 + 0.05 / previous.distance(end))

        var next = PlatformRailCalc.findRail(world, probe.x, probe.y, probe.z) ?: PlatformRailCalc.findRail(world, probe.x, probe.y - 1.0, probe.z)

        if (next != null && position.distance(next.last()) < position.distance(next.first())) {
            next = next.reversed()
        }

        if (next != null) {
            if (++route.railCount % EFFECT_INTERVAL == 0) PlatformEffects.play("SFX_Stone_Walk", position, world.entityStore.store)
            checkStation(route, world, next)
        }

        route.points = next   // null means we launch, keeping our velocity
        route.index = 0
    }

    private fun fly(route: Route, world: World, position: Vector3d, dt: Double) {
        if (route.airTime > MAX_AIR_TIME) return
        route.airTime += dt

        val oldY = position.y
        val v = route.velocity
        v.y -= GRAVITY * dt
        position.set(position.x + v.x * dt, position.y + v.y * dt, position.z + v.z * dt)

        if (v.y > 0.0) return  // only land on the way down

        for (dy in listOf(1.0, 0.0, -1.0)) {
            val rail = PlatformRailCalc.findRail(world, position.x, position.y + dy, position.z) ?: continue
            if (tryLand(route, position, oldY, rail)) return
        }
    }

    private fun checkStation(route: Route, world: World, rail: List<Vector3d>) {
        val middle = along(rail.first(), rail.last(), 0.5)
        val below = PlatformRailCalc.blockIdAt(world, floor(middle.x).toInt(), floor(middle.y).toInt() - 1, floor(middle.z).toInt())
        if (below != ENGINE_BLOCK) return

        val grid = route.grid ?: return
        PlatformLights.findEngine(grid)?.let { PlatformLights.turnOff(grid, it) }
        route.checkTimer = 0f // react this tick, not up to a second later
    }

    private fun tryLand(route: Route, position: Vector3d, oldY: Double, rail: List<Vector3d>): Boolean {
        val v = route.velocity

        for (i in 0 until rail.size - 1) {
            val a = rail[i]
            val b = rail[i + 1]
            val dx = b.x - a.x
            val dz = b.z - a.z
            val lengthSquared = dx * dx + dz * dz
            if (lengthSquared == 0.0) continue

            // How far along this segment are we, seen from above? (0 to 1)
            val t = ((position.x - a.x) * dx + (position.z - a.z) * dz) / lengthSquared
            if (t < 0.0 || t >= 1.0) continue

            val spot = along(a, b, t)
            val offX = position.x - spot.x
            val offZ = position.z - spot.z
            if (offX * offX + offZ * offZ > 0.25) continue            // too far sideways
            if (position.y > spot.y || oldY < spot.y - 0.5) continue  // above it, or well under it

            val flat = sqrt(v.x * v.x + v.z * v.z)
            val forward = if (flat > 1e-3) v.x * dx + v.z * dz >= 0.0 else if (dx != 0.0) dx > 0.0 else dz < 0.0
            val speed = if (flat > 1e-3) flat else CRUISE_SPEED
            val scale = (if (forward) speed else -speed) / a.distance(b)

            position.set(spot)
            v.set(dx * scale, (b.y - a.y) * scale, dz * scale)
            route.points = if (forward) rail else rail.reversed()
            route.index = if (forward) i + 1 else rail.size - 1 - i
            route.airTime = 0.0
            return true
        }
        return false
    }

    private fun along(
        a: Vector3d, b: Vector3d, t: Double
    ) = Vector3d(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)
}