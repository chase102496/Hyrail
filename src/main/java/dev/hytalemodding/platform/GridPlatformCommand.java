package dev.hytalemodding.platform;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.modules.entity.chunkgrid.ChunkGridAttachment;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGridBounds;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EmptyCubicChunkLoader;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollision;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollisionConfig;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import org.joml.Vector3d;

public final class GridPlatformCommand extends AbstractPlayerCommand {
    public GridPlatformCommand() {
        super("gridplatform", "Spawn a stone platform nearby");
    }

    @Override
    protected void execute(CommandContext context, Store<EntityStore> store,
                           Ref<EntityStore> ref, PlayerRef playerRef, World world) {

        TransformComponent player = store.getComponent(ref, TransformComponent.getComponentType());

        if (player == null) return;

        int stone = BlockType.getAssetMap().getIndex("Rock_Stone");

        if (stone == AssetMapWithIndexes.NOT_FOUND) {
            context.sendMessage(Message.raw("Could not find Rock_Stone."));
            return;
        }

        var grid = new ChunkGrid(world, new ChunkGridBounds(1, 1, 1));
        grid.setLoader(EmptyCubicChunkLoader.INSTANCE);
        grid.setGenerator(new PlatformGenerator(stone));

        var gridHolder = ChunkStore.REGISTRY.newHolder();
        gridHolder.addComponent(ChunkGrid.getComponentType(), grid);
        var gridRef = world.getChunkStore().getStore().addEntity(gridHolder, AddReason.SPAWN);

        var position = new Vector3d(player.getPosition()).add(6, 1, 0);
        var pivot = new Vector3d(2.5, 0, 2.5);
        var attachment = ChunkGridAttachment.dev_createChunkGridAttachment(gridRef, pivot);

        var entity = EntityStore.REGISTRY.newHolder();

        var collision = HitboxCollisionConfig.getAssetMap().getAsset("HardCollision");
        if (collision != null) {
            entity.addComponent(HitboxCollision.getComponentType(), new HitboxCollision(collision));
        }

        entity.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        entity.addComponent(TransformComponent.getComponentType(),
                new TransformComponent(position, Rotation3f.IDENTITY));
        entity.addComponent(ChunkGridAttachment.getComponentType(), attachment);
        entity.addComponent(PlatformMotion.routeType, new PlatformMotion.Route(position.x));
        entity.addComponent(Velocity.getComponentType(), new Velocity(new Vector3d(2, 0, 0)));

        store.addEntity(entity, AddReason.SPAWN);
    }
}