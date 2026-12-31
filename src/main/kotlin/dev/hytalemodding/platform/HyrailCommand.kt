package dev.hytalemodding.platform

import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection

class HyRailCommand : AbstractCommandCollection("hyrail", "HyRail commands") {
    init {
        addSubCommand(HyrailCommandSpawn())
        addSubCommand(HyrailCommandClear())
        addSubCommand(HyrailCommandSave())
        addSubCommand(HyrailCommandLoad())
        addSubCommand(HyrailCommandDisassemble())
        addSubCommand(HyrailCommandPlace())
    }
}