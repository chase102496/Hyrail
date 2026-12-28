package dev.hytalemodding.platform

import com.hypixel.hytale.server.core.modules.block.BlockModule
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid

object PlatformFuel {

    fun eatWood(grid: ChunkGrid): Boolean {
        val sectionRef = grid.getChunkSectionReference(0, 0, 0) ?: return false
        val store = grid.store

        for (x in 0 until BOUNDS) for (y in 0 until BOUNDS) for (z in 0 until BOUNDS) {
            val blockRef = BlockModule.getBlockEntity(store, sectionRef, x, y, z) ?: continue
            val container = store.getComponent(blockRef, ItemContainerBlock.getComponentType())?.itemContainer ?: continue
            for (slot in 0 until container.capacity) {
                if (container.getItemStack(slot.toShort())?.itemId?.startsWith("Wood_") != true) continue
                container.removeItemStackFromSlot(slot.toShort(), 1)
                return true
            }
        }
        return false
    }
}