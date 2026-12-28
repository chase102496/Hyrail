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
import com.hypixel.hytale.math.shape.Box
import com.hypixel.hytale.server.core.modules.collision.CollisionModule
import com.hypixel.hytale.server.core.modules.collision.CollisionResult
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// blocks per second, per second
private const val GRAVITY = 20.0
private const val TURN_SPEED = 6f
private const val MAX_FALL_SPEED = 25.0 // faster could skip through a floor in one tick
private val CELL_BOX_AIR get() = Box(-0.4, -0.4, -0.4, 0.4, 0.4, 0.4)

private const val BURN_TIME = 15f
private const val ACCEL_TIME = 4.0 // seconds from stopped to full speed
private const val GAP = 4.0 // blocks between platform centers
private const val SMOKE_INTERVAL = 0.1f
private const val EFFECT_INTERVAL = 2 // rails per clack; higher is quieter
private const val CRUISE_SPEED = 8.0
private val SNAP_DISTANCE get() = 0.5 // how far above a rail it grabs on, in blocks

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
        var cells: List<Vector3d> = listOf(),
    ) : Component<EntityStore> {
        override fun clone() = copy(velocity = Vector3d(velocity), shaker = shaker.copy(), trail = trail.toMutableList(), hadEngine = hadEngine, gridRef = gridRef, pivot = Vector3d(pivot))
    }

    companion object {
        lateinit var routeType: ComponentType<EntityStore, Route>
    }

    // --- Overrides --- //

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
                route.grid?.let { route.cells = findCells(it, route.pivot) }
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

            if (route.points == null) fly(route, world, position, transform.rotation, dt.toDouble())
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

    // --- Private --- //

    private fun follow(route: Route, store: Store<EntityStore>, position: Vector3d) {
        val leader = route.leader?.takeIf { it.isValid } ?: return
        val lead = store.getComponent(leader, routeType) ?: return
        val head = lead.truePosition ?: return
        setBaseYaw(route, head.x - position.x, head.z - position.z) // face the leader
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

    private fun fly(route: Route, world: World, position: Vector3d, rotation: Rotation3f, dt: Double) {

        if (route.cells.isEmpty()) route.grid?.let { route.cells = findCells(it, route.pivot) }
        if (route.cells.isEmpty()) return // blocks not loaded yet, try again next tick
        if (world.chunkStore.getChunkSectionReferenceAtBlock(floor(position.x).toInt(), floor(position.y).toInt(), floor(position.z).toInt()) == null) return

        route.airTime += dt

        val old = Vector3d(position)
        val v = route.velocity
        v.y = maxOf(v.y - GRAVITY * dt, -MAX_FALL_SPEED)
        position.set(position.x + v.x * dt, position.y + v.y * dt, position.z + v.z * dt)

        for (dy in 1 downTo -ceil(SNAP_DISTANCE).toInt()) { // highest rail first, up to 3 blocks under us
            val rail = PlatformRailCalc.findRail(world, position.x, position.y + dy, position.z) ?: continue
            if (tryLand(route, position, rail)) return
        }

        if (isBlocked(route, world, position, rotation)) {
            position.set(old)
            v.zero()
            rotation.set(0f, rotation.yaw(), 0f)
        }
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

    private fun tryLand(route: Route, position: Vector3d, rail: List<Vector3d>): Boolean {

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
            if (position.y - spot.y > SNAP_DISTANCE) continue

            val flat = sqrt(v.x * v.x + v.z * v.z)
            // pivot is under the gold block, so this points from the middle of the build to the gold
            val goldX = -(route.cells.minOf { it.x } + route.cells.maxOf { it.x }) / 2
            val goldZ = -(route.cells.minOf { it.z } + route.cells.maxOf { it.z }) / 2
            val facing = goldX * dx + goldZ * dz
            val forward = if (flat > 1e-3) v.x * dx + v.z * dz >= 0.0 else if (facing != 0.0) facing > 0.0 else if (dx != 0.0) dx > 0.0 else dz < 0.0
            val speed = if (flat > 1e-3) flat else CRUISE_SPEED
            val scale = (if (forward) speed else -speed) / a.distance(b)

            position.set(spot)
            v.set(dx * scale, (b.y - a.y) * scale, dz * scale)
            setBaseYaw(route, v.x, v.z)
            route.points = if (forward) rail else rail.reversed()
            route.index = if (forward) i + 1 else rail.size - 1 - i
            route.airTime = 0.0
            return true
        }
        return false
    }

    /** Which way the build's front points, snapped to 90 degrees. Only set once. */
    private fun setBaseYaw(route: Route, x: Double, z: Double) {
        if (route.baseYaw != null) return
        val quarter = (PI / 2).toFloat()
        route.baseYaw = (atan2(-x, -z).toFloat() / quarter).roundToInt() * quarter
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
        //if (route.throttle <= 0.0) return // parked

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

    private fun findCells(grid: ChunkGrid, pivot: Vector3d): List<Vector3d> {
        val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return listOf()
        val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return listOf()
        val cells = mutableListOf<Vector3d>()

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            if (section.get(x, y, z) != 0) cells.add(Vector3d(x + 0.5, y + 0.5, z + 0.5).sub(pivot))
        }
        return cells
    }

    private fun isHittingWall(route: Route, world: World, position: Vector3d, rotation: Rotation3f): Boolean {
        if (route.velocity.lengthSquared() == 0.0) return false
        val ahead = Vector3d(route.velocity).normalize(0.5).add(position)
        return isBlocked(route, world, ahead, rotation)
    }

    private fun isBlocked(route: Route, world: World, at: Vector3d, rotation: Rotation3f): Boolean {
        val spots = route.cells.map { Vector3d(it).orient(rotation).add(at) }
        if (spots.any { isNearRail(world, it) }) return false // rails always win

        return spots.any { CollisionModule.get().validatePosition(world, CELL_BOX_AIR, it, CollisionResult()) == CollisionModule.VALIDATE_INVALID }
    }

    private fun isNearRail(world: World, spot: Vector3d) = (-1..1).any { PlatformRailCalc.pointsAt(world, floor(spot.x).toInt(), floor(spot.y).toInt() + it, floor(spot.z).toInt()) != null }

    private fun checkStation(route: Route, world: World, rail: List<Vector3d>) {
        val middle = along(rail.first(), rail.last(), 0.5)
        val below = PlatformRailCalc.blockIdAt(world, floor(middle.x).toInt(), floor(middle.y).toInt() - 1, floor(middle.z).toInt())
        if (below != ENGINE_BLOCK) return

        val grid = route.grid ?: return
        PlatformLights.findEngine(grid)?.let { PlatformLights.turnOff(grid, it) }
        route.checkTimer = 0f // react this tick, not up to a second later
    }

    private fun along(
        a: Vector3d, b: Vector3d, t: Double
    ) = Vector3d(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)
}