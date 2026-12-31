package dev.hytalemodding.platform

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore

/** Run before removing the mod, so no train is left holding blocks. */
class HyrailCommandDisassemble : AbstractPlayerCommand("disassemble", "Turn every loaded train back into blocks") {

    override fun execute(context: CommandContext, store: Store<EntityStore>, ref: Ref<EntityStore>, playerRef: PlayerRef, world: World) {
        val trains = PlatformBreaker.findTrains(world)
        var placed = 0
        for (train in trains) {
            val at = store.getComponent(train, com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType())?.position
            val error = PlatformDisassembler.place(playerRef, world, train)
            if (error == null) placed++
            else context.sendMessage(Message.raw("Train at ${at?.x?.toInt()}, ${at?.y?.toInt()}, ${at?.z?.toInt()}: $error"))
        }
        context.sendMessage(Message.raw("Disassembled $placed of ${trains.size} loaded trains in this world. Trains in unloaded areas are not included."))
    }
}
