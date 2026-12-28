package dev.hytalemodding.platform

import com.google.gson.GsonBuilder
import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.math.util.ChunkUtil
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import java.io.File
import java.util.function.BiConsumer

class HyrailCommandSave : AbstractPlayerCommand("save", "Save the first train to a file") {
    // --- Events --- //

    private val slot = withRequiredArg("slot", "Preset number", ArgTypes.INTEGER)

    override fun execute(context: CommandContext, store: Store<EntityStore>, ref: Ref<EntityStore>, playerRef: PlayerRef, world: World) {
        val route = findRoute(store) ?: return context.sendMessage(Message.raw("No train found."))
        val grid = route.grid ?: return
        val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return context.sendMessage(Message.raw("The train has no blocks."))
        val section = grid.store.getComponent(sectionRef, BlockSection.getComponentType()) ?: return
        val blocks = mutableListOf<PlatformBlock>()

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            val index = section.get(x, y, z)
            if (index == 0) continue // air
            val id = BlockType.getAssetMap().getAsset(index)?.id ?: continue
            blocks.add(PlatformBlock(x, y, z, id, section.getRotationIndex(x, y, z), section.getFiller(ChunkUtil.indexBlock(x, y, z))))
        }

        val pivot = listOf(route.pivot.x, route.pivot.y, route.pivot.z)
        val file = File("hyrail_train_${slot.get(context)}.json")
        file.writeText(GsonBuilder().setPrettyPrinting().create().toJson(PlatformFile(pivot, blocks)))
        context.sendMessage(Message.raw("Saved ${blocks.size} blocks to ${file.absolutePath}"))
    }

    // --- Private --- //

    private fun findRoute(store: Store<EntityStore>): PlatformMotion.Route? {
        var route: PlatformMotion.Route? = null
        store.forEachChunk(PlatformMotion.routeType, BiConsumer { chunk: ArchetypeChunk<EntityStore>, _: CommandBuffer<EntityStore> ->
            for (i in 0 until chunk.size()) if (route == null) route = chunk.getComponent(i, PlatformMotion.routeType)
        })
        return route
    }
}