package dev.hytalemodding.platform

import com.google.gson.Gson
import com.hypixel.hytale.codec.Codec
import com.hypixel.hytale.codec.KeyedCodec
import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.*
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.EntityTickingSystem
import com.hypixel.hytale.math.shape.Box
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple
import com.hypixel.hytale.server.core.entity.Dirty
import com.hypixel.hytale.server.core.modules.collision.CollisionModule
import com.hypixel.hytale.server.core.modules.collision.CollisionResult
import com.hypixel.hytale.server.core.modules.entity.chunkgrid.ChunkGridAttachment
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3d
import org.joml.Vector3i
import java.util.UUID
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

const val BURN_TIME = 15f
private const val SMALL_TRAIN = 20 // blocks; up to this it brakes at the normal rate
private const val LARGE_TRAIN = 200 // blocks; from here it takes twice as long
private const val WARNING_TIME = 10f // seconds before leaving a stop
private const val ACCEL_TIME = 4.0 // seconds from stopped to full speed
private const val CATCH_UP = 4.0 // extra blocks per second a follower may use to close up
private const val SMOKE_INTERVAL = 0.1f
private const val EFFECT_INTERVAL = 2 // rails per clack; higher is quieter
const val CRUISE_SPEED = 8.0
private val SNAP_DISTANCE get() = 0.5 // how far above a rail it grabs on, in blocks

/** Rotates a train-local offset (in place) to match the train. */
fun Vector3d.orient(rotation: Rotation3f): Vector3d =
    rotateZ(rotation.roll().toDouble()).rotateX(rotation.pitch().toDouble()).rotateY(rotation.yaw().toDouble())

