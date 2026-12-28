package dev.hytalemodding.platform

import com.hypixel.hytale.component.Holder
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore

data class PlatformBlock(val x: Int, val y: Int, val z: Int, val id: String, val rot: Int, val filler: Int, @Transient val contents: Holder<ChunkStore>? = null, val chest: String? = null)

data class PlatformFile(val pivot: List<Double>, val blocks: List<PlatformBlock>)