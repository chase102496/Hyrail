package dev.hytalemodding.platform;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

public final class PlatformMotion extends EntityTickingSystem<EntityStore> {
    public record Route(double startX) implements Component<EntityStore> {
        @Override
        public Route clone() {
            return new Route(startX);
        }
    }

    public static ComponentType<EntityStore, Route> routeType;
    private static final double DISTANCE = 8.0;

    @Override
    public Query<EntityStore> getQuery() {
        return Query.and(routeType, TransformComponent.getComponentType(), Velocity.getComponentType());
    }

    @Override
    public void tick(float dt, int index, ArchetypeChunk<EntityStore> chunk,
                     Store<EntityStore> store, CommandBuffer<EntityStore> commands) {
        var route = chunk.getComponent(index, routeType);
        var transform = chunk.getComponent(index, TransformComponent.getComponentType());
        var velocity = chunk.getComponent(index, Velocity.getComponentType());
        var position = transform.getPosition();
        double start = route.startX();
        double end = start + DISTANCE;
        double speed = velocity.getX();
        double next = position.x + speed * dt;

        if (next >= end) {
            next = end;
            velocity.setX(-Math.abs(speed));
        } else if (next <= start) {
            next = start;
            velocity.setX(Math.abs(speed));
        }
        position.x = next;
    }
}