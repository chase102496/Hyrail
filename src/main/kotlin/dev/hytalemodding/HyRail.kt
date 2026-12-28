package dev.hytalemodding

import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction
import com.hypixel.hytale.server.core.plugin.JavaPlugin
import com.hypixel.hytale.server.core.plugin.JavaPluginInit
import dev.hytalemodding.platform.PlatformBreaker
import dev.hytalemodding.platform.HyRailCommand
import dev.hytalemodding.platform.PlatformInteraction
import dev.hytalemodding.platform.PlatformMotion
import dev.hytalemodding.platform.PlatformPairing
import dev.hytalemodding.platform.PlatformPersistence
import dev.hytalemodding.platform.SavedTrains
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
        SavedTrains.type = entityStoreRegistry.registerResource(SavedTrains::class.java, "HyRail_Trains", SavedTrains.CODEC)
        entityStoreRegistry.registerSystem(PlatformPersistence())
        //entityStoreRegistry.registerSystem(LookDebug())

    }
}