package dev.hytalemodding.platform;

import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.GenerationContext;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider.VoidWorldGen;
import com.hypixel.hytale.server.core.work.WorkItem;

public final class PlatformGenerator extends VoidWorldGen {
    private final int blockId;

    public PlatformGenerator(int blockId) {
        this.blockId = blockId;
    }

    @Override
    public WorkItem<Holder<ChunkStore>> generate(
            int seed, int cx, int cy, int cz, GenerationContext context
    ) {
        var section = new BlockSection();
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                section.set(x, 0, z, blockId, 0, 0);
            }
        }

        var holder = ChunkStore.REGISTRY.newHolder();
        holder.putComponent(BlockSection.getComponentType(), section);
        return WorkItem.completed(holder);
    }
}