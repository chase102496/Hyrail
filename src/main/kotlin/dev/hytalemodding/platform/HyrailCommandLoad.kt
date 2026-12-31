package dev.hytalemodding.platform

import com.google.gson.Gson
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3d
import java.io.File

class HyrailCommandLoad : AbstractPlayerCommand("load", "Spawn the saved train") {
    // --- Events --- //

    private val slot = withRequiredArg("slot", "Preset number", ArgTypes.INTEGER)

    override fun execute(context: CommandContext, store: Store<EntityStore>, ref: Ref<EntityStore>, playerRef: PlayerRef, world: World) {

        val player = store.getComponent(ref, TransformComponent.getComponentType()) ?: return
        val file = File("hyrail_train_${slot.get(context)}.json")
        if (!file.exists()) return context.sendMessage(Message.raw("No saved train."))
        try {
            val train = Gson().fromJson(file.readText(), PlatformFile::class.java)
            val pivot = Vector3d(train.pivot[0], train.pivot[1], train.pivot[2])
            if (!PlatformAssembler.spawn(store, world, Vector3d(player.position), train.blocks, pivot)) context.sendMessage(Message.raw("Could not spawn that train."))
        } catch (e: Exception) {
            PlatformBlocks.warn("Could not load ${file.absolutePath}", e)
            context.sendMessage(Message.raw("That saved train file is damaged."))
        }
    }
}