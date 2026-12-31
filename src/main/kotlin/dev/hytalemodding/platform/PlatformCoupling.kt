package dev.hytalemodding.platform

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.EntityTickingSystem
import com.hypixel.hytale.protocol.GameMode
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent
import com.hypixel.hytale.server.core.inventory.InventoryComponent
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val COUPLE_RANGE = 16.0
private const val SAME_SWING_MS = 1000L // hits closer together than this are one go at mining

/** Coupling with the wrench: tap one Core, then another. Also drops the pick if the wrench is put away. */
class PlatformCoupling : EntityTickingSystem<EntityStore>() {

    // --- Events --- //

    override fun getQuery(): Query<EntityStore> = PlayerRef.getComponentType()

    override fun tick(dt: Float, index: Int, chunk: ArchetypeChunk<EntityStore>, store: Store<EntityStore>, commands: CommandBuffer<EntityStore>) {
        if (picked.isEmpty()) return
        val player = chunk.getComponent(index, PlayerRef.getComponentType()) ?: return
        if (!picked.containsKey(player.uuid)) return
        if (InventoryComponent.getItemInHand(store, chunk.getReferenceTo(index))?.itemId != WRENCH_ITEM) cancel(player)
    }

    companion object {
        private val picked = ConcurrentHashMap<UUID, String>() // player -> first car tapped
        private val lastHits = ConcurrentHashMap<UUID, Pair<Any, Long>>()

        /** False while the player is still mining the same thing. */
        fun isNewTap(player: PlayerRef, target: Any): Boolean {
            val now = System.currentTimeMillis()
            val last = lastHits.put(player.uuid, target to now)
            return last == null || last.first != target || now - last.second > SAME_SWING_MS
        }

        /** Creative mode breaks in one hit, so there a crouched hit stands for a tap. */
        fun isCreativeCrouch(store: Store<EntityStore>, ref: Ref<EntityStore>): Boolean =
            store.getComponent(ref, Player.getComponentType())?.gameMode == GameMode.Creative &&
                store.getComponent(ref, MovementStatesComponent.getComponentType())?.movementStates?.crouching == true

        fun cancel(player: PlayerRef) {
            if (picked.remove(player.uuid) != null) player.sendMessage(Message.raw("Coupling cancelled."))
        }

        fun tap(world: World, player: PlayerRef, car: Ref<EntityStore>) {
            val store = world.entityStore.store
            val id = store.getComponent(car, PlatformMotion.routeType)?.id ?: return
            if (!isNewTap(player, id)) return

            val firstId = picked.remove(player.uuid)
            val first = firstId?.let { PlatformTrains.find(store, it) }
            if (firstId == id) return player.sendMessage(Message.raw("Coupling cancelled."))
            if (first == null) {
                picked[player.uuid] = id
                return player.sendMessage(Message.raw("Coupling: now tap the Core of another car. That one will lead."))
            }

            val a = store.getComponent(first, TransformComponent.getComponentType())?.position ?: return
            val b = store.getComponent(car, TransformComponent.getComponentType())?.position ?: return
            if (a.distance(b) > COUPLE_RANGE) return player.sendMessage(Message.raw("Coupling failed: the cars are more than 16 blocks apart."))

            val message = if (car in PlatformTrains.consist(world, first)) {
                if (PlatformTrains.uncouple(world, first, car)) "Uncoupled." else "To uncouple, tap two cars that are next to each other."
            } else {
                PlatformTrains.couple(world, first, car)
                "Coupled. Right click a car with the wrench to turn the train around."
            }
            player.sendMessage(Message.raw(message))
        }
    }
}
