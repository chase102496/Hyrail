package dev.hytalemodding.platform

data class PlatformBlock(val x: Int, val y: Int, val z: Int, val id: String, val rot: Int, val filler: Int, val chest: String? = null)

data class PlatformFile(val pivot: List<Double>, val blocks: List<PlatformBlock>)