package com.prismwall.app.domain.engine

import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.domain.model.allows
import kotlin.random.Random

object WallpaperSelector {

    fun filterForPosture(
        candidates: List<WallpaperItemEntity>,
        posture: ScreenPosture
    ): List<WallpaperItemEntity> {
        return candidates.filter { it.screenTarget.allows(posture) }
    }

    /**
     * Picks the next wallpaper from [candidates]:
     * - When [randomOrder] is true: selects uniformly at random across all candidates,
     *   guaranteeing no immediate repeat of [currentItemId] and avoiding the most recent
     *   few items when the pool is large enough — without starving previously-played items
     *   (such as videos) when newly added images have lower play counts.
     * - When [randomOrder] is false: selects the next item sequentially after [currentItemId],
     *   wrapping around to index 0.
     */
    fun selectNext(
        candidates: List<WallpaperItemEntity>,
        currentItemId: Long,
        randomOrder: Boolean,
        recentItemIds: Collection<Long> = emptyList(),
        random: Random = Random.Default
    ): WallpaperItemEntity? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        return if (randomOrder) {
            val nonCurrent = candidates.filter { it.id != currentItemId }
            val recentWindow = ((candidates.size - 2) / 3).coerceIn(0, 3)
            val excluded = if (recentWindow > 0 && recentItemIds.isNotEmpty()) {
                recentItemIds.take(recentWindow).toSet() + currentItemId
            } else {
                setOf(currentItemId)
            }
            val preferred = candidates.filter { it.id !in excluded }
            val pool = if (preferred.isNotEmpty()) preferred else nonCurrent
            pool[random.nextInt(pool.size)]
        } else {
            val currentIdx = candidates.indexOfFirst { it.id == currentItemId }
            val nextIdx = if (currentIdx < 0) 0 else (currentIdx + 1) % candidates.size
            candidates[nextIdx]
        }
    }
}
