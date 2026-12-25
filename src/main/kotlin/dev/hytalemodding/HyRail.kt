package dev.hytalemodding

import com.hypixel.hytale.server.core.plugin.JavaPlugin
import com.hypixel.hytale.server.core.plugin.JavaPluginInit
import dev.hytalemodding.platform.GridPlatformCommand
import dev.hytalemodding.platform.PlatformMotion
import java.util.function.Supplier
import javax.annotation.Nonnull

class HyRail(@Nonnull init: JavaPluginInit) : JavaPlugin(init) {
    override fun setup() {

        PlatformMotion.routeType = getEntityStoreRegistry().registerComponent<PlatformMotion.Route>(
            PlatformMotion.Route::class.java, Supplier { PlatformMotion.Route(0.0) })

        getEntityStoreRegistry().registerSystem(PlatformMotion())
        getCommandRegistry().registerCommand(GridPlatformCommand())

    }
}