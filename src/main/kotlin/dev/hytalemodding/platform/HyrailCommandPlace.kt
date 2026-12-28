package dev.hytalemodding.platform

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import java.util.function.BiConsumer

class HyrailCommandPlace : AbstractPlayerCommand("place", "Turn the nearest train back into blocks") {
    // --- Events --- //

    override fun execute(context: CommandContext, store: Store<EntityStore>, ref: Ref<EntityStore>, playerRef: PlayerRef, world: World) {
        val train = findNearest(store, ref) ?: return context.sendMessage(Message.raw("No train found."))
        if (!PlatformDisassembler.place(playerRef, world, train)) context.sendMessage(Message.raw("No room to place the train here."))
    }

    // --- Private --- //

    private fun findNearest(store: Store<EntityStore>, player: Ref<EntityStore>): Ref<EntityStore>? {
        val from = store.getComponent(player, TransformComponent.getComponentType())?.position ?: return null
        var nearest: Ref<EntityStore>? = null
        var best = Double.MAX_VALUE

        store.forEachChunk(PlatformMotion.routeType, BiConsumer { chunk: ArchetypeChunk<EntityStore>, _: CommandBuffer<EntityStore> ->
            for (i in 0 until chunk.size()) {
                val distance = chunk.getComponent(i, TransformComponent.getComponentType())?.position?.distance(from) ?: continue
                if (distance >= best) continue
                best = distance
                nearest = chunk.getReferenceTo(i)
            }
        })
        return nearest
    }
}