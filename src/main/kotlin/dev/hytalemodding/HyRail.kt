package dev.hytalemodding

import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction
import com.hypixel.hytale.server.core.plugin.JavaPlugin
import com.hypixel.hytale.server.core.plugin.JavaPluginInit
import dev.hytalemodding.platform.PlatformBreaker
import dev.hytalemodding.platform.HyRailCommand
import dev.hytalemodding.platform.PlatformCoreUse
import dev.hytalemodding.platform.PlatformWrenchUse
import dev.hytalemodding.platform.PlatformLoader
import dev.hytalemodding.platform.PlatformMotion
import dev.hytalemodding.platform.PlatformCoupling
import dev.hytalemodding.platform.PlatformStop
import dev.hytalemodding.platform.PlatformTrains
import dev.hytalemodding.platform.PlatformWrench
import javax.annotation.Nonnull



class HyRail(@Nonnull init: JavaPluginInit) : JavaPlugin(init) {
    override fun setup() {

        // First, because the systems below query for it
        PlatformMotion.routeType = entityStoreRegistry.registerComponent(
            PlatformMotion.Route::class.java,
            "HyrailRoute",
            PlatformMotion.CODEC
        )
        entityStoreRegistry.registerSystem(PlatformMotion())
        commandRegistry.registerCommand(HyRailCommand())
        entityStoreRegistry.registerSystem(PlatformTrains())
        entityStoreRegistry.registerSystem(PlatformCoupling())
        entityStoreRegistry.registerSystem(PlatformBreaker())
        entityStoreRegistry.registerSystem(PlatformWrench())
        getCodecRegistry(Interaction.CODEC).register("HyRail_Core_Use", PlatformCoreUse::class.java, PlatformCoreUse.CODEC)
        getCodecRegistry(Interaction.CODEC).register("HyRail_Wrench_Use", PlatformWrenchUse::class.java, PlatformWrenchUse.CODEC)
        getCodecRegistry(Interaction.CODEC).register("HyRail_Stop_Use", PlatformStop::class.java, PlatformStop.CODEC)
        entityStoreRegistry.registerSystem(PlatformLoader())
        //entityStoreRegistry.registerSystem(LookDebug())

    }
}