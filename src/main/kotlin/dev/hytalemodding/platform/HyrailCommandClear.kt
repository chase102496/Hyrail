package dev.hytalemodding.platform

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.RemoveReason
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import java.util.function.BiConsumer

class HyrailCommandClear : AbstractPlayerCommand("clear", "Clear all platforms") {

    override fun execute(context: CommandContext, store: Store<EntityStore>, ref: Ref<EntityStore>, playerRef: PlayerRef, world: World) {
        store.forEachChunk(PlatformMotion.routeType, BiConsumer { chunk, commands ->
            for (i in 0 until chunk.size()) {
                commands.removeEntity(chunk.getReferenceTo(i), RemoveReason.REMOVE)
            }
        })
        context.sendMessage(Message.raw("Platforms cleared"))
    }

}