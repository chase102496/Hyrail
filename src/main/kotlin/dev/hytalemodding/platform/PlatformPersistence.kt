package dev.hytalemodding.platform

import com.google.gson.Gson
import com.hypixel.hytale.codec.Codec
import com.hypixel.hytale.codec.KeyedCodec
import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.*
import com.hypixel.hytale.component.system.DelayedSystem
import com.hypixel.hytale.math.util.ChunkUtil
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.bson.BsonDocument
import org.joml.Vector3d
import java.util.concurrent.ConcurrentHashMap

data class SavedTrain(val position: List<Double>, val yaw: Float, val baseYaw: Float?, val velocity: List<Double>, val fuelTimer: Float, val isFollower: Boolean, val pivot: List<Double>, val blocks: List<PlatformBlock>)

class SavedTrains(var json: String = "[]") : Resource<EntityStore> {
    override fun clone() = SavedTrains(json)

    companion object {
        lateinit var type: ResourceType<EntityStore, SavedTrains>
        val CODEC: BuilderCodec<SavedTrains> = BuilderCodec.builder(SavedTrains::class.java) { SavedTrains() }.append(KeyedCodec("Trains", Codec.STRING), { saved, value -> saved.json = value }, { saved -> saved.json }).add().build()
    }
}

class PlatformPersistence : DelayedSystem<EntityStore>(1f) {
    private val restored = ConcurrentHashMap.newKeySet<Store<EntityStore>>()

    // --- Events --- //

    override fun delayedTick(dt: Float, systemIndex: Int, store: Store<EntityStore>) {
        val saved = store.getResource(SavedTrains.type)
        val world = store.externalData.world

        if (restored.add(store)) { // first run after the world loads
            val json = saved.json
            world.execute { restore(world, json) }
            return
        }

        val trains = PlatformBreaker.findTrains(world).map { snapshot(store, it) }
        if (trains.any { it == null }) return // a train is still loading, keep the last save
        saved.json = Gson().toJson(trains.filterNotNull().sortedBy { it.isFollower }) // leaders first, so they pair again
    }

    // --- Private --- //

    private fun snapshot(store: Store<EntityStore>, ref: Ref<EntityStore>): SavedTrain? {
        val route = store.getComponent(ref, PlatformMotion.routeType) ?: return null
        val transform = store.getComponent(ref, TransformComponent.getComponentType()) ?: return null
        val grid = route.grid ?: return null
        val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return null
        val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return null
        val components = grid.store.getComponent(sectionRef, BlockComponentSection.getComponentType())
        val blocks = mutableListOf<PlatformBlock>()

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            val index = section.get(x, y, z)
            if (index == 0) continue // air
            val id = BlockType.getAssetMap().getAsset(index)?.id ?: continue
            val chest = components?.copyBlockHolder(ChunkUtil.indexBlock(x, y, z))?.let { ChunkStore.REGISTRY.serialize(it).toJson() }
            blocks.add(PlatformBlock(x, y, z, id, section.getRotationIndex(x, y, z), section.getFiller(x, y, z), chest = chest))
        }

        val position = Vector3d(transform.position)
        route.shaker.remove(position)
        val v = route.velocity
        val pivot = route.pivot
        return SavedTrain(listOf(position.x, position.y, position.z), transform.rotation.yaw(), route.baseYaw, listOf(v.x, v.y, v.z), route.fuelTimer, route.leader != null, listOf(pivot.x, pivot.y, pivot.z), blocks)
    }

    private fun restore(world: World, json: String) {
        for (train in Gson().fromJson(json, Array<SavedTrain>::class.java)) {
            val blocks = train.blocks.map { block -> block.copy(contents = block.chest?.let { ChunkStore.REGISTRY.deserialize(BsonDocument.parse(it)) }) }
            val (x, y, z) = train.position
            val (px, py, pz) = train.pivot
            val (vx, vy, vz) = train.velocity

            PlatformAssembler.spawn(world.entityStore.store, world, Vector3d(x, y, z), blocks, Vector3d(px, py, pz), train.yaw) {
                baseYaw = train.baseYaw
                velocity.set(vx, vy, vz)
                fuelTimer = train.fuelTimer
            }
        }
    }
}