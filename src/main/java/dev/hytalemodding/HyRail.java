package dev.hytalemodding;

import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import dev.hytalemodding.platform.*;

import javax.annotation.Nonnull;

public class HyRail extends JavaPlugin {

    public HyRail(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {

        PlatformMotion.routeType = getEntityStoreRegistry().registerComponent(
                PlatformMotion.Route.class, () -> new PlatformMotion.Route(0));
        getEntityStoreRegistry().registerSystem(new PlatformMotion());
        getCommandRegistry().registerCommand(new GridPlatformCommand());
    }
}