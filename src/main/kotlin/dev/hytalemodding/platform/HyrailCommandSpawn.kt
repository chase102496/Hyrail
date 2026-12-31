package dev.hytalemodding.platform

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3d

class HyrailCommandSpawn : AbstractPlayerCommand("spawn", "Spawn a stone platform nearby") {

    override fun execute(context: CommandContext, store: Store<EntityStore>, ref: Ref<EntityStore>, playerRef: PlayerRef, world: World) {

        val player = store.getComponent(ref, TransformComponent.getComponentType()) ?: return
        val blocks = mutableListOf<PlatformBlock>()
        for (x in 13..17) for (z in 13..17) blocks.add(PlatformBlock(x, 15, z, "Rock_Stone", 0, 0))

        PlatformAssembler.spawn(store, world, Vector3d(player.position), blocks, Vector3d(15.5, 15.0, 15.5))
    }
}