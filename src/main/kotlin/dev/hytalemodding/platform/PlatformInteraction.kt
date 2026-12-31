package dev.hytalemodding.platform

import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.protocol.InteractionType
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.entity.InteractionContext
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3i
import java.util.function.BiConsumer

class PlatformInteraction : SimpleInstantInteraction() {
    override fun firstRun(type: InteractionType, context: InteractionContext, cooldown: CooldownHandler) {
        val target = context.targetBlock ?: return
        val player = context.commandBuffer?.getComponent(context.entity, PlayerRef.getComponentType())
        val world = context.commandBuffer?.externalData?.world ?: return

        world.execute {
            if (PlatformRailCalc.blockIdAt(world, target.x, target.y, target.z)?.contains(ENGINE_BLOCK) != true) return@execute
            PlatformAssembler.assemble(world, Vector3i(target.x, target.y, target.z))?.let { player?.sendMessage(Message.raw(it)) }
        }
    }

    companion object {
        val CODEC: BuilderCodec<PlatformInteraction> = BuilderCodec.builder(PlatformInteraction::class.java, ::PlatformInteraction, SimpleInstantInteraction.CODEC).build()
    }
}