package dev.hytalemodding.platform

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes
import com.hypixel.hytale.component.AddReason
import com.hypixel.hytale.component.NonSerialized
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.modules.entity.chunkgrid.ChunkGridAttachment
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollision
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollisionConfig
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId
import com.hypixel.hytale.server.core.modules.physics.component.Velocity
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.ParticleUtil
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.*
import org.joml.Vector3d
import java.util.function.BiConsumer
import kotlin.math.floor

class HyrailCommandSpawn : AbstractPlayerCommand("spawn", "Spawn a stone platform nearby") {

    override fun execute(context: CommandContext, store: Store<EntityStore>, ref: Ref<EntityStore>, playerRef: PlayerRef, world: World) {

        val player = store.getComponent(ref, TransformComponent.getComponentType())

        player ?: return

        val stone = BlockType.getAssetMap().getIndex("Rock_Stone")

        if (stone == AssetMapWithIndexes.NOT_FOUND) {
            context.sendMessage(Message.raw("Could not find Rock_Stone."))
            return
        }

        val grid = ChunkGrid(world, ChunkGridBounds(1, 1, 1))
        grid.loader = EmptyCubicChunkLoader.INSTANCE
        grid.generator = PlatformGenerator(stone)

        val gridHolder = ChunkStore.REGISTRY.newHolder()
        gridHolder.addComponent(ChunkGrid.getComponentType(), grid)

        val gridRef = world.chunkStore.store.addEntity(gridHolder, AddReason.SPAWN)

        val position = Vector3d(player.position).add(0.0, 0.0, 0.0)
        val pivot = Vector3d(OFFSET + SIZE / 2.0, OFFSET.toDouble(), OFFSET + SIZE / 2.0)

        @Suppress("DEPRECATION", "removal") val attachment = ChunkGridAttachment.dev_createChunkGridAttachment(gridRef!!, pivot)

        val entity = EntityStore.REGISTRY.newHolder()

        val collision = HitboxCollisionConfig.getAssetMap().getAsset("HardCollision")
        if (collision != null) {
            entity.addComponent(HitboxCollision.getComponentType(), HitboxCollision(collision))
        }

        entity.addComponent(NetworkId.getComponentType(), NetworkId(store.getExternalData().takeNextNetworkId()))
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get())
        entity.addComponent(TransformComponent.getComponentType(), TransformComponent(position, Rotation3f.IDENTITY))

        entity.addComponent(ChunkGridAttachment.getComponentType(), attachment)
        entity.addComponent(Velocity.getComponentType(), Velocity(Vector3d(1.0, 0.0, 0.0)))
        entity.addComponent(PlatformMotion.routeType, PlatformMotion.Route(grid = grid))

        store.addEntity(entity, AddReason.SPAWN)
    }
}