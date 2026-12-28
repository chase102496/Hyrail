package dev.hytalemodding

import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction
import com.hypixel.hytale.server.core.plugin.JavaPlugin
import com.hypixel.hytale.server.core.plugin.JavaPluginInit
import dev.hytalemodding.platform.PlatformBreaker
import dev.hytalemodding.platform.HyRailCommand
import dev.hytalemodding.platform.PlatformInteraction
import dev.hytalemodding.platform.PlatformLoader
import dev.hytalemodding.platform.PlatformMotion
import dev.hytalemodding.platform.PlatformPairing
import java.util.function.Supplier
import javax.annotation.Nonnull



class HyRail(@Nonnull init: JavaPluginInit) : JavaPlugin(init) {
    override fun setup() {

        PlatformMotion.routeType = getEntityStoreRegistry().registerComponent<PlatformMotion.Route>(
            PlatformMotion.Route::class.java, Supplier { PlatformMotion.Route() })

        entityStoreRegistry.registerSystem(PlatformMotion())
        commandRegistry.registerCommand(HyRailCommand())
        entityStoreRegistry.registerSystem(PlatformPairing())
        entityStoreRegistry.registerSystem(PlatformBreaker())
        getCodecRegistry(Interaction.CODEC).register("HyRail_Assemble", PlatformInteraction::class.java, PlatformInteraction.CODEC)
        PlatformMotion.routeType = entityStoreRegistry.registerComponent(
            PlatformMotion.Route::class.java,
            "HyrailRoute",
            PlatformMotion.CODEC
        )
        entityStoreRegistry.registerSystem(PlatformLoader())
        //entityStoreRegistry.registerSystem(LookDebug())

    }
}