/** A wait at a Train Stop. Deliberately not saved: almost anything cancels it. */
data class StopWait(val at: Vector3i, var left: Float, val turns: Boolean, var hasWarned: Boolean = false, var isLeaving: Boolean = false)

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
        var chuffTimer: Float = 0f,
        var railCount: Int = 0,
        var baseYaw: Float? = null,
        var cells: List<Vector3d> = listOf(),
        @Volatile var savedBlocks: List<PlatformBlock> = emptyList(),
        var isLoading: Boolean = false, // just loaded: hold still until back on a rail
        var unreadData: String? = null, // a save we couldn't read, written back untouched
        var hadBlocks: Boolean = false, // the grid has been filled at least once
        var id: String = UUID.randomUUID().toString(),
        var leaderId: String? = null, // the car directly ahead, or null for a head
        var chain: MutableList<Ref<EntityStore>> = mutableListOf(),
        var stop: StopWait? = null,
        var skipStop: Vector3i? = null, // a stop to pass once, on the way back from it
        var brakeFactor: Double = 1.0, // bigger trains take longer to halt
    ) : Component<EntityStore> {
        override fun clone() = copy(
            velocity = Vector3d(velocity),
            shaker = shaker.copy(),
            trail = trail.toMutableList(),
            hadEngine = hadEngine,
            gridRef = gridRef,
            pivot = Vector3d(pivot),
            unreadData = unreadData,
            hadBlocks = hadBlocks,
            savedBlocks = savedBlocks.toList(),
            chain = chain.toMutableList()
        )
    }

    companion object {
        lateinit var routeType: ComponentType<EntityStore, Route>

        private val gson = Gson()

        private data class SerializedRoute(
            val pivot: List<Double>,
            val baseYaw: Float?,
            val velocity: List<Double>,
            val fuelTimer: Float,
            val hadEngine: Boolean,
            val blocks: List<PlatformBlock>,
            // Missing from older saves
            val id: String?,
            val leaderId: String?
        )

        /** Throws if the data is bad, without changing the route. */
        private fun load(route: Route, json: String) {
            val data = requireNotNull(gson.fromJson(json, SerializedRoute::class.java)) { "empty" }
            // Gson skips Kotlin's null checks, so check what it gave us
            require(data.pivot.size == 3 && data.velocity.size == 3) { "bad pivot or velocity" }
            require(data.pivot.all { it.isFinite() } && data.velocity.all { it.isFinite() }) { "bad number" }
            for (block in data.blocks) {
                @Suppress("SENSELESS_COMPARISON")
                require(block.id != null) { "block without an id" }
                require(block.x in 0 until BOUNDS && block.y in 0 until BOUNDS && block.z in 0 until BOUNDS) { "block out of bounds" }
                require(block.rot in 0 until RotationTuple.VALUES.size) { "bad rotation" }
            }

            route.pivot.set(data.pivot[0], data.pivot[1], data.pivot[2])
            route.baseYaw = data.baseYaw
            route.velocity.set(data.velocity[0], data.velocity[1], data.velocity[2])
            route.fuelTimer = data.fuelTimer
            route.hadEngine = data.hadEngine
            route.savedBlocks = data.blocks
            route.isLoading = true
            data.id?.let { route.id = it }
            route.leaderId = data.leaderId
        }

        // Gson refuses NaN and infinity, which would fail the whole save
        private fun finite(value: Double) = if (value.isFinite()) value else 0.0

        private fun save(route: Route): String = gson.toJson(
            SerializedRoute(
                pivot = listOf(finite(route.pivot.x), finite(route.pivot.y), finite(route.pivot.z)),
                baseYaw = route.baseYaw?.takeIf { it.isFinite() },
                velocity = listOf(finite(route.velocity.x), finite(route.velocity.y), finite(route.velocity.z)),
                fuelTimer = if (route.fuelTimer.isFinite()) route.fuelTimer else 0f,
                hadEngine = route.hadEngine,
                blocks = route.savedBlocks,
                id = route.id,
                leaderId = route.leaderId
            )
        )

        val CODEC: BuilderCodec<Route> = BuilderCodec.builder(Route::class.java, ::Route)
            .append(
                KeyedCodec("TrainData", Codec.STRING),
                { route, json ->
                    try {
                        load(route, json)
                    } catch (e: Exception) {
                        PlatformBlocks.warn("Could not read a saved train. Its data is kept as it was: $json", e)
                        route.unreadData = json
                    }
                },
                { route -> route.unreadData ?: save(route) }
            ).add()
            .build()

        /** Call only on WorldThread (tick, edits, pre-remove) to refresh chest JSON + block list. */
        fun captureBlocksSnapshot(route: Route): Boolean {
            val grid = route.grid ?: return false
            val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return false
            val store = grid.store
            val section = store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return false

            val blocks = ArrayList<PlatformBlock>(256)
            val previous by lazy { route.savedBlocks.associateBy { Triple(it.x, it.y, it.z) } }

            try {
                for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
                    val index = section.get(x, y, z)
                    if (index == 0) continue
                    val id = BlockType.getAssetMap().getAsset(index)?.id ?: continue

                    // A loaded chest is a live entity; before that it is still a holder in the section
                    val chest = PlatformBlocks.copyChest(store, sectionRef, x, y, z)?.let { PlatformBlocks.writeChest(it) }
                        // Contents we couldn't read were never put in the grid, so keep them
                        ?: previous[Triple(x, y, z)]?.takeIf { it.id == id }?.chest?.takeIf { PlatformBlocks.readChest(it) == null }

                    blocks.add(PlatformBlock(x, y, z, id, section.getRotationIndex(x, y, z), section.getFiller(x, y, z), chest))
                }
            } catch (e: Exception) {
                PlatformBlocks.warn("Could not snapshot a train. Keeping the last good one", e)
                return false
            }

            // Blocks from a missing mod or asset aren't in the grid. Don't forget them
            route.savedBlocks.filterTo(blocks) { !PlatformBlocks.isKnown(it.id) }

            // Empty before it was ever full just means it isn't generated yet
            if (blocks.isNotEmpty()) route.hadBlocks = true
            if (!route.hadBlocks || blocks == route.savedBlocks) return false
            route.savedBlocks = blocks
            return true
        }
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

        // A train with no blocks is nothing. Data we couldn't read is not the same as no blocks
        if (route.unreadData == null && route.savedBlocks.isEmpty()) {
            val ref = chunk.getReferenceTo(index)
            world.execute { if (ref.isValid) PlatformBreaker.remove(world, ref) }
            return
        }

        if (route.grid == null && route.savedBlocks.isNotEmpty()) {
            val created = PlatformAssembler.createGrid(world, route.savedBlocks, route.pivot)
            if (created != null) {
                val (grid, gridRef) = created
                route.grid = grid
                route.gridRef = gridRef
                @Suppress("DEPRECATION", "removal")
                commands.putComponent(
                    chunk.getReferenceTo(index),
                    ChunkGridAttachment.getComponentType(),
                    ChunkGridAttachment.dev_createChunkGridAttachment(gridRef, route.pivot)
                )
            }
        }

        route.shaker.remove(position)

        route.leader = route.leaderId?.let { PlatformTrains.find(store, it) }

        if (route.leaderId != null) {
            follow(route, store, position, dt.toDouble())
        } else {
            route.checkTimer -= dt
            if (route.checkTimer <= 0f) {
                route.grid?.let { route.cells = findCells(it, route.pivot) }
                route.checkTimer = 1f
                route.grid?.let { updatePower(route, it) }
                measure(route, chunk.getReferenceTo(index), world)
                // A parked train never moves, so the game does not know to save it again
                if (captureBlocksSnapshot(route)) saveChange(route, chunk, index, world)
                PlatformWheels.refresh(route, commands)
            }
            val step = dt / ACCEL_TIME

            tickStop(route, chunk.getReferenceTo(index), world, dt)
            val wasRolling = route.throttle > 0.0

            if (route.isPowered) {
                route.throttle += (1.0 - route.throttle).coerceIn(-step, step)
            } else {
                route.throttle += (-route.throttle).coerceIn(-step / route.brakeFactor, step / route.brakeFactor)
            }

            if (wasRolling && route.throttle <= 0.0) PlatformEffects.play("HyRail_Train_Hiss", position, store)
            if (route.throttle > 0.0 && route.points != null) {
                val ref = chunk.getReferenceTo(index)
                world.execute { PlatformTrains.collide(world, ref) }
            }

            if (route.isLoading) rejoinRail(route, world, position)
            else if (route.points == null) fly(route, world, position, transform.rotation, dt.toDouble())
            else ride(route, world, position, dt.toDouble() * route.throttle, chunk.getReferenceTo(index))
        }

        val moved = route.truePosition?.distance(position) ?: 0.0
        route.truePosition = Vector3d(position)

        if (route.leaderId != null) {
            route.checkTimer -= dt
            if (route.checkTimer <= 0f) {
                route.checkTimer = 1f
                route.grid?.let { followerUpkeep(route, it, store) }
                feedHead(route, store)
                // A parked train never moves, so the game does not know to save it again
                if (captureBlocksSnapshot(route)) saveChange(route, chunk, index, world)
                PlatformWheels.refresh(route, commands)
            }
        }

        turnTowardsVelocity(route, transform.rotation, dt)
        PlatformWheels.update(route, transform.rotation, position, moved, store, commands)
        route.shaker.apply(position, route.throttle)

        // After the shake, so the chain bounces with both cars
        val leadRef = route.leader?.takeIf { it.isValid }
        val ahead = leadRef?.let { store.getComponent(it, routeType) }
        val leadTransform = leadRef?.let { store.getComponent(it, TransformComponent.getComponentType()) }
        val clean = route.truePosition
        val leadClean = ahead?.truePosition
        if (ahead != null && leadTransform != null && clean != null && leadClean != null) {
            PlatformChain.update(route, clean, transform.rotation, ahead, leadClean, leadTransform.rotation, route.shaker.current(), store, commands)
        } else PlatformChain.despawn(route, commands)

        route.smokeTimer -= dt
        if (route.smokeTimer <= 0f) {
            route.smokeTimer = if (route.isPowered) SMOKE_INTERVAL else SMOKE_INTERVAL * 10f
            route.grid?.let { PlatformEffects.smoke(it, route.pivot, position, transform.rotation, store) }
        }

        route.chuffTimer -= dt
        if (route.isPowered && route.chuffTimer <= 0f) {
            route.chuffTimer = (1.2f - 0.9f * route.throttle.toFloat()) * EFFECT_INTERVAL
            PlatformEffects.play("HyRail_Steam_Chuff", position, store)
        }
    }

    // --- Private --- //

    private fun saveChange(route: Route, chunk: ArchetypeChunk<EntityStore>, index: Int, world: World) {
        chunk.getComponent(index, Dirty.getComponentType())?.forceMarkDirty()
        if (route.savedBlocks.isNotEmpty()) return
        // Every block was broken off, so there is no train any more
        val ref = chunk.getReferenceTo(index)
        world.execute { if (ref.isValid) PlatformBreaker.remove(world, ref) }
    }

    /** A follower tops up the lead car's fire from its own chests just before it goes out. */
    private fun feedHead(route: Route, store: Store<EntityStore>) {
        val ahead = route.leader?.takeIf { it.isValid } ?: return
        val head = PlatformTrains.headOf(store, ahead)
        val lead = store.getComponent(head, routeType) ?: return
        if (lead.isPowered && lead.fuelTimer <= 2f && route.grid?.let { PlatformFuel.eatWood(it) } == true) lead.fuelTimer += BURN_TIME
    }

    /** Followers have no fire of their own, but their Core shows what the head's is doing. */
    private fun followerUpkeep(route: Route, grid: ChunkGrid, store: Store<EntityStore>) {
        route.cells = findCells(grid, route.pivot)
        val ahead = route.leader?.takeIf { it.isValid }
        val headGrid = ahead?.let { store.getComponent(PlatformTrains.headOf(store, it), routeType)?.grid }
        if (headGrid != null) {
            val isOn = PlatformLights.findEngine(headGrid)?.let { PlatformLights.isOn(headGrid, it) } == true
            PlatformTrains.setCore(route, isOn)
        }
        PlatformLights.setAll(grid, route.isPowered, null)
    }

    private fun follow(route: Route, store: Store<EntityStore>, position: Vector3d, dt: Double) {
        val lead = route.leader?.takeIf { it.isValid }?.let { store.getComponent(it, routeType) }
        val head = lead?.truePosition
        if (lead == null || head == null) {
            // The car ahead isn't loaded, so wait for it
            route.throttle = 0.0
            route.isPowered = false
            return
        }
        setBaseYaw(route, head.x - position.x, head.z - position.z)
        route.throttle = lead.throttle
        route.isPowered = lead.isPowered

        // The path still to drive: from here, through everywhere the car ahead has been
        val trail = route.trail
        if (trail.isEmpty()) trail.add(Vector3d(position))
        if (trail.last().distance(head) > 1e-4) trail.add(Vector3d(head))

        var length = 0.0
        for (i in 1 until trail.size) length += trail[i - 1].distance(trail[i])

        var step = minOf(length - PlatformChain.spacing(lead, route), (lead.velocity.length() * lead.throttle + CATCH_UP) * dt)
        if (step <= 0.0) return

        while (step > 0.0 && trail.size > 1) {
            val next = trail[0].distance(trail[1])
            if (next <= step) {
                step -= next
                trail.removeAt(0)
            } else {
                trail[0] = along(trail[0], trail[1], step / next)
                step = 0.0
            }
        }
        val moved = Vector3d(trail[0]).sub(position)
        if (moved.lengthSquared() > 1e-8) route.velocity.set(moved.normalize(CRUISE_SPEED))
        position.set(trail[0])
    }

    private fun measure(route: Route, ref: Ref<EntityStore>, world: World) {
        world.execute {
            if (!ref.isValid) return@execute
            val store = world.entityStore.store
            val blocks = PlatformTrains.consist(world, ref).sumOf { store.getComponent(it, routeType)?.savedBlocks?.size ?: 0 }
            route.brakeFactor = 1.0 + ((blocks - SMALL_TRAIN).toDouble() / (LARGE_TRAIN - SMALL_TRAIN)).coerceIn(0.0, 1.0)
        }
    }

    private fun tickStop(route: Route, ref: Ref<EntityStore>, world: World, dt: Float) {
        val stop = route.stop ?: return
        if (stop.isLeaving) return

        // Off the rails, or the stop is gone: forget about it
        val isDerailed = route.points == null && !route.isLoading
        if (isDerailed || StopSetting.of(PlatformRailCalc.blockIdAt(world, stop.at.x, stop.at.y, stop.at.z)) == null) {
            route.stop = null
            return
        }
        if (route.throttle > 1e-3) return // the wait starts once it has halted

        stop.left -= dt
        if (!stop.hasWarned && stop.left <= WARNING_TIME) {
            stop.hasWarned = true
            world.execute { if (ref.isValid) PlatformTrains.horn(world, ref) }
        }
        if (stop.left <= 0f) {
            stop.isLeaving = true
            world.execute { PlatformTrains.depart(world, ref) }
        }
    }

    private fun fly(route: Route, world: World, position: Vector3d, rotation: Rotation3f, dt: Double) {
        if (route.cells.isEmpty()) route.grid?.let { route.cells = findCells(it, route.pivot) }
        if (route.cells.isEmpty()) return

        route.airTime += dt

        val old = Vector3d(position)
        val v = route.velocity
        v.y = maxOf(v.y - GRAVITY * dt, -MAX_FALL_SPEED)
        position.set(position.x + v.x * dt, position.y + v.y * dt, position.z + v.z * dt)

        for (dy in 1 downTo -ceil(SNAP_DISTANCE).toInt()) {
            val rail = PlatformRailCalc.findRail(world, position.x, position.y + dy, position.z, route.velocity) ?: continue
            if (tryLand(route, position, rail)) return
        }

        if (isBlocked(route, world, position, rotation)) {
            position.set(old)
            v.zero()
            rotation.set(0f, rotation.yaw(), 0f)
        }
    }

    private fun ride(route: Route, world: World, position: Vector3d, dt: Double, ref: Ref<EntityStore>) {
        val speed = route.velocity.length()
        var budget = speed * dt
        var tries = 0

        while (budget > 0.0 && tries++ < 16) {
            val points = route.points ?: return
            val target = points[route.index]
            val remaining = position.distance(target)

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

            if (route.index >= points.size) nextRail(route, world, position, points, ref)
        }
    }

    private fun rejoinRail(route: Route, world: World, position: Vector3d) {
        if (route.cells.isEmpty()) return // grid not ready, and landing needs it
        val rail = PlatformRailCalc.findRail(world, position.x, position.y, position.z, route.velocity) ?: PlatformRailCalc.findRail(world, position.x, position.y - 1.0, position.z, route.velocity) ?: return
        if (tryLand(route, position, rail)) route.isLoading = false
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

            val t = ((position.x - a.x) * dx + (position.z - a.z) * dz) / lengthSquared
            if (t < 0.0 || t >= 1.0) continue

            val spot = along(a, b, t)
            if (position.y - spot.y > SNAP_DISTANCE) continue

            val flat = sqrt(v.x * v.x + v.z * v.z)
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
        // Out of fuel: switch the Core off
        if (isSwitchedOn && !route.isPowered && engine != null) PlatformLights.turnOff(grid, engine)
        PlatformLights.setAll(grid, route.isPowered, null)
    }

    private fun turnTowardsVelocity(route: Route, rot: Rotation3f, dt: Float) {
        if (route.points == null && route.baseYaw == null && route.leaderId == null) return
        if (hypot(route.velocity.x, route.velocity.z) < 1e-3) return

        val v = route.velocity
        val heading = atan2(-v.x, -v.z).toFloat()
        val base = route.baseYaw ?: heading.also { route.baseYaw = it }
        val slope = atan2(v.y, hypot(v.x, v.z)).toFloat()
        val step = TURN_SPEED * dt
        rot.set(
            turnAngle(rot.pitch(), slope * cos(base), step),
            turnAngle(rot.yaw(), heading - base, step),
            turnAngle(rot.roll(), -slope * sin(base), step)
        )
    }

    private fun turnAngle(current: Float, target: Float, maxStep: Float): Float {
        val diff = atan2(sin(target - current), cos(target - current))
        return current + diff.coerceIn(-maxStep, maxStep)
    }

    private fun nextRail(route: Route, world: World, position: Vector3d, old: List<Vector3d>, ref: Ref<EntityStore>) {
        val end = old.last()
        val previous = old[old.size - 2]
        val probe = along(previous, end, 1.0 + 0.05 / previous.distance(end))

        var next = PlatformRailCalc.findRail(world, probe.x, probe.y, probe.z, route.velocity)
            ?: PlatformRailCalc.findRail(world, probe.x, probe.y - 1.0, probe.z, route.velocity)

        if (next != null && position.distance(next.last()) < position.distance(next.first())) {
            next = next.reversed()
        }

        if (next != null) {
            if (++route.railCount % EFFECT_INTERVAL == 0) PlatformEffects.play("HyRail_Rail_Clack", position, world.entityStore.store)
            checkStop(route, world, next, ref)
        }

        route.points = next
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

    private fun isBlocked(route: Route, world: World, at: Vector3d, rotation: Rotation3f): Boolean {
        val spots = route.cells.map { Vector3d(it).orient(rotation).add(at) }

        // Only the cells by a rail are let through (they overlap the ground the rail sits on)
        return spots.any {
            !isNearRail(world, it) && CollisionModule.get().validatePosition(world, CELL_BOX_AIR, it, CollisionResult()) == CollisionModule.VALIDATE_INVALID
        }
    }

    private fun isNearRail(world: World, spot: Vector3d) =
        (-1..1).any { PlatformRailCalc.pointsAt(world, floor(spot.x).toInt(), floor(spot.y).toInt() + it, floor(spot.z).toInt()) != null }

    private fun checkStop(route: Route, world: World, rail: List<Vector3d>, ref: Ref<EntityStore>) {
        val middle = along(rail.first(), rail.last(), 0.5)
        val at = Vector3i(floor(middle.x).toInt(), floor(middle.y).toInt() - 1, floor(middle.z).toInt())
        val setting = StopSetting.of(PlatformRailCalc.blockIdAt(world, at.x, at.y, at.z)) ?: return
        if (route.skipStop == at) {
            route.skipStop = null
            return
        }

        // Cut the engine and let it coast to a halt. Only a running train stops
        val grid = route.grid ?: return
        val engine = PlatformLights.findEngine(grid) ?: return
        if (!PlatformLights.isOn(grid, engine)) return
        PlatformLights.turnOff(grid, engine)
        route.checkTimer = 0f
        route.stop = StopWait(at, setting.seconds.toFloat(), setting.turns)
        world.execute { if (ref.isValid) PlatformTrains.horn(world, ref) }
    }

    private fun along(a: Vector3d, b: Vector3d, t: Double) =
        Vector3d(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)
}