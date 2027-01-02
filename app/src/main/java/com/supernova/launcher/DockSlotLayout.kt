package com.supernova.launcher

import com.supernova.launcher.data.ContainerType
import com.supernova.launcher.data.LauncherItem
import com.supernova.launcher.data.BloodGridLimits
import kotlin.math.roundToInt

internal data class DockSlotPlacement(
    val rank: Int,
    val offsetFraction: Float
)

/**
 * Maps fixed dock drop slots to the current visual positions.
 *
 * Stored ranks remain stable. Only the slot that displays each occupied rank
 * changes, so drag targets still resolve to real model ranks.
 */
internal object DockSlotLayout {
    fun placements(
        items: List<LauncherItem>,
        rankBase: Int,
        capacity: Int,
        spread: Boolean
    ): List<DockSlotPlacement> {
        if (capacity <= 0) return emptyList()
        val ranks = (rankBase until rankBase + capacity).toList()
        if (!spread) return ranks.map { DockSlotPlacement(it, 0f) }

        val occupied = items.asSequence()
            .filter { it.container == ContainerType.DOCK && it.rank in ranks }
            .sortedBy { it.rank }
            .take(capacity)
            .toList()
        if (occupied.isEmpty()) return ranks.map { DockSlotPlacement(it, 0f) }

        val slots = arrayOfNulls<DockSlotPlacement>(capacity)
        occupied.forEachIndexed { index, item ->
            val idealPosition = BloodGridLimits.dockIdealPosition(index, occupied.size, capacity) {
                when {
                    occupied.size == 1 -> (capacity - 1) / 2f
                    occupied.size == 2 && capacity >= 4 -> 1f + index * (capacity - 3f)
                    else -> index * (capacity - 1f) / (occupied.size - 1)
                }
            }
            val slotIndex = idealPosition.roundToInt().coerceIn(0, capacity - 1)
            slots[slotIndex] = DockSlotPlacement(item.rank, idealPosition - slotIndex)
        }

        val freeRanks = ranks.filterNot { rank -> occupied.any { it.rank == rank } }.iterator()
        return slots.map { placement ->
            placement ?: DockSlotPlacement(freeRanks.next(), 0f)
        }
    }
}
