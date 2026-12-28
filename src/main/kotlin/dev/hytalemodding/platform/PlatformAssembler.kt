package dev.hytalemodding.platform

import com.hypixel.hytale.component.*
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.modules.block.BlockEntity
import com.hypixel.hytale.server.core.modules.entity.chunkgrid.ChunkGridAttachment
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollision
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollisionConfig
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.*
import org.joml.Vector3d
import org.joml.Vector3i
import kotlin.math.abs
import kotlin.math.max

const val BOUNDS = 32 // Total building size
private const val MAX_REACH = 12 // blocks from the gold block, in any direction
private const val CENTER = 15    // where the gold block lands in the 32-block grid
const val ENGINE_BLOCK = "Rock_Gold_Brick_Smooth"

object PlatformAssembler {
    private fun scan(world: World, gold: Vector3i): Map<Vector3i, PlatformBlock>? {
        val found = mutableMapOf<Vector3i, PlatformBlock>()
        val seen = mutableSetOf(gold)
        val queue = ArrayDeque(listOf(gold))

        while (queue.isNotEmpty()) {
            val at = queue.removeFirst()
            val ref = world.chunkStore.getChunkSectionReferenceAtBlock(at.x, at.y, at.z) ?: return null
            val section = world.chunkStore.store.getComponent(ref, BlockSection.getComponentType()) ?: return null
            val index = section.get(at.x, at.y, at.z)
            if (index == 0) continue
            val type = BlockType.getAssetMap().getAsset(index) ?: continue
            val rot = section.getRotationIndex(at.x, at.y, at.z)
            if (type.getRailConfig(rot) != null) continue

            val dx = at.x - gold.x
            val dy = at.y - gold.y
            val dz = at.z - gold.z
            if (max(abs(dx), max(abs(dy), abs(dz))) > MAX_REACH) return null

            val id = if (type.id.contains(ENGINE_BLOCK)) ENGINE_BLOCK else type.id
            val filler = section.getFiller(at.x, at.y, at.z)
            found[at] = PlatformBlock(CENTER + dx, CENTER + dy, CENTER + dz, id, rot, filler)

            for (step in listOf(
                Vector3i(1, 0, 0), Vector3i(-1, 0, 0),
                Vector3i(0, 1, 0), Vector3i(0, -1, 0),
                Vector3i(0, 0, 1), Vector3i(0, 0, -1)
            )) {
                val next = Vector3i(at).add(step)
                if (seen.add(next)) queue.add(next)
            }
        }
        return found
    }

    fun createGrid(world: World, blocks: List<PlatformBlock>, pivot: Vector3d): Pair<ChunkGrid, Ref<ChunkStore>>? {
        val grid = ChunkGrid(world, ChunkGridBounds(1, 1, 1))
        grid.loader = EmptyCubicChunkLoader.INSTANCE
        grid.generator = PlatformGenerator(blocks)

        val gridHolder = ChunkStore.REGISTRY.newHolder()
        gridHolder.addComponent(ChunkGrid.getComponentType(), grid)
        val gridRef = world.chunkStore.store.addEntity(gridHolder, AddReason.SPAWN) ?: return null
        return grid to gridRef
    }

    fun spawn(store: Store<EntityStore>, world: World, position: Vector3d, blocks: List<PlatformBlock>, pivot: Vector3d) {
        val (grid, gridRef) = createGrid(world, blocks, pivot) ?: return
        @Suppress("DEPRECATION", "removal")
        val attachment = ChunkGridAttachment.dev_createChunkGridAttachment(gridRef, pivot)

        val entity = EntityStore.REGISTRY.newHolder()
        HitboxCollisionConfig.getAssetMap().getAsset("HardCollision")?.let {
            entity.addComponent(HitboxCollision.getComponentType(), HitboxCollision(it))
        }
        entity.addComponent(NetworkId.getComponentType(), NetworkId(store.externalData.takeNextNetworkId()))
        entity.addComponent(TransformComponent.getComponentType(), TransformComponent(position, Rotation3f(0f, 0f, 0f)))
        entity.addComponent(ChunkGridAttachment.getComponentType(), attachment)
        entity.addComponent(
            PlatformMotion.routeType,
            PlatformMotion.Route(
                grid = grid,
                gridRef = gridRef,
                pivot = Vector3d(pivot),
                hadEngine = blocks.any { ENGINE_BLOCK in it.id },
                savedBlocks = blocks.toList()
            )
        )
        store.addEntity(entity, AddReason.SPAWN)
    }

    fun assemble(world: World, gold: Vector3i) {
        val found = scan(world, gold) ?: return println("Too big to assemble")
        if (found.isEmpty()) return

        val bottom = found.values.minOf { it.y }
        val position = Vector3d(gold.x + 0.5, (gold.y - CENTER + bottom).toDouble(), gold.z + 0.5)

        val store = world.chunkStore.store
        val blocks = found.mapNotNull { (at, block) ->
            val ref = world.chunkStore.getChunkSectionReferenceAtBlock(at.x, at.y, at.z) ?: return@mapNotNull null
            val section = store.getComponent(ref, BlockSection.getComponentType()) ?: return@mapNotNull null
            val contents = store.getComponent(ref, BlockComponentSection.getComponentType())?.let {
                BlockEntity.takeBlockEntity(store, it, at.x, at.y, at.z)
            }
            section.set(at.x, at.y, at.z, 0, 0, 0)
            block.copy(chest = contents?.let { ChunkStore.REGISTRY.serialize(it).toJson() })
        }
        spawn(world.entityStore.store, world, position, blocks, Vector3d(CENTER + 0.5, bottom.toDouble(), CENTER + 0.5))
    }
